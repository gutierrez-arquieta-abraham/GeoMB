package com.memegrados.GeoMB;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Estado compartido de afectaciones al servicio leídas de la página oficial
 * (https://www.metrobus.cdmx.gob.mx/ServicioMB). Se guardan TODAS las afectaciones,
 * sin importar la razón, con estación/tramo, dirección y razón. El planificador usa
 * las estaciones afectadas para trazar rutas alternas.
 */
// ============================================================
// CLASE    : Manifestaciones   (subclase Afectacion)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// ESTADO COMPARTIDO (en memoria) de las afectaciones al servicio. Es la
// "pizarra" que todas las pantallas leen para el panel de estado.
//
// Guarda TODAS las afectaciones (estado, elevadores, mantenimiento) con su
// estación/tramo, dirección y razón. El PLANIFICADOR usa las estaciones
// afectadas para trazar rutas alternas.
//
// CATEGORÍAS: C_ESTADO (tabla por línea), C_ELEVADOR, C_MANTENIMIENTO.
// Marcador AMBOS ("*") = bloquea la estación completa sin importar el sentido.
// Usa colecciones concurrentes (varios hilos escriben: push, local, EC2).
// SUBCLASE Afectacion: una fila (línea, estado, estación/tramo, info…).
// ============================================================
public final class Manifestaciones {

    /** Marcador de "ambos sentidos": bloquea la estación completa (sin importar terminal). */
    public static final String AMBOS = "*";

    /**
     * Una afectación del servicio, tal como aparece en la tabla oficial:
     * Línea · Estado (razón general) · Estaciones/tramo afectado · Información adicional.
     */
    public static final int C_ESTADO = 0, C_ELEVADOR = 1, C_MANTENIMIENTO = 2;

    public static final class Afectacion {
        public final String linea;      // "Línea 7" (o "")
        public final int lineaNum;      // 1..7 (o 0) para el logo/color de línea
        public final String lugar;      // estación afectada
        public final String estado;     // encabezado (Estado): "Estación sin servicio", etc.
        public final String direccion;  // sentido / dirección (o "")
        public final String info;       // información adicional
        public final boolean elevador;  // elevador/ascensor (solo movilidad reducida)
        public final int categoria;     // C_ESTADO / C_ELEVADOR / C_MANTENIMIENTO
        /** Imagen adjunta del aviso (p. ej. la tabla de horarios que el tuit trae solo en la
         *  foto), o "". Ruta de NUESTRO servidor (ver {@link #imagenSegura}). */
        public final String imagen;

        public Afectacion(String linea, int lineaNum, String lugar, String estado,
                          String direccion, String info, boolean elevador) {
            this(linea, lineaNum, lugar, estado, direccion, info, elevador,
                    elevador ? C_ELEVADOR : C_ESTADO);
        }

        public Afectacion(String linea, int lineaNum, String lugar, String estado,
                          String direccion, String info, boolean elevador, int categoria) {
            this(linea, lineaNum, lugar, estado, direccion, info, elevador, categoria, "");
        }

        public Afectacion(String linea, int lineaNum, String lugar, String estado,
                          String direccion, String info, boolean elevador, int categoria, String imagen) {
            this.imagen = imagenSegura(imagen);
            this.linea = linea != null ? linea : "";
            this.lineaNum = lineaNum;
            this.lugar = lugar != null ? lugar : "";
            this.estado = estado != null ? estado : "";
            this.direccion = direccion != null ? direccion : "";
            this.info = info != null ? info : "";
            this.elevador = elevador;
            this.categoria = categoria;
        }

        /** Solo la copia guardada en nuestro servidor ("/data/imagen_aviso/<sha1>.jpg"): la app
         *  nunca pide imágenes a X ni a Facebook. Cualquier otra cosa se descarta. */
        public static String imagenSegura(String url) {
            if (url == null) return "";
            String u = url.trim();
            return u.matches("/data/imagen_aviso/[0-9a-f]{40}\\.jpg") ? u : "";
        }

        /** Clave estable de la situación (para no repetir avisos). */
        public String clave() {
            return lineaNum + "|" + estado.toLowerCase() + "|" + lugar.toLowerCase();
        }

        /** Renglón compacto para resúmenes: "Línea N · Estado · Estación". */
        public String resumen() {
            StringBuilder b = new StringBuilder();
            if (!linea.isEmpty()) b.append(linea);
            if (!estado.isEmpty()) b.append(b.length() > 0 ? " · " : "").append(estado);
            if (!lugar.isEmpty()) b.append(b.length() > 0 ? " · " : "").append(lugar);
            return b.toString();
        }
    }

    // Todas las claves de bloqueo son "linea|estacion(norm)", NUNCA solo el nombre: dos líneas (o
    // sistemas) distintos pueden compartir el mismo nombre de estación (p. ej. "La Raza" existe en
    // Metrobús L1 Y L3, sin ser la misma parada física) — bloquear solo por nombre haría que una
    // afectación de UNA línea cerrara también la estación de incluso OTRO sistema con el mismo nombre.
    // Planificador.claveTerminal() normaliza exprés (12X) a su troncal (10X): ordinario y exprés
    // corren por la MISMA vía/estaciones, así que un aviso (real o simulado) en una afecta a la otra
    // -- pero NO junta ramales (11X), que son un trazado físicamente distinto tras el desvío.
    private static String clave(int linea, String nn) { return Planificador.claveTerminal(linea) + "|" + nn; }

    private static final Set<String> afectadas = ConcurrentHashMap.newKeySet();  // "linea|nombre" (ambos sentidos)
    // Bloqueo POR SENTIDO: "linea|estacion" -> {terminal(norm) bloqueada | AMBOS}. General y de movilidad reducida.
    private static final Map<String, Set<String>> porSentido = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> porSentidoMR = new ConcurrentHashMap<>();
    private static final Map<String, Set<String>> simulado = new ConcurrentHashMap<>();   // inyección de prueba
    private static final Set<String> cortes = ConcurrentHashMap.newKeySet();   // "linea|nnA|nnB": corte de tramo (parte la línea) — panel de pruebas
    private static final Set<String> cortesReales = ConcurrentHashMap.newKeySet();   // cortes detectados del feed real (ServicioMB)
    private static final List<Afectacion> lista = new CopyOnWriteArrayList<>();
    // Afectación INFERIDA por estación (no viene literal en ninguna fila scrapeada de ServicioMB):
    // caso L4 "por servicios" (ver ManifestacionesService.bloquearRutaL4()) -- el texto real solo
    // dice "Ruta Sur", sin nombrar cada parada, así que no hay ninguna Afectacion de 'lista' cuyo
    // 'lugar' contenga, p. ej., "Eje Central". Clave "linea|estacion" (misma que bloqueadas()), SOLO
    // para afectacionEstacion() (la carta del mapa) -- aparte de 'lista' para no duplicar cada
    // estación en la tabla de "Estado del servicio" ni en el panel de elevadores/otras (que sí
    // recorren 'lista' completa).
    private static final Map<String, Afectacion> extraPorEstacion = new ConcurrentHashMap<>();
    // Afectaciones de MEXIBÚS (del backend, vía afectaciones_mexibus.json). Van aparte porque el
    // scraper de Metrobús reemplaza 'lista' en cada ciclo; 'lista()' devuelve la UNIÓN de ambas.
    private static final List<Afectacion> mexibus = new CopyOnWriteArrayList<>();
    // Estaciones (norm, con prefijo tal cual las indexa el planificador) bloqueadas por Mexibús
    // "Sin servicio": toda la línea queda inutilizable para el ruteo. Set aparte (no lo pisa Metrobús).
    private static final Set<String> mexibusBloq = ConcurrentHashMap.newKeySet();
    // Metrobús: cierres de UN sentido tomados del panel del servidor (AfectacionesMexibus), clave
    // "linea|estación" → terminales del sentido cerrado. Respaldo de la lectura local de la página
    // de Metrobús (porSentido): si en el teléfono esa lectura falla, el aviso igual llega por el
    // servidor y el planificador lo respeta (caso real: L5 Recreo, obstrucción de carril "sin
    // servicio en dirección a Preparatoria 1", tarjeta visible pero ruta normal bajando ahí).
    private static final Map<String, Set<String>> porSentidoPanel = new ConcurrentHashMap<>();
    // Bases troncales Mexibús (101-104) cuyo EXPRÉS no está disponible ahora mismo (p. ej. "solo se
    // brinda servicio ordinario"): el ordinario sigue corriendo, solo se le quita el exprés como
    // opción -- distinto de mexibusBloq, que bloquea estaciones enteras. Ver AfectMexibusFeed
    // (E_SIN_EXPRES) y Servicios.disponibles().
    private static final Set<Integer> mexibusExpresBloq = ConcurrentHashMap.newKeySet();
    private static volatile String resumen = "";       // nombres/lugares legibles, separados por coma
    private static volatile long actualizado = 0L;

    private Manifestaciones() {}

    /** Claves "linea|estacion" bloqueadas en AMBOS sentidos (compatibilidad; ya no solo el nombre). */
    public static Set<String> bloqueadas() {
        Set<String> s = new HashSet<>(afectadas);
        s.addAll(mexibusBloq);   // líneas Mexibús "sin servicio" (toda la línea)
        for (Map.Entry<String, Set<String>> e : porSentido.entrySet()) {
            if (e.getValue().contains(AMBOS)) s.add(e.getKey());
        }
        // Simulación de prueba (panel oculto de Configuración, ver simular()): bloqueadoHacia() y
        // sentidosBloqueados() ya la consultan para el ruteo, pero esta función (consumida por el mapa,
        // MapFragment.fueraDeServicio) nunca la incluía -- una estación "simulada" bloqueaba
        // correctamente el Planificador pero el marcador seguía viéndose normal en el mapa.
        for (Map.Entry<String, Set<String>> e : simulado.entrySet()) {
            if (e.getValue().contains(AMBOS)) s.add(e.getKey());
        }
        return s;
    }

    /**
     * ¿La estación (de ESA línea) está bloqueada para viajar HACIA la terminal indicada? Considera
     * AMBOS (estación completa) y el sentido específico. Si movilidadReducida, suma los elevadores.
     * terminalNn = nombre normalizado de la terminal del sentido de viaje (o null).
     */
    public static boolean bloqueadoHacia(int linea, String estacionNn, String terminalNn, boolean movilidadReducida) {
        String k = clave(linea, estacionNn);
        if (contiene(simulado, k, terminalNn)) return true;   // simulación de prueba (panel oculto)
        if (afectadas.contains(k)) return true;   // estado en tiempo real: ambos sentidos
        if (mexibusBloq.contains(k)) return true;   // línea Mexibús suspendida (toda la línea)
        if (contiene(porSentido, k, terminalNn)) return true;
        if (contiene(porSentidoPanel, k, terminalNn)) return true;
        return movilidadReducida && contiene(porSentidoMR, k, terminalNn);
    }

    /** Simula una afectación por sentido para PROBAR el planificador (terminalNn null/"" = ambos). */
    public static void simular(int linea, String estacionNn, String terminalNn) {
        simulado.computeIfAbsent(clave(linea, estacionNn), z -> ConcurrentHashMap.newKeySet())
                .add(terminalNn == null || terminalNn.isEmpty() ? AMBOS : terminalNn);
        actualizado = System.currentTimeMillis();
    }

    public static void limpiarSimulado() {
        simulado.clear();
        cortes.clear();
        actualizado = System.currentTimeMillis();
    }

    public static boolean haySimulado() { return !simulado.isEmpty() || !cortes.isEmpty(); }

    /** Corta un tramo entre dos estaciones adyacentes de una línea (no se puede pasar por ahí). */
    public static void cortar(int linea, String nn1, String nn2) {
        if (nn1 == null || nn2 == null) return;
        boolean o = nn1.compareTo(nn2) <= 0;
        cortes.add(linea + "|" + (o ? nn1 : nn2) + "|" + (o ? nn2 : nn1));
        actualizado = System.currentTimeMillis();
    }

    /** ¿El paso entre estas dos estaciones (de esta línea) está cortado? (pruebas o feed real) */
    public static boolean corte(int linea, String nn1, String nn2) {
        if (cortes.isEmpty() && cortesReales.isEmpty()) return false;
        boolean o = nn1.compareTo(nn2) <= 0;
        String k = linea + "|" + (o ? nn1 : nn2) + "|" + (o ? nn2 : nn1);
        return cortes.contains(k) || cortesReales.contains(k);
    }

    /** Reemplaza el conjunto de cortes REALES (partición de línea) detectados del feed ServicioMB.
     *  Se llama en cada ciclo del servicio; si el conjunto cambia, invalida la caché del grafo. */
    public static void reemplazarCortesReales(Set<String> nuevos) {
        Set<String> n = (nuevos == null) ? Collections.<String>emptySet() : nuevos;
        if (cortesReales.equals(n)) return;   // sin cambios: no toca la caché
        cortesReales.clear();
        cortesReales.addAll(n);
        actualizado = System.currentTimeMillis();
    }

    /** Clave de corte estable "linea|nnMenor|nnMayor" para dos estaciones adyacentes. */
    public static String claveCorte(int linea, String nn1, String nn2) {
        if (nn1 == null || nn2 == null) return null;
        boolean o = nn1.compareTo(nn2) <= 0;
        return linea + "|" + (o ? nn1 : nn2) + "|" + (o ? nn2 : nn1);
    }

    /** Firma estable del conjunto de cortes: sirve para invalidar cachés cuando cambia la
     *  topología del grafo (los cortes parten líneas). No cambia con afectaciones normales. */
    public static String cortesClave() {
        if (cortes.isEmpty() && cortesReales.isEmpty()) return "";
        Set<String> u = new HashSet<>(cortes);
        u.addAll(cortesReales);
        List<String> l = new ArrayList<>(u);
        Collections.sort(l);
        StringBuilder b = new StringBuilder();
        for (String s : l) b.append(s).append('|');
        return b.toString();
    }

    /** Sentidos bloqueados en una estación DE ESA LÍNEA: terminales (norm) afectadas, o AMBOS. Vacío
     *  = libre. Una afectación reportada para otra línea (aunque comparta nombre de estación, p. ej.
     *  "La Raza" en L1 y L3) no bloquea esta. */
    public static Set<String> sentidosBloqueados(int linea, String estacionNn, boolean movilidadReducida) {
        String k = clave(linea, estacionNn);
        Set<String> out = new HashSet<>();
        if (afectadas.contains(k)) out.add(AMBOS);
        if (mexibusBloq.contains(k)) out.add(AMBOS);   // línea Mexibús suspendida
        Set<String> a = simulado.get(k);   if (a != null) out.addAll(a);
        Set<String> b = porSentido.get(k);  if (b != null) out.addAll(b);
        Set<String> bp = porSentidoPanel.get(k);  if (bp != null) out.addAll(bp);
        if (movilidadReducida) { Set<String> c = porSentidoMR.get(k); if (c != null) out.addAll(c); }
        return out;
    }

    /** Identificadores de FUENTE para {@link #origenesBloqueo}: a diferencia de {@link #bloqueadas}
     *  (que las une en un solo Set sin decir cuál aportó cada clave), estos permiten distinguirlas.
     *  Solo existen para las fuentes que bloqueadas() REALMENTE puede incluir -- no hay un origen
     *  para elevadores/movilidad reducida (porSentidoMR): bloqueadas() nunca lo consulta, bajo
     *  ninguna condición (ni con movilidadReducida), así que nunca es la causa real de un marcador
     *  gris -- solo afecta la información de accesibilidad (tarjeta de la estación). */
    public static final String ORIGEN_AFECTADA = "afectada";            // Estado del Servicio en vivo
    public static final String ORIGEN_MEXIBUS = "mexibus";              // línea Mexibús "sin servicio"
    public static final String ORIGEN_POR_SENTIDO = "porSentido";       // mantenimiento/cierre, AMBOS sentidos
    public static final String ORIGEN_SIMULADO = "simulado";            // panel de pruebas, AMBOS sentidos

    /**
     * ¿Qué fuente(s) explican EXACTAMENTE que esta estación (de ESA línea) esté en
     * {@link #bloqueadas()} ahora mismo? Replica, fuente por fuente, la MISMA condición que usa
     * bloqueadas() -- incluida su regla de que {@code porSentido}/{@code simulado} solo cuentan si
     * su conjunto de valores contiene {@link #AMBOS} (un bloqueo de un solo sentido existe, pero
     * bloqueadas() no lo considera un cierre total de la estación, así que tampoco se reporta aquí
     * como causa del marcador gris). Puede haber más de una fuente a la vez (p. ej. una simulación
     * AMBOS sobre una estación que también tiene una afectación real: se devuelven ambas). Vacío =
     * bloqueadas() no incluye esta estación ahora mismo.
     *
     * <p>De solo lectura: no lo usa ningún camino de bloqueo/ruteo/mapa existente (bloqueadas(),
     * bloqueadoHacia(), sentidosBloqueados() siguen igual, y SÍ consultan porSentido/simulado sin
     * esta restricción porque para el RUTEO un bloqueo de un solo sentido sigue siendo relevante
     * -- esta función es específicamente sobre bloqueadas(), no sobre el ruteo).
     */
    public static Set<String> origenesBloqueo(int linea, String estacionNn) {
        String k = clave(linea, estacionNn);
        Set<String> out = new HashSet<>();
        if (afectadas.contains(k)) out.add(ORIGEN_AFECTADA);
        if (mexibusBloq.contains(k)) out.add(ORIGEN_MEXIBUS);
        Set<String> ps = porSentido.get(k);
        if (ps != null && ps.contains(AMBOS)) out.add(ORIGEN_POR_SENTIDO);
        Set<String> sim = simulado.get(k);
        if (sim != null && sim.contains(AMBOS)) out.add(ORIGEN_SIMULADO);
        return out;
    }

    /** Motivo por el que una estación está afectada: C_MANTENIMIENTO, C_ELEVADOR o C_ESTADO
     *  (bloqueo/manifestación). Devuelve -1 si no aparece en la lista. Compara por nombre normalizado. */
    public static int razonCierre(String estacionNn) {
        if (estacionNn == null || estacionNn.isEmpty()) return -1;
        int mejor = -1;
        for (Afectacion a : lista) {
            String ln = Planificador.norm(a.lugar == null ? "" : a.lugar);
            if (ln.length() >= 3 && (ln.contains(estacionNn) || estacionNn.contains(ln))) {
                // Prioriza estado (bloqueo/manifestación) sobre mantenimiento y elevador.
                if (a.categoria == C_ESTADO) return C_ESTADO;
                if (mejor == -1 || a.categoria == C_MANTENIMIENTO) mejor = a.categoria;
            }
        }
        return mejor;
    }

    /**
     * Afectación real (Metrobús + Mexibús) que coincide con esta estación DE ESA LÍNEA, o null si
     * ninguna. A diferencia de {@link #razonCierre}, que solo compara nombre (y puede cruzarse entre
     * líneas con estación homónima, p. ej. "La Raza" en L1 y L3), aquí también se exige que la línea
     * de la afectación coincida (normalizada con {@link Planificador#claveTerminal}: ordinario y
     * exprés cuentan como la misma). Pensada para mostrar el aviso en la carta de estación del mapa.
     */
    public static Afectacion afectacionEstacion(int linea, String estacionNn) {
        if (estacionNn == null || estacionNn.length() < 3) return null;
        int lineaN = Planificador.claveTerminal(linea);
        Afectacion mejor = null;
        for (Afectacion a : lista()) {
            if (a.lineaNum <= 0 || Planificador.claveTerminal(a.lineaNum) != lineaN) continue;
            String ln = Planificador.norm(a.lugar == null ? "" : a.lugar);
            if (ln.length() < 3 || !(ln.contains(estacionNn) || estacionNn.contains(ln))) continue;
            if (a.categoria == C_ESTADO) return a;   // prioriza estado (bloqueo/manifestación)
            if (mejor == null || a.categoria == C_MANTENIMIENTO) mejor = a;
        }
        if (mejor != null) return mejor;
        return extraPorEstacion.get(clave(linea, estacionNn));   // p. ej. L4 "por servicios"
    }

    /** Reemplaza el mapa de afectaciones INFERIDAS por estación (ver {@link #extraPorEstacion}). */
    static void setExtraPorEstacion(Map<String, Afectacion> nuevo) {
        extraPorEstacion.clear();
        if (nuevo != null) extraPorEstacion.putAll(nuevo);
    }

    private static boolean contiene(Map<String, Set<String>> m, String est, String term) {
        Set<String> dirs = m.get(est);
        if (dirs == null) return false;
        return dirs.contains(AMBOS) || (term != null && dirs.contains(term));
    }

    public static boolean hay() {
        return !lista.isEmpty() || !afectadas.isEmpty() || !porSentido.isEmpty()
                || !simulado.isEmpty() || !cortes.isEmpty() || !cortesReales.isEmpty();
    }

    public static String resumen() { return resumen; }

    public static long actualizado() { return actualizado; }

    /** Lista completa de afectaciones, solo lectura y SIN repetidas. Junta el scraping local de
     *  Metrobús ({@code lista}) con el panel del servidor ({@code mexibus}), que también trae
     *  Metrobús: la misma afectación llegaba por ambos lados y salía dos veces (p. ej. dos tarjetas
     *  "L2 Goma"). Se compara normalizado (sin acentos/mayúsculas/puntuación); gana la primera. */
    public static List<Afectacion> lista() {
        List<Afectacion> todo = new ArrayList<>(lista.size() + mexibus.size());
        Set<String> vistas = new HashSet<>();
        for (List<Afectacion> fuente : java.util.Arrays.asList(lista, mexibus))
            for (Afectacion a : fuente)
                if (vistas.add(claveDedup(a))) todo.add(a);
        // El panel del servidor junta las afectaciones de una línea en UNA fila ("A / B", "x · y").
        // Si las individuales ya están, esa fila combinada salía como carta extra con todo junto.
        List<Afectacion> sinCombinadas = new ArrayList<>(todo.size());
        for (Afectacion a : todo) if (!esCombinadaRepetida(a, todo)) sinCombinadas.add(a);
        return Collections.unmodifiableList(sinCombinadas);
    }

    /** ¿Es una fila combinada del panel ("estado1 / estado2") cuyas partes ya llegaron por separado
     *  (misma línea, categoría ESTADO)? Cada parte del estado debe coincidir con otra afectación. */
    static boolean esCombinadaRepetida(Afectacion a, List<Afectacion> todas) {
        if (a.categoria != C_ESTADO) return false;
        boolean combinada = a.estado.contains(" / ") || a.lugar.contains(" / ") || a.info.contains(" · ");
        if (!combinada) return false;
        Set<String> estados = new HashSet<>(), lugares = new HashSet<>();
        int otras = 0;
        for (Afectacion b : todas) {
            if (b == a || b.categoria != C_ESTADO || b.lineaNum != a.lineaNum) continue;
            otras++;
            estados.add(Planificador.norm(b.estado));
            lugares.add(Planificador.norm(b.lugar));
        }
        if (otras == 0) return false;
        for (String p : a.estado.split(" / "))
            if (!p.trim().isEmpty() && !estados.contains(Planificador.norm(p))) return false;
        for (String p : a.lugar.split(" / "))
            if (!p.trim().isEmpty() && !lugares.contains(Planificador.norm(p))) return false;
        return true;
    }

    static String claveDedup(Afectacion a) {
        return a.categoria + "|" + a.lineaNum + "|" + Planificador.norm(a.estado) + "|"
                + Planificador.norm(a.lugar) + "|" + Planificador.norm(a.direccion);
    }

    /** Reemplaza las afectaciones de Mexibús (del backend). Devuelve true si cambió. */
    public static boolean setMexibus(List<Afectacion> nuevas) {
        if (nuevas == null) nuevas = new ArrayList<>();
        boolean cambio = mexibus.size() != nuevas.size();
        if (!cambio) {
            java.util.Set<String> a = new java.util.HashSet<>();
            for (Afectacion x : mexibus) a.add(x.clave());
            for (Afectacion x : nuevas) if (!a.contains(x.clave())) { cambio = true; break; }
        }
        mexibus.clear();
        mexibus.addAll(nuevas);
        if (cambio) actualizado = System.currentTimeMillis();
        return cambio;
    }

    /** Estaciones (norm) bloqueadas para el ruteo por líneas Mexibús "sin servicio" (toda la línea). */
    public static void setMexibusBloqueadas(Set<String> nuevas) {
        if (nuevas == null) nuevas = new HashSet<>();
        boolean cambio = !mexibusBloq.equals(nuevas);
        mexibusBloq.clear();
        mexibusBloq.addAll(nuevas);
        if (cambio) actualizado = System.currentTimeMillis();
    }

    /** Cierres de un sentido de Metrobús que vienen del panel del servidor (ver porSentidoPanel).
     *  Las claves llegan ya armadas con la misma forma que clave(). Devuelve true si cambió. */
    public static boolean setMetrobusPorSentidoPanel(Map<String, Set<String>> nuevas) {
        if (nuevas == null) nuevas = new java.util.HashMap<>();
        boolean cambio = !porSentidoPanel.equals(nuevas);
        porSentidoPanel.clear();
        for (Map.Entry<String, Set<String>> e : nuevas.entrySet())
            porSentidoPanel.put(e.getKey(), new HashSet<>(e.getValue()));
        if (cambio) actualizado = System.currentTimeMillis();
        return cambio;
    }

    /** Bases troncales (101-104) cuyo exprés está fuera de servicio ahora mismo (el ordinario sigue). */
    public static void setMexibusExpresBloqueado(Set<Integer> nuevas) {
        if (nuevas == null) nuevas = new HashSet<>();
        boolean cambio = !mexibusExpresBloq.equals(nuevas);
        mexibusExpresBloq.clear();
        mexibusExpresBloq.addAll(nuevas);
        if (cambio) actualizado = System.currentTimeMillis();
    }

    /** ¿El exprés de esta base troncal (101-104) está fuera de servicio ahora mismo? */
    public static boolean expresBloqueado(int base) {
        return mexibusExpresBloq.contains(base);
    }

    /**
     * Actualiza el estado con las estaciones bloqueadas (para ruteo) y la lista completa
     * de afectaciones (para mostrar). Devuelve true si algo cambió respecto al ciclo anterior.
     */
    static boolean actualizar(Set<String> nuevasBloqueadas,
                              Map<String, Set<String>> nuevoPorSentido,
                              Map<String, Set<String>> nuevoPorSentidoMR,
                              List<Afectacion> nuevas, String texto) {
        boolean cambio = !afectadas.equals(nuevasBloqueadas)
                || !porSentido.equals(nuevoPorSentido)
                || !porSentidoMR.equals(nuevoPorSentidoMR)
                || lista.size() != nuevas.size();
        afectadas.clear();
        afectadas.addAll(nuevasBloqueadas);
        porSentido.clear();
        if (nuevoPorSentido != null) porSentido.putAll(nuevoPorSentido);
        porSentidoMR.clear();
        if (nuevoPorSentidoMR != null) porSentidoMR.putAll(nuevoPorSentidoMR);
        lista.clear();
        lista.addAll(nuevas);
        resumen = texto;
        actualizado = System.currentTimeMillis();
        return cambio;
    }
}
