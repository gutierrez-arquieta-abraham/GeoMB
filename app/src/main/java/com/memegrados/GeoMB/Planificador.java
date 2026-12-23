package com.memegrados.GeoMB;

import android.content.Context;

import com.google.android.gms.maps.model.LatLng;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Ruta óptima (menor tiempo estimado) sobre una red de RUTAS: las 7 líneas físicas
 * y los recorridos mixtos (A31, C2, C3, C21, H72), cada uno con su secuencia exacta
 * de estaciones. Viajar en una ruta no cuesta transbordo; cambiar de ruta sí.
 */
// ============================================================
// CLASE    : Planificador
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// El CEREBRO del ruteo: calcula la ruta ÓPTIMA (menor tiempo estimado)
// entre dos estaciones, usando el algoritmo A* sobre un grafo.
//
// ------------------------------------------------------------
// ¿QUÉ ES A*?
// ------------------------------------------------------------
// Es Dijkstra (el algoritmo clásico que explora siempre el nodo pendiente
// más barato primero, con una PriorityQueue) MÁS un heurístico: a cada nodo
// se le suma una estimación de lo que falta para llegar (aquí, distancia en
// línea recta al destino / velocidad máxima), así que explora primero los
// nodos que apuntan hacia el destino en vez de expandirse "a ciegas" en
// todas direcciones por igual. Como el heurístico NUNCA sobreestima el
// tiempo real restante (ver el cálculo de heur[] más abajo), sigue
// garantizando la misma ruta óptima que Dijkstra, solo que revisando menos
// nodos (aquí el "costo" es TIEMPO en segundos).
//
// ------------------------------------------------------------
// EL GRAFO DE GeoMB
// ------------------------------------------------------------
// Nodos = estaciones; aristas = tramos. El costo mezcla:
//   - costoTramo(a,b): distancia real / velocidad media (VEL_MS ≈ 6 m/s)
//     + una parada (DWELL_S). Es por KILOMETRAJE, no por nº de paradas.
//   - esperaExtra(linea): penaliza abordar líneas poco frecuentes (ramales
//     Mexibús mucho; troncales algo; Metrobús nada).
//   - transbordo: viajar en una misma ruta NO cuesta; CAMBIAR de ruta sí
//     (SEG_TRANSBORDO). Correspondencias por cercanía ≤800 m suman caminata.
//
// El grafo incluye las 7 líneas físicas, las rutas mixtas y las variantes
// exprés. Produce un objeto Ruta (pasos + instrucciones + trazo).
// Clase de UTILIDAD (final + métodos static; grafo cacheado).
// ============================================================
public final class Planificador {

    private static final double SEG_TRANSBORDO = 300.0;
    // Penalización de la "vuelta" en estaciones de 2 plataformas (DOS_PLATAFORMAS): en la vida real
    // cuesta SALIR y pagar otro pasaje, no solo caminar. El algoritmo no modela dinero, así que se
    // traduce en un tiempo grande para que Dijkstra la evite si hay una ruta normal, pero SÍ la
    // ofrezca como último recurso en vez de fallar con "no hay ruta" cuando de verdad hace falta.
    private static final double PENAL_PASAJE_EXTRA = 1200.0;
    private static final double VEL_MS = 6.0;      // velocidad media del BRT (~21.6 km/h) para el costo por distancia
    private static final double DWELL_S = 20.0;    // parada en estación (subir/bajar)

    /** Costo (s) de viajar un tramo entre 2 estaciones POR DISTANCIA real (kilometraje) + parada. */
    private static double costoTramo(LatLng a, LatLng b) {
        return Linea.distancia(a, b) / VEL_MS + DWELL_S;
    }

    /**
     * Espera extra (segundos) al abordar una línea, por su frecuencia. El Metrobús pasa seguido
     * (0 extra); las troncales del Mexibús algo menos, y los RAMALES (1A/2A/3A) bastante menos
     * seguido, así que abordarlos "tarda más en mandar una unidad" (p. ej. L2A > L4).
     */
    static double esperaExtra(int linea) {
        LineaId li = LineaId.desde(linea);
        if (li.sistema == LineaId.Sistema.MEXICABLE) return 60.0;        // cablebús: pasa muy seguido
        if (li.variante == LineaId.Variante.EXPRES) return 240.0;        // exprés Mexibús (menos frecuente, pero salta paradas)
        if (li.variante == LineaId.Variante.RAMAL) return 1800.0;        // ramales 1A/2A/3A: paso ~30 min (muy baja frecuencia)
        if (li.sistema == LineaId.Sistema.MEXIBUS) return 120.0;         // troncales Mexibús: +2 min aprox
        return 0.0;                                                      // Metrobús: sin penalización
    }
    private static final double RADIO_CORRESP = 800.0;   // transbordo por CERCANÍA: hasta 800 m se camina
    // Tolerancia para el ancla de origen (ver buscarYConstruir, posOrigenRef): margen sobre la distancia
    // mínima real al andén elegido en el desambiguador para seguir sembrando nodos del MISMO andén físico
    // (varios patrones de ruta por la misma plataforma), sin llegar a confundir otro andén genuinamente
    // distinto de la misma correspondencia (Buenavista, La Raza...), que siempre queda a mucho más.
    private static final double ANCLA_ORIGEN_M = 25.0;

    /**
     * Penalización extra (s) al ABORDAR cierta línea en cierta estación cuando el acceso real es más
     * complicado de lo que sugiere la distancia. En Indios Verdes es bastante más fácil llegar a la L1
     * del Metrobús que a la L7 (estela elevada), así que se penaliza abordar la L7 ahí.
     */
    private static double penalConexion(Stop s) {
        if (s.linea == 7 && s.nn.contains("indios verdes")) return 180.0;
        return 0.0;
    }

    /** Tiempo de caminata (s) para un transbordo a pie de {@code metros} (~1.4 m/s). */
    private static double caminata(double metros) {
        return metros / 1.4;
    }

    /** Nombre para MOSTRAR: quita el prefijo interno "MXB "/"MXC " (Mexibús/Mexicable). */
    public static String sinMxb(String nombre) {
        if (nombre == null) return null;
        String s = (nombre.startsWith("MXB ") || nombre.startsWith("MXC ")) ? nombre.substring(4) : nombre;
        int p = s.indexOf(" (");   // quita el paréntesis "(conexión Metrobús L…)": es solo informativo y se ve mal en el planificador
        return p > 0 ? s.substring(0, p) : s;
    }

    // Nombres (normalizados, sin MXB) que existen en MÁS DE UNA línea → se muestran con su número.
    private static java.util.Set<String> nombresAmbiguos;
    private static boolean ambiguosMxb;
    /** Línea "base" (familia): agrupa ordinario/ramal/exprés (101/111/121→101); Mexicable 201/202 aparte.
     *  Delega en {@link LineaId#base()} (misma clasificación, verificado idéntico en LineaIdTest). */
    private static int baseLinea(int n) {
        return LineaId.desde(n).base().codigo();
    }

    private static synchronized java.util.Set<String> ambiguos(Context ctx) {
        boolean mxb = Modos.mostrarMexibus(ctx);
        if (nombresAmbiguos == null || ambiguosMxb != mxb) {
            java.util.Map<String, Integer> primera = new java.util.HashMap<>();
            java.util.Set<String> amb = new java.util.HashSet<>();
            for (Linea l : GtfsRepository.getRuteables(ctx))
                for (Estacion e : l.estaciones) {
                    String k = norm(sinMxb(e.nombre));
                    int base = baseLinea(l.numero);   // ordinario/ramal/exprés de una misma línea NO desambiguan entre sí
                    Integer ln = primera.get(k);
                    if (ln == null) primera.put(k, base);
                    else if (ln != base) amb.add(k);
                }
            nombresAmbiguos = amb; ambiguosMxb = mxb;
        }
        return nombresAmbiguos;
    }

    /** Versión pública de {@link #etiquetaLineaCorta(int)} para la UI de desambiguación. */
    public static String etiquetaLineaCortaPub(int n) { return etiquetaLineaCorta(n); }

    /** Etiqueta corta de línea para desambiguar: Metrobús "1".."7"; Mexibús "1".."4", "1A/2A/3A". */
    private static String etiquetaLineaCorta(int n) {
        if (n == 111) return "1A";
        if (n == 112) return "2A";
        if (n == 113) return "3A";
        if (n >= 121 && n <= 124) return String.valueOf(n - 120);   // exprés: número de su línea
        if (n >= 200) return String.valueOf(n - 200);               // Mexicable: 201→"1", 202→"2"
        return n >= 100 ? String.valueOf(n - 100) : String.valueOf(n);
    }

    /** Nombre corto para MOSTRAR: corta el "· dirección X" de los andenes H72 de "De la Salle" (ver
     *  ALIAS_H72) -- su nombre REAL en el grafo es verboso a propósito, para poder rutear contra el
     *  andén exacto, pero no hace falta mostrarlo así (defecto real confirmado: el deslizador y los
     *  pines del mapa mostraban el nombre completo). Separado de {@link #nombreMostrar} para poder
     *  usarlo TAMBIÉN al comparar el texto del campo contra el canon ya resuelto (ver resolver() en
     *  PlanificadorFragment) -- si solo se acortara en la pantalla, esa comparación dejaría de
     *  coincidir y el campo volvería a preguntar el desambiguador en cada "Trazar ruta". Ningún
     *  nombre REAL de estación usa "·", así que cortar ahí es seguro. */
    public static String nombreCorto(String nombre) {
        if (nombre == null) return null;   // p. ej. un tramo sin terminal identificada
        int punto = nombre.indexOf(" · ");
        return punto >= 0 ? nombre.substring(0, punto) : nombre;
    }

    /**
     * Nombre para mostrar (sin "MXB "); si ese nombre existe en varias líneas, añade su número
     * para distinguirlo (p. ej. "Las Américas 2" = la Las Américas del Mexibús Línea 2, distinta de
     * la de Línea 1).
     * <p>Defecto real confirmado (reporte del usuario, Deportivo 18 de Marzo L1↔L6 mostrando el
     * MISMO nombre dos veces en la notificación de recorrido, "anterior" y "próxima"): este método
     * tenía un atajo para Metrobús ("el Metrobús no tiene estaciones homónimas reales") que resultó
     * FALSO -- verificado contra datos reales: 20 pares de estaciones Metrobús comparten nombre
     * exacto entre líneas distintas, con separación física real en los 20 (57-429 m, nunca el mismo
     * punto), p. ej. Indios Verdes (L1/L7, 429 m), La Raza (L1/L3, 294 m), Plaza de la República
     * (L1/L4, 353 m), además de Deportivo 18 de Marzo (L1/L6, 231 m). El atajo se quita; Metrobús
     * ahora desambigua igual que Mexibús/Mexicable, vía el mismo conjunto {@link #ambiguos}.</p>
     */
    public static String nombreMostrar(Context ctx, String nombre, int linea) {
        String clean = sinMxb(nombreCorto(nombre));
        if (ctx == null) return clean;   // sin Context no se puede consultar ambiguos() (necesita GtfsRepository)
        return nombreMostrarConAmbiguos(clean, linea, ambiguos(ctx));
    }

    /** Pieza PURA de {@link #nombreMostrar} (separada para poder probarla sin Context/GtfsRepository,
     *  mismo trato que otras funciones puras de este archivo): agrega el sufijo de línea si
     *  {@code limpio} (ya normalizado para mostrar, sin "MXB ") está en el conjunto de nombres
     *  ambiguos (mismo nombre, línea base distinta -- ver {@link #ambiguos}). */
    static String nombreMostrarConAmbiguos(String limpio, int linea, java.util.Set<String> ambiguos) {
        // "[Estación] L#" (pedido del usuario): "Puente de Fierro L4", "Las Américas L2A".
        return ambiguos.contains(norm(limpio)) ? limpio + " L" + etiquetaLineaCorta(linea) : limpio;
    }
    /**
     * Correspondencias MANUALES: transbordos reales que quedan a MÁS de {@link #RADIO_CORRESP}
     * (800 m) y aun así se caminan. Se declaran por (línea, nombre normalizado) en pares.
     */
    private static final String[][] CORRESP_MANUAL = {
            {"7", "paris",                 "1", "reforma"},
            {"4", "delegacion cuauhtemoc", "1", "el chopo"},
            // Confirmadas por el usuario (dic 2026), a distancia caminable:
            {"4", "alcaldia cuauhtemoc",   "1", "el chopo"},              // 239 m (la estación ya no se llama "Delegación")
            {"4", "san lazaro l4 pte",     "5", "san lazaro sur"},        // 38 m
            {"2", "viaducto",              "1", "nuevo leon"},            // 186 m
            {"7", "el caballito",          "3", "hidalgo"},               // 327 m
            {"1", "revolucion",            "4", "mexico tenochtitlan"},
            {"101", "mxb 1ro de mayo",     "102", "mxb las americas"},   // transbordo real Mexibús L1 (1ro de Mayo) – L2 (Las Américas), 288 m
            {"101", "mxb 1ro de mayo",     "112", "mxb las americas"},   // transbordo real Mexibús L1 (1ro de Mayo) – L2A (Las Américas)
            // Mismo cruce que las 2 filas de arriba, mirado desde el EXPRÉS (121): corrManual() compara
            // por línea EXACTA, no por línea base -- sin esto, quien llega a "1ro de Mayo" viajando en
            // TR3/TR4 (línea 121, no 101) no encuentra NINGÚN cruce hacia L2 ahí, así que el A* lo
            // obligaba a bajarse a ordinario desde Vocacional 3 (la última parada común con el exprés)
            // para llegar "como línea 101" y recién ahí poder cruzar -- un desvío real de varios minutos
            // aunque el exprés sí llega hasta 1ro de Mayo. Confirmado con una réplica fiel del A* (mismas
            // fórmulas de costo) sobre los datos reales: con esta fila, el óptimo se queda en exprés todo
            // el tramo y además sale más rápido.
            {"121", "mxb 1ro de mayo",     "102", "mxb las americas"},
            {"121", "mxb 1ro de mayo",     "112", "mxb las americas"},
            // Cruce de Las Américas visto desde "Hospital" (la parada siguiente a 1ro de Mayo en
            // L1/L1 Exprés) -- confirmado por el usuario: a diferencia de 1ro de Mayo, Hospital SOLO
            // conecta con L2A (112), no con L2 ordinario (102). Hospital también existe en el exprés
            // (121), igual que 1ro de Mayo, así que necesita ambas filas (ordinario/exprés) por la
            // misma razón de arriba (corrManual() compara por línea exacta).
            {"101", "mxb hospital",        "112", "mxb las americas"},
            {"121", "mxb hospital",        "112", "mxb las americas"},
            // Defecto real confirmado (reporte del usuario): "Las Américas" es la MISMA terminal física
            // para L2 ordinario (102) y L2A (112) -- mismo nombre exacto, mismo punto -- pero el bucle
            // principal de lineasEnEstacion() se salta cualquier línea con el mismo baseLinea() que la
            // actual (pensado para colapsar ordinario↔exprés, p. ej. 101/121), y baseLinea() también
            // colapsa por error ordinario↔ramal (102 y 112 dan ambos 102), así que esas dos nunca se
            // comparan entre sí aunque compartan nombre y posición. Misma fila manual que el caso
            // 1ro de Mayo/Las Américas, en vez de tocar lineasEnEstacion() (compartida por TODAS las
            // correspondencias de la app -- más riesgo de romper otra cosa).
            {"102", "mxb las americas",    "112", "mxb las americas"},
            {"5", "rio de los remedios",   "112", "mxb rio de los remedios"},   // transbordo real Metrobús L5 – Mexibús L2A (Río de los Remedios)
            // Transbordo real H72 (su propio punto GTFS "Alameda Tacubaya", ver RutasMixtas.H72 y
            // ALIAS_H72) -- Tacubaya troncal de L2, ~110 m. Sin esta fila, un camino que de verdad
            // necesite pasar por ahí (p. ej. venir de L7 por H72 y seguir más allá de Tacubaya en L2)
            // se quedaría sin cruce: mismo nombre normalizado NO coincide ("alameda tacubaya" vs
            // "tacubaya"), así que corrMismaEstacion/nucleoCoincide por sí solos no lo detectan.
            {"2", "alameda tacubaya",      "2", "tacubaya"},
            // Mismo caso que la fila de arriba, pero para los 2 andenes reales de "De la Salle" (H72,
            // ver andenDeLaSalleH72()/ALIAS_H72): antes resolvían contra la troncal en silencio (mismo
            // nombre, sin necesitar esta fila) -- defecto real confirmado: el planificador entonces casi
            // siempre prefería el atajo por la troncal y nunca llegaba a H72, así que el punto/ícono real
            // de estos 2 andenes nunca se usaba. Ahora cada uno es su PROPIO nodo (nombre único, ver
            // construirMixta), así que sí necesitan esta fila para no quedar sin cruce a la troncal.
            {"2", "de la salle direccion alameda tacubaya",     "2", "de la salle"},
            {"2", "de la salle direccion glorieta cuitlahuac",  "2", "de la salle"},
    };

    /** Pares que NUNCA forman correspondencia/transbordo aunque queden cerca (nombres normalizados con
     *  prefijo "mxb "). P. ej. Casa de Morelos (L2) y Puente de Fierro (L2/L4) están próximas pero no
     *  son transbordo real. */
    private static final String[][] EXCL_CORRESP = {
            {"mxb casa de morelos", "mxb puente de fierro"},
            // "1° de Mayo" de Mexibús L2 (102) NUNCA conecta con L1/L1 Exprés (pedido del usuario): su
            // vecina de L1 "1ro de Mayo" queda a ~828 m y Hospital a ~990 m. Bloqueado explícito para que
            // ni un ajuste de coordenadas/nombres ni el aviso de voz lo liguen (el cruce real L1↔L2 es
            // 1ro de Mayo/Hospital ↔ Las Américas, ver CORRESP_MANUAL).
            {"mxb 1 de mayo", "mxb 1ro de mayo"},
            {"mxb 1 de mayo", "mxb hospital"},
            // NOTA: antes había aquí un self-pair {"mxb 1 de mayo","mxb 1 de mayo"} -- "1° de Mayo"
            // de Mexibús L1/L1 Exprés (101/121) y "1° de Mayo" de L2 (102) compartían nombre exacto a
            // ~828 m (justo arriba de RADIO_CORRESP=800, pero expuesto a un futuro ajuste de
            // coordenadas que las acercara). Quedó de sobra al renombrar la de L1 a "1ro de Mayo"
            // (ver CORRESP_MANUAL): ya no comparten nombre normalizado, así que ninguna lógica de
            // nombre+cercanía las puede confundir. La de L2 sigue llamándose "1° de Mayo" tal cual.
    };

    /**
     * Paradas REALES del servicio de apoyo H72/SL01 (GTFS oficial CDMX, agencia MB, route_id
     * B_CMX03SL01 "París - Alameda Tacubaya") que NO existen en ningún catálogo de Línea -- son los
     * mismos puntos sintéticos que dibuja MapFragment.agregarEstacionesH72() (mismas coordenadas,
     * tomadas de stops.txt), quedan a 103-150 m de su estación troncal real de L2 más cercana
     * (Tacubaya/De La Salle). Si el usuario escribe su nombre tal cual lo ve en el mapa (p. ej.
     * "Alameda Tacubaya") esperando trazar una ruta, estacionParecida() antes no las encontraba (no
     * están en getRuteables()) y fallaba con "estación no encontrada" -- el mismo defecto que ya se
     * había corregido para el botón "Cómo llegar aquí" del mapa (MapFragment.EstMapa.nombreRuta),
     * pero nunca para el buscador de texto. Se ofrecen SIEMPRE junto con su estación troncal real en
     * la carta de desambiguación (nunca se fusionan en candidatos(), ver Match.nombreRuta y
     * agruparPorEstacionFisica) a pedido explícito del usuario de activar el desambiguador en vez de
     * resolverlas en silencio -- rutean contra el nombre REAL (índice 3) una vez elegidas.
     * {nombre a mostrar, ícono, posición real GTFS, nombre REAL para Planificador.calcular, nombre
     * EXACTO de la troncal (tal como lo guarda el catálogo real) que debe ofrecer este alias cuando se
     * teclea la troncal directo -- ver su uso en candidatos()}.
     *
     * Los 3 ruteán contra SÍ MISMOS (índice 3 = índice 0), NUNCA contra su troncal real: desde que
     * RutasMixtas.H72 usa estos puntos reales como sus propias paradas (ver Seq#punto y construirMixta,
     * que escoge el andén de "De la Salle" según el sentido del tramo), los 3 SÍ existen como nodos
     * propios del grafo -- elegir cualquiera en la carta traza la ruta real vía H72/L7 en vez de
     * resolver en silencio a la troncal de L2 (que puede llegar por cualquier camino, no necesariamente
     * por H72). Defecto real confirmado para "De la Salle": antes rutear o re-trazar devolvía el nombre
     * de la troncal (índice 3 = "De La Salle"), así que el planificador casi siempre prefería el atajo
     * por la troncal y el andén/ícono real de H72 nunca se usaba -- con el nombre propio, ahora SÍ
     * aparece el cruce real (ver CORRESP_MANUAL, filas nuevas "de la salle direccion ...").
     * El índice 4 (troncal para el disparador del desambiguador al teclear la troncal directo, ver su
     * uso en candidatos()) es DISTINTO del 3 a propósito para los 3: siempre debe ser el nombre EXACTO
     * que devuelve estacionParecida() en runtime -- NO necesariamente el de lineas.json. Para línea 2,
     * GtfsRepository.cargarLineas() REEMPLAZA POR COMPLETO su lista de estaciones con la de
     * estaciones.json si trae esa línea (ver "ofic" ahí, "estaciones oficiales"): ese archivo, no
     * lineas.json, es la fuente real para L2, y ahí el nombre es "De La Salle" (L mayúscula) -- distinto
     * de "De la Salle" en lineas.json, que para L2 nunca se usa. Es una comparación .equals() literal
     * contra e.nombre tal cual lo devuelve el catálogo EN RUNTIME, y con la capitalización equivocada,
     * teclear la troncal directo nunca activaba el desambiguador porque el .equals() nunca coincidía
     * (defecto real confirmado: funcionaba para "Tacubaya" -- misma capitalización en ambos archivos --
     * pero no para "De la Salle").
     */
    private static final Object[][] ALIAS_H72 = {
            {"Alameda Tacubaya", "ic_est_2_2", new LatLng(19.401473, -99.185882), "Alameda Tacubaya", "Tacubaya"},
            {"De la Salle · dirección Alameda Tacubaya", "ic_est_2_4",
                    new LatLng(19.4083683433015, -99.18420775806),
                    "De la Salle · dirección Alameda Tacubaya", "De La Salle"},
            {"De la Salle · dirección Glorieta Cuitláhuac", "ic_est_2_4",
                    new LatLng(19.4090200863265, -99.1834667351685),
                    "De la Salle · dirección Glorieta Cuitláhuac", "De La Salle"},
    };

    /** Entrada de {@link #ALIAS_H72} cuyo nombre a mostrar es EXACTAMENTE {@code canon}, o null. */
    private static Object[] aliasH72Por(String canon) {
        for (Object[] a : ALIAS_H72) if (((String) a[0]).equals(canon)) return a;
        return null;
    }

    /** ¿Debe ofrecerse este alias de H72 (nombre a mostrar {@code aliasNombre}, troncal-disparador
     *  {@code troncalDisparador} -- índices 0 y 4 de su fila en {@link #ALIAS_H72}) como candidato en
     *  {@link #candidatos}, dado el {@code canon} ya resuelto por estacionParecida() y el
     *  {@code texto} tal cual lo tecleó el usuario? Dos disparadores independientes (basta con que
     *  uno se cumpla):
     *  <p>1) TRONCAL: {@code troncalDisparador} coincide EXACTO con {@code canon} -- cubre teclear la
     *  troncal real a secas ("Tacubaya", "De la Salle").
     *  <p>2) PARCIAL: el texto tecleado (4+ letras, para no disparar con un prefijo genérico como
     *  "la"/"de") es, literalmente, el inicio del nombre del alias. Defecto real confirmado: un texto
     *  PARCIAL ("Alameda", sin más) podía calzar mejor por puntaje() con una estación real DISTINTA y
     *  más corta ("Alameda Oriente" de L4, gana por ser 2 letras más corta que "Alameda Tacubaya") --
     *  el alias nunca llegaba a ofrecerse como opción porque estacionParecida() solo devuelve UN
     *  ganador. Paquete-visible: sin Context, se prueba directo en PlanificadorAliasH72Test. */
    static boolean aliasH72OfreceComoCandidato(String aliasNombre, String troncalDisparador, String canon, String texto) {
        if (troncalDisparador.equals(canon)) return true;
        String q = norm(texto);
        return q.length() >= 4 && norm(aliasNombre).startsWith(q);
    }

    /** Entrada de {@link #ALIAS_H72} del andén real de "De la Salle" (H72) para el sentido dado -- ver
     *  su uso en {@code construirMixta}. No depende de Context (ALIAS_H72 es un literal estático), así
     *  que se prueba directo en PlanificadorAliasH72Test. Paquete-visible solo por eso. */
    static Object[] andenDeLaSalleH72(boolean invertir) {
        return aliasH72Por(invertir ? "De la Salle · dirección Alameda Tacubaya"
                : "De la Salle · dirección Glorieta Cuitláhuac");
    }

    /** Nombre REAL para rutear si {@code canon} es exactamente el nombre a MOSTRAR de un alias H72 (ver
     *  {@link #ALIAS_H72}, p. ej. "Alameda Tacubaya" -&gt; "Tacubaya"); si no es un alias, devuelve
     *  {@code canon} sin cambios. Usado para reconocer un campo sin editar que quedó mostrando el
     *  nombre del alias (en vez del real) tras elegirlo en la carta de desambiguación, sin tener que
     *  volver a preguntar en cada retrazado. */
    public static String nombreRutaDeAlias(String canon) {
        Object[] a = aliasH72Por(canon);
        return a != null ? (String) a[3] : canon;
    }

    private static int sistemaLinea(int n) { return n < 100 ? 0 : (n < 200 ? 1 : 2); }

    private static final java.util.Set<String> STOP_NUCLEO = new java.util.HashSet<>(java.util.Arrays.asList(
            "mxb", "mxc", "mb", "conexion", "mexibus", "meksibus", "mexicable", "meksicable",
            "metrobus", "linea", "y", "e"));
    // Igual que P_ACENTOS/P_NO_ALNUM/P_ESPACIOS arriba: precompilado para no disparar ANR, ya que
    // nucleoNombre() se invoca por cada PAR de andenes al construir el grafo de correspondencias (O(n²)).
    private static final Pattern P_TOKEN_LINEA = Pattern.compile("l[0-9]+a?");
    // Cache de resultados: los mismos nombres de andén se comparan una y otra vez en ese bucle O(n²).
    private static final Map<String, String> CACHE_NUCLEO = new HashMap<>();

    /** Núcleo del nombre (sin prefijos de sistema, "conexión" ni tokens de línea l1/l4/l1a). */
    static String nucleoNombre(String nombre) {
        String cached = CACHE_NUCLEO.get(nombre);
        if (cached != null) return cached;
        StringBuilder sb = new StringBuilder();
        for (String w : norm(nombre).split(" ")) {
            if (w.isEmpty() || STOP_NUCLEO.contains(w) || P_TOKEN_LINEA.matcher(w).matches()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
        }
        String n = sb.toString();
        if (CACHE_NUCLEO.size() < 4000) CACHE_NUCLEO.put(nombre, n);
        return n;
    }

    /** ¿Coinciden los núcleos (igual o uno contiene al otro)? Para correspondencias reales entre sistemas. */
    static boolean nucleoCoincide(String a, String b) {
        String na = nucleoNombre(a), nb = nucleoNombre(b);
        if (na.isEmpty() || nb.isEmpty()) return false;
        return na.equals(nb) || na.contains(nb) || nb.contains(na);
    }

    /** ¿El par de nombres está excluido explícitamente de correspondencia (en cualquier orden)? */
    static boolean excluidoCorresp(String na, String nb) {
        // Con o sin el prefijo "mxb " (las paradas del recorrido a veces lo traen y a veces no).
        String a = sinPrefMxb(na), b = sinPrefMxb(nb);
        for (String[] p : EXCL_CORRESP) {
            String p0 = sinPrefMxb(p[0]), p1 = sinPrefMxb(p[1]);
            if ((a.equals(p0) && b.equals(p1)) || (a.equals(p1) && b.equals(p0))) return true;
        }
        return false;
    }
    private static String sinPrefMxb(String n) {
        return n == null ? "" : n.startsWith("mxb ") ? n.substring(4) : n;
    }

    /** ¿El par (línea, nombre) forma una correspondencia manual declarada (en cualquier orden)? */
    static boolean corrManual(int la, String na, int lb, String nb) {
        for (String[] p : CORRESP_MANUAL) {
            int l1 = Integer.parseInt(p[0]), l2 = Integer.parseInt(p[2]);
            if ((la == l1 && lb == l2 && na.equals(p[1]) && nb.equals(p[3]))
                    || (la == l2 && lb == l1 && na.equals(p[3]) && nb.equals(p[1]))) return true;
        }
        return false;
    }

    /** Líneas con las que la parada (línea EXACTA, nombre normalizado -- mismo formato que usa
     *  {@link #corrManual}) tiene una correspondencia MANUAL declarada en {@link #CORRESP_MANUAL}, en
     *  cualquier sentido. Defecto real confirmado: {@code RecorridoService.lineasEnEstacion()} (arma el
     *  texto "correspondencia con línea X" de la VOZ) solo encontraba correspondencias por NOMBRE igual
     *  o núcleo coincidente + cercanía -- nunca consultaba esta tabla, así que pares con nombres que no
     *  comparten ninguna palabra (p. ej. "1ro de Mayo"↔"Las Américas") quedaban sin nombrar en el aviso
     *  de llegada, aunque el A* sí transborde ahí (corrManual() ya lo permite). Colapsa ORDINARIO↔EXPRÉS
     *  con {@link #claveTerminal} (misma línea hablada, p. ej. 121→101) pero NO ramales (112 se queda
     *  112, para poder decir "línea 2A" distinto de "línea 2" -- ver RecorridoService.etiquetaLinea). */
    public static java.util.Set<Integer> corrManualLineas(int linea, String nombreNorm) {
        java.util.Set<Integer> out = new java.util.LinkedHashSet<>();
        for (String[] p : CORRESP_MANUAL) {
            int l1 = Integer.parseInt(p[0]), l2 = Integer.parseInt(p[2]);
            if (linea == l1 && nombreNorm.equals(p[1])) out.add(claveTerminal(l2));
            else if (linea == l2 && nombreNorm.equals(p[3])) out.add(claveTerminal(l1));
        }
        return out;
    }

    private Planificador() {}

    public static final class Paso {
        public final int linea, color;
        public final String origen, destino;
        public final int paradas;
        public final List<LatLng> puntos;
        public final boolean mixta;
        /** true si para ABORDAR este tramo hubo que salir y pagar otro pasaje (vuelta en estación de
         *  2 plataformas, ver {@link #dosPlataformas}): la UI debe avisarlo explícitamente. */
        public final boolean pasajeExtra;
        /** Línea a la que PERTENECE la unidad del tramo, para su etiqueta (RutasMixtas.lineaDuena: C3 que
         *  sale de Colonia del Valle es de L2 aunque {@link #linea} sea 1). Igual a {@link #linea} si no es mixta. */
        public final int lineaServicio;
        Paso(int linea, int color, String origen, String destino, int paradas, List<LatLng> puntos,
             boolean mixta, boolean pasajeExtra) {
            this(linea, color, origen, destino, paradas, puntos, mixta, pasajeExtra, linea);
        }
        Paso(int linea, int color, String origen, String destino, int paradas, List<LatLng> puntos,
             boolean mixta, boolean pasajeExtra, int lineaServicio) {
            this.linea = linea; this.color = color; this.origen = origen; this.destino = destino;
            this.paradas = paradas; this.puntos = puntos; this.mixta = mixta; this.pasajeExtra = pasajeExtra;
            this.lineaServicio = lineaServicio > 0 ? lineaServicio : linea;
        }
    }

    public static final class Instruccion {
        public final String terminal;
        public final String ruta;    // nombre del servicio a mostrar ("L4 Ruta Sur") o null
        public final int linea, color, paradas;
        public final boolean transbordoAntes;
        Instruccion(String terminal, String ruta, int linea, int color, int paradas, boolean transbordoAntes) {
            this.terminal = terminal; this.ruta = ruta; this.linea = linea; this.color = color;
            this.paradas = paradas; this.transbordoAntes = transbordoAntes;
        }
    }

    public static final class Parada {
        public final String nombre;
        public final int linea, color;
        public final boolean transbordo;
        // Cambio de ordinario↔exprés de la MISMA línea base (p. ej. 104↔124): a propósito NO es
        // 'transbordo' (ver su comentario en el bucle que arma 'secuencia', más abajo -- no es una
        // correspondencia real), pero sí se quiere mostrar/anunciar como un cambio de servicio. Campo
        // separado para no afectar nada de lo que ya depende de 'transbordo' en el resto de la app.
        public final boolean cambioServicio;
        public final LatLng pos;
        public final String icono;
        // Sentido de viaje en esta estación de Mexibús, para medir contra el andén de ESE sentido (ver
        // AndenesMxb / distanciaAndenMxb): 1 = sentido A (trazo "ruta"), 2 = sentido B; 0 = no se sabe
        // (se usan los andenes de ambos sentidos).
        public final int ladoMxb;
        /** Línea a la que pertenece la unidad en la que vas en esta parada si es un recorrido mixto de
         *  otra línea (RutasMixtas.lineaDuena); 0 = la de {@link #linea}. Lo usa la voz al abordar. */
        public final int lineaServicio;
        Parada(String nombre, int linea, int color, boolean transbordo, LatLng pos, String icono) {
            this(nombre, linea, color, transbordo, false, pos, icono);
        }
        Parada(String nombre, int linea, int color, boolean transbordo, boolean cambioServicio, LatLng pos, String icono) {
            this(nombre, linea, color, transbordo, cambioServicio, pos, icono, 0);
        }
        Parada(String nombre, int linea, int color, boolean transbordo, boolean cambioServicio, LatLng pos, String icono, int ladoMxb) {
            this(nombre, linea, color, transbordo, cambioServicio, pos, icono, ladoMxb, 0);
        }
        Parada(String nombre, int linea, int color, boolean transbordo, boolean cambioServicio, LatLng pos, String icono,
               int ladoMxb, int lineaServicio) {
            this.nombre = nombre; this.linea = linea; this.color = color;
            this.transbordo = transbordo; this.cambioServicio = cambioServicio; this.pos = pos; this.icono = icono;
            this.ladoMxb = ladoMxb; this.lineaServicio = lineaServicio;
        }
    }

    public static final class Ruta {
        public final List<Paso> pasos;
        public final List<Instruccion> instrucciones;
        public final int paradas, transbordos, minutos;
        public final List<LatLng> trazo;
        public final List<Parada> secuencia;
        Ruta(List<Paso> pasos, List<Instruccion> instrucciones, int paradas, int transbordos,
             int minutos, List<LatLng> trazo, List<Parada> secuencia) {
            this.pasos = pasos; this.instrucciones = instrucciones; this.paradas = paradas;
            this.transbordos = transbordos; this.minutos = minutos; this.trazo = trazo; this.secuencia = secuencia;
        }
    }

    /**
     * Bitácora del recorrido al detectar que vas en OTRO servicio de la misma línea (ordinario ↔
     * exprés, ver RecorridoService.detectarServicioEquivocado): une, de INICIO a FIN,
     *  1) los tramos ya hechos de {@code base} antes del tramo actual (tal como se planearon),
     *  2) el tramo actual con el servicio que de verdad tomaste ({@code real}), desde donde lo abordaste
     *     ({@code base.secuencia[ini]}) hasta el origen de {@code resto}, y
     *  3) {@code resto}: lo recalculado desde la siguiente estación de ese servicio hasta el destino.
     * El tramo 2 y el primero de {@code resto} van en el mismo servicio: se funden en un solo Paso e
     * Instrucción (así los avisos de transbordo siguen alineados con los tramos). null si no se puede
     * armar (el llamador usa {@code resto} a secas).
     */
    static Ruta unirConRecorrido(Context ctx, Ruta base, int ini, int real, Ruta resto) {
        if (base == null || resto == null || resto.pasos.isEmpty() || resto.secuencia.isEmpty()
                || ini < 0 || ini >= base.secuencia.size()) return null;
        int tramo = 0;   // índice del tramo (Paso) que empieza en 'ini' = nº de transbordos antes
        for (int k = 1; k <= ini; k++) if (base.secuencia.get(k).transbordo) tramo++;
        if (tramo > base.pasos.size() || tramo > base.instrucciones.size()) return null;
        Linea l = GtfsRepository.porNumero(ctx, real);
        if (l == null) return null;
        Parada abordo = base.secuencia.get(ini);
        Parada origen = resto.secuencia.get(0);

        // Estaciones del servicio real entre donde abordaste y el origen de lo recalculado (sin este).
        double dA = l.distanciaEn(abordo.pos), dB = l.distanciaEn(origen.pos);
        List<Estacion> entre = new ArrayList<>();
        for (Estacion e : l.estaciones) {
            if (e.soloMapa) continue;
            double de = l.distanciaEn(e.posicion);
            if (dB >= dA ? (de > dA + 15 && de < dB - 15) : (de < dA - 15 && de > dB + 15)) entre.add(e);
        }
        entre.sort((x, y) -> Double.compare(Math.abs(l.distanciaEn(x.posicion) - dA), Math.abs(l.distanciaEn(y.posicion) - dA)));

        List<Parada> seq = new ArrayList<>(base.secuencia.subList(0, ini));
        seq.add(new Parada(abordo.nombre, real, l.color, abordo.transbordo, abordo.pos, abordo.icono));
        for (Estacion e : entre) seq.add(new Parada(e.nombre, real, l.color, false, e.posicion, e.icono));
        seq.addAll(resto.secuencia);

        List<LatLng> geo = geomSentido(ctx, real, abordo.pos, origen.pos);
        List<LatLng> recorrido = geo != null && geo.size() >= 2 ? subRuta(geo, abordo.pos, origen.pos)
                : new ArrayList<>(java.util.Arrays.asList(abordo.pos, origen.pos));
        Paso p0 = resto.pasos.get(0);
        List<LatLng> pts = new ArrayList<>(recorrido);
        pts.addAll(p0.puntos);
        int paradasExtra = entre.size() + 1;
        List<Paso> pasos = new ArrayList<>(base.pasos.subList(0, tramo));
        pasos.add(new Paso(real, p0.color, abordo.nombre, p0.destino, p0.paradas + paradasExtra, pts, p0.mixta, false));
        pasos.addAll(resto.pasos.subList(1, resto.pasos.size()));

        List<Instruccion> ins = new ArrayList<>(base.instrucciones.subList(0, tramo));
        Instruccion i0 = resto.instrucciones.isEmpty() ? null : resto.instrucciones.get(0);
        ins.add(new Instruccion(i0 != null ? i0.terminal : null, i0 != null ? i0.ruta : null, real,
                p0.color, p0.paradas + paradasExtra, tramo > 0));
        if (resto.instrucciones.size() > 1) ins.addAll(resto.instrucciones.subList(1, resto.instrucciones.size()));

        List<LatLng> trazo = new ArrayList<>();
        for (Paso p : pasos) trazo.addAll(p.puntos);
        int paradas = 0;
        for (Paso p : pasos) paradas += p.paradas;
        int transbordos = Math.max(0, pasos.size() - 1);
        int minutos = resto.minutos;   // lo que falta: lo ya recorrido no cuenta
        return new Ruta(pasos, ins, paradas, transbordos, minutos, trazo, seq);
    }

    /** Ruta completa a JSON (para guardar el recorrido en curso y retomarlo si el SO mata la app). */
    static org.json.JSONObject rutaAJson(Ruta r) throws org.json.JSONException {
        org.json.JSONObject o = new org.json.JSONObject();
        o.put("paradas", r.paradas); o.put("transbordos", r.transbordos); o.put("minutos", r.minutos);
        org.json.JSONArray ps = new org.json.JSONArray();
        for (Paso p : r.pasos) {
            org.json.JSONObject j = new org.json.JSONObject();
            j.put("l", p.linea); j.put("c", p.color); j.put("o", p.origen); j.put("d", p.destino);
            j.put("n", p.paradas); j.put("m", p.mixta); j.put("x", p.pasajeExtra); j.put("ls", p.lineaServicio);
            org.json.JSONArray pts = new org.json.JSONArray();
            for (LatLng q : p.puntos) { pts.put(q.latitude); pts.put(q.longitude); }
            j.put("p", pts);
            ps.put(j);
        }
        o.put("pasos", ps);
        org.json.JSONArray is = new org.json.JSONArray();
        for (Instruccion i : r.instrucciones) {
            org.json.JSONObject j = new org.json.JSONObject();
            j.put("t", i.terminal == null ? org.json.JSONObject.NULL : i.terminal);
            j.put("r", i.ruta == null ? org.json.JSONObject.NULL : i.ruta);
            j.put("l", i.linea); j.put("c", i.color); j.put("n", i.paradas); j.put("a", i.transbordoAntes);
            is.put(j);
        }
        o.put("instrucciones", is);
        org.json.JSONArray sq = new org.json.JSONArray();
        for (Parada p : r.secuencia) {
            org.json.JSONObject j = new org.json.JSONObject();
            j.put("n", p.nombre); j.put("l", p.linea); j.put("c", p.color); j.put("t", p.transbordo);
            j.put("cs", p.cambioServicio); j.put("la", p.pos.latitude); j.put("lo", p.pos.longitude);
            j.put("i", p.icono == null ? org.json.JSONObject.NULL : p.icono);
            j.put("lm", p.ladoMxb); j.put("ls", p.lineaServicio);
            sq.put(j);
        }
        o.put("secuencia", sq);
        return o;
    }

    /** Inverso de {@link #rutaAJson}. */
    static Ruta rutaDeJson(org.json.JSONObject o) throws org.json.JSONException {
        List<Paso> pasos = new ArrayList<>();
        List<LatLng> trazo = new ArrayList<>();
        org.json.JSONArray ps = o.getJSONArray("pasos");
        for (int k = 0; k < ps.length(); k++) {
            org.json.JSONObject j = ps.getJSONObject(k);
            org.json.JSONArray a = j.getJSONArray("p");
            List<LatLng> pts = new ArrayList<>();
            for (int q = 0; q + 1 < a.length(); q += 2) pts.add(new LatLng(a.getDouble(q), a.getDouble(q + 1)));
            trazo.addAll(pts);
            pasos.add(new Paso(j.getInt("l"), j.getInt("c"), j.getString("o"), j.getString("d"), j.getInt("n"),
                    pts, j.optBoolean("m"), j.optBoolean("x"), j.optInt("ls", j.getInt("l"))));
        }
        List<Instruccion> ins = new ArrayList<>();
        org.json.JSONArray is = o.getJSONArray("instrucciones");
        for (int k = 0; k < is.length(); k++) {
            org.json.JSONObject j = is.getJSONObject(k);
            ins.add(new Instruccion(j.isNull("t") ? null : j.getString("t"), j.isNull("r") ? null : j.getString("r"),
                    j.getInt("l"), j.getInt("c"), j.getInt("n"), j.optBoolean("a")));
        }
        List<Parada> seq = new ArrayList<>();
        org.json.JSONArray sq = o.getJSONArray("secuencia");
        for (int k = 0; k < sq.length(); k++) {
            org.json.JSONObject j = sq.getJSONObject(k);
            seq.add(new Parada(j.getString("n"), j.getInt("l"), j.getInt("c"), j.getBoolean("t"), j.optBoolean("cs"),
                    new LatLng(j.getDouble("la"), j.getDouble("lo")), j.isNull("i") ? null : j.getString("i"),
                    j.optInt("lm"), j.optInt("ls")));
        }
        return new Ruta(pasos, ins, o.optInt("paradas"), o.optInt("transbordos"), o.optInt("minutos"), trazo, seq);
    }

    // ---- red interna ----

    private static final class Stop {
        final String nombre, nn, icono;
        final LatLng pos;
        final int linea, color;
        Stop(String nombre, String nn, String icono, LatLng pos, int linea, int color) {
            this.nombre = nombre; this.nn = nn; this.icono = icono; this.pos = pos;
            this.linea = linea; this.color = color;
        }
    }

    private static final class Route {
        final String id;
        final String nombreVisible;   // servicio a mostrar (o null)
        final boolean mixta;
        final boolean unaVia;         // solo se recorre hacia adelante (sentido único)
        final Linea linea;            // línea física (null si es un servicio por secuencia)
        final int color;
        final List<Stop> stops = new ArrayList<>();
        Route(String id, String nombreVisible, boolean mixta, boolean unaVia, Linea linea, int color) {
            this.id = id; this.nombreVisible = nombreVisible; this.mixta = mixta;
            this.unaVia = unaVia; this.linea = linea; this.color = color;
        }
    }

    // Patrones precompilados: compilar el regex en cada llamada a norm() disparaba ANR
    // (norm se invoca miles de veces al construir el grafo de correspondencias).
    private static final Pattern P_ACENTOS = Pattern.compile("\\p{Mn}");
    private static final Pattern P_NO_ALNUM = Pattern.compile("[^a-z0-9 ]");
    private static final Pattern P_ESPACIOS = Pattern.compile("\\s+");
    // Cache de resultados: los mismos nombres se normalizan una y otra vez.
    private static final Map<String, String> CACHE_NORM = new HashMap<>();

    public static String norm(String s) {
        if (s == null) return "";
        String cached = CACHE_NORM.get(s);
        if (cached != null) return cached;
        String n = P_ACENTOS.matcher(Normalizer.normalize(s, Normalizer.Form.NFD)).replaceAll("");
        n = P_NO_ALNUM.matcher(n.toLowerCase()).replaceAll(" ");
        n = P_ESPACIOS.matcher(n).replaceAll(" ").trim();
        if (CACHE_NORM.size() < 4000) CACHE_NORM.put(s, n);
        return n;
    }

    /**
     * Sinónimos de estaciones: normaliza lo que escribe el usuario al nombre canónico (el de
     * los datos). La estación se llama "Instituto Politécnico Nacional", así que "IPN" y sus
     * variantes deben redirigir a ese nombre (si no, por cercanía caía en "Mina").
     */
    private static String alias(String q) {
        if (q.equals("ipn") || q.equals("i p n") || q.equals("poli") || q.equals("politecnico")
                || q.contains("politecnico") || q.contains("instituto politecnico"))
            return "instituto politecnico nacional";
        // CEDA = Central de Abastos (varias líneas: L1/L4). El usuario puede teclear su abreviatura.
        if (q.equals("ceda") || q.equals("c e d a")) return "central de abastos";
        return q;
    }

    public static String estacionParecida(Context ctx, String texto) {
        String q = alias(norm(texto));
        if (q.length() < 2) return null;
        String mejor = null;
        int mejorPunt = Integer.MIN_VALUE;
        for (Linea l : GtfsRepository.getRuteables(ctx)) {
            for (Estacion e : l.estaciones) {
                if (e.soloMapa) continue;   // 2º andén a ras: solo mapa, no rutea
                int p = puntaje(norm(e.nombre), q);
                if (p > mejorPunt) { mejorPunt = p; mejor = e.nombre; }
            }
        }
        // Puntos alias de H72 (ver ALIAS_H72): si lo tecleado se parece más a su nombre propio
        // ("Alameda Tacubaya") que a cualquier estación real, gana el alias -- un simple "Tacubaya"
        // sigue resolviendo a la troncal real (score 1000 por igualdad exacta, siempre mayor).
        for (Object[] al : ALIAS_H72) {
            int p = puntaje(norm((String) al[0]), q);
            if (p > mejorPunt) { mejorPunt = p; mejor = (String) al[0]; }
        }
        return mejorPunt >= 100 ? mejor : null;
    }

    /** Un andén candidato: nombre canónico + su línea + posición, para desambiguar estaciones homónimas. */
    public static final class Match {
        public final String nombre; public final int linea; public final LatLng pos; public final String icono;
        /** No-null SOLO para los alias de H72 (ver {@link #ALIAS_H72}): nombre REAL (ruteable) de la
         *  estación troncal asociada -- {@code nombre} aquí es el de MOSTRAR ("Alameda Tacubaya"),
         *  que no existe en ningún catálogo real y haría fallar Planificador.calcular(). Mismo patrón
         *  que MapFragment.EstMapa.nombreRuta. */
        public final String nombreRuta;
        Match(String n, int l, LatLng p, String ic) { this(n, l, p, ic, null); }
        Match(String n, int l, LatLng p, String ic, String nr) { nombre = n; linea = l; pos = p; icono = ic; nombreRuta = nr; }
    }

    /**
     * Andenes (nombre canónico + línea) cuyo nombre coincide EXACTAMENTE con la mejor estación para
     * el texto tecleado. Sirve para decidir si hay ambigüedad: mismo nombre en varias líneas
     * (Las Américas L1/L2) o en varios sistemas (Buenavista Metrobús/Mexibús). Una entrada por línea.
     */
    public static java.util.List<Match> candidatos(Context ctx, String texto) {
        java.util.List<Match> res = new java.util.ArrayList<>();
        String canon = estacionParecida(ctx, texto);
        if (canon == null) return res;
        // Alias de H72 (ver ALIAS_H72): se ofrece como Match propio (icono/posición reales del punto
        // H72) y además se sigue el flujo normal con el nombre REAL de su troncal, para que ambos
        // aparezcan como opciones separadas en la carta de desambiguación -- tanto si se teclea el
        // nombre del alias ("Alameda Tacubaya") como si se teclea directo el de su troncal real
        // ("Tacubaya"): a pedido explícito del usuario, buscar/trazar la troncal a secas también debe
        // activar el desambiguador en vez de resolver en silencio, porque no es la misma estación.
        Object[] aliasH72 = aliasH72Por(canon);
        if (aliasH72 != null) {
            res.add(new Match((String) aliasH72[0], 2, (LatLng) aliasH72[2], (String) aliasH72[1], (String) aliasH72[3]));
            canon = (String) aliasH72[3];
        } else {
            for (Object[] al : ALIAS_H72) {
                if (aliasH72OfreceComoCandidato((String) al[0], (String) al[4], canon, texto)) {
                    res.add(new Match((String) al[0], 2, (LatLng) al[2], (String) al[1], (String) al[3]));
                }
            }
        }
        String cn = norm(sinMxb(canon));   // nombre LIMPIO: agrupa homónimas entre sistemas aunque el nombre completo difiera (p. ej. "Indios Verdes" Metrobús ↔ Mexibús)
        java.util.Set<Integer> vistas = new java.util.HashSet<>();
        boolean mr = Perfil.movilidadReducida(ctx);
        for (Linea l : GtfsRepository.getRuteables(ctx)) {
            if (vistas.contains(l.numero)) continue;
            for (Estacion e : l.estaciones) {
                if (e.soloMapa) continue;
                String ne = norm(sinMxb(e.nombre));
                // Mismo nombre, o una variante que EXTIENDE el nombre con más palabras (p. ej. "Central de
                // Abastos" ↔ "Central de Abastos Chicoloapan" de L3A). Así CEDA también ofrece la de L3A.
                if (ne.equals(cn) || ne.startsWith(cn + " ")) {
                    vistas.add(l.numero);
                    // No ofrecer una estación TOTALMENTE cerrada (bloqueada en ambos sentidos) como
                    // opción: aunque otra línea comparta el nombre (p. ej. "La Raza" en L1 y L3), cada
                    // una se evalúa por SU PROPIA línea, nunca por la de otra homónima.
                    if (!Manifestaciones.sentidosBloqueados(l.numero, norm(e.nombre), mr).contains(Manifestaciones.AMBOS))
                        res.add(new Match(e.nombre, l.numero, e.posicion, e.icono));
                    break;
                }
            }
        }
        return res;
    }

    // Radio para agrupar candidatos homónimos en UNA sola estación física (desambiguación): más
    // angosto que RADIO_CORRESP (800, el de transbordo real) porque aquí el criterio es "¿es
    // literalmente el mismo andén/estación?", no "¿se puede caminar?". Valor original de
    // PlanificadorFragment.agruparCandidatos(), preservado al compartirlo con el mapa general.
    private static final double RADIO_AGRUPAR_ESTACION_FISICA = 400.0;

    /** Agrupa candidatos de {@link #candidatos} por ESTACIÓN FÍSICA real: misma línea base (ordinario/
     *  ramal/exprés cuentan como una) + mismo sistema + co-ubicados (≤ RADIO_AGRUPAR_ESTACION_FISICA).
     *  Dos estaciones con el MISMO nombre pero de líneas base DISTINTAS (p. ej. "Las Américas" en
     *  Mexibús L1 y L2, a ~1067 m) quedan en grupos separados aunque el nombre coincida exacto -- evita
     *  tratarlas como una sola correspondencia. Un grupo con más de un elemento SÍ es una
     *  correspondencia real (misma estación, varios andenes/servicios). Compartido por el
     *  Planificador (desambiguación al trazar) y el mapa general (buscarEstacionEnMapa), para no
     *  duplicar el criterio en dos lugares. */
    public static java.util.List<java.util.List<Match>> agruparPorEstacionFisica(java.util.List<Match> cs) {
        java.util.List<java.util.List<Match>> grupos = new java.util.ArrayList<>();
        for (Match m : cs) {
            java.util.List<Match> g = null;
            for (java.util.List<Match> gr : grupos) {
                Match r = gr.get(0);
                // Un alias de H72 (nombreRuta != null, ver ALIAS_H72) NUNCA se fusiona con otro
                // candidato, ni siquiera con su propia troncal real a <400 m: el usuario pidió
                // explícitamente que se muestren como opciones separadas en la carta, en vez de
                // fusionarse en silencio como el resto de los co-ubicados.
                if (r.nombreRuta == null && m.nombreRuta == null
                        && Servicios.base(r.linea) == Servicios.base(m.linea)
                        && sistemaLinea(r.linea) == sistemaLinea(m.linea)
                        && Linea.distancia(r.pos, m.pos) <= RADIO_AGRUPAR_ESTACION_FISICA) { g = gr; break; }
            }
            if (g == null) { g = new java.util.ArrayList<>(); grupos.add(g); }
            g.add(m);
        }
        return grupos;
    }

    private static int puntaje(String nn, String q) {
        if (nn.equals(q)) return 1000;
        if (nn.startsWith(q)) return 800 - (nn.length() - q.length());
        if (q.length() >= 3 && nn.contains(q)) return 600 - (nn.length() - q.length());
        return 300 - edicion(nn, q) * 50;
    }

    private static int edicion(String a, String b) {
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] cur = new int[b.length() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int costo = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + costo);
            }
            prev = cur;
        }
        return prev[b.length()];
    }

    public static Estacion masCercana(Context ctx, LatLng p) {
        Estacion mejor = null;
        double best = Double.MAX_VALUE;
        for (Linea l : GtfsRepository.getRuteables(ctx)) {
            for (Estacion e : l.estaciones) {
                if (e.soloMapa) continue;   // 2º andén a ras: solo mapa
                double d = Linea.distancia(e.posicion, p);
                if (d < best) { best = d; mejor = e; }
            }
        }
        return mejor;
    }

    /**
     * Estación de una línea que mejor coincide con {@code name}. Si la estación tiene 2 andenes
     * (couplet unidireccional, p. ej. L4/L7: cada andén es un sentido y OTRO cobro), se elige el
     * andén del sentido en curso = el más cercano a la parada previa ({@code ref}); así cada
     * dirección usa su propio andén, sin fusionarlos.
     */
    private static Estacion enLinea(Context ctx, int linea, String name, LatLng ref) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return null;
        String q = norm(name);
        Estacion mejor = null;
        int mejorPunt = Integer.MIN_VALUE;
        List<Estacion> exactas = new ArrayList<>();   // andenes con nombre idéntico (couplet)
        for (Estacion e : l.estaciones) {
            if (e.soloMapa) continue;   // 2º andén a ras (L1): solo mapa, no rutea
            String nn = norm(e.nombre);
            int p = puntaje(nn, q);
            if (p > mejorPunt) { mejorPunt = p; mejor = e; }
            if (nn.equals(q)) exactas.add(e);
        }
        if (exactas.size() >= 2 && ref != null) {
            Estacion cercano = exactas.get(0);
            double best = Double.MAX_VALUE;
            for (Estacion e : exactas) {
                double d = Linea.distancia(e.posicion, ref);
                if (d < best) { best = d; cercano = e; }
            }
            return cercano;
        }
        return mejorPunt >= 100 ? mejor : null;
    }

    // Couplets de una vía (estaciones servidas solo en un sentido), por norm de nombre.
    // Poniente: hacia Tacubaya se sirve Parque Lira; hacia Tepalcates, Antonio Maceo.
    private static final Set<String> L2_IDA = set("rio frio", "general antonio de leon", "parque lira", "coyuya");   // fuera hacia Tepalcates (Coyuya es de una vía, hacia Tacubaya)
    private static final Set<String> L2_VUELTA = set("del moral", "canal de san juan", "nicolas bravo", "antonio maceo"); // fuera hacia Tacubaya
    private static final Set<String> L6_IDA = set("de los misterios", "hospital infantil la villa",
            "416 poniente", "deportivo los galeana", "ampliacion providencia", "volcan de fuego");    // fuera hacia Villa de Aragón
    private static final Set<String> L6_VUELTA = set("482", "414", "416 oriente");                    // fuera hacia El Rosario

    private static Set<String> set(String... xs) {
        return new java.util.HashSet<>(java.util.Arrays.asList(xs));
    }

    /**
     * Estaciones de DOS PLATAFORMAS (una por sentido): para tomar el sentido contrario hay que
     * SALIR y pagar otro pasaje, así que la "vuelta" (ida↔vuelta de la misma línea) NO se ofrece
     * ahí. En las demás (una sola plataforma, bidireccionales) la vuelta es GRATIS: tomas el otro
     * sentido sin salir. L4 y L7 no aplican (estelas: el cobro va dentro de la unidad).
     * Ampliar/ajustar con pruebas. L3 no lleva lista: todas sus estaciones son bidireccionales.
     */
    private static final Map<Integer, Set<String>> DOS_PLATAFORMAS = new HashMap<>();
    static {
        // "La Raza" es de UNA sola plataforma (cambio de sentido gratis): no va en esta lista.
        DOS_PLATAFORMAS.put(1, set("indios verdes", "deportivo 18 de marzo", "euzkaro", "potrero",
                "insurgentes"));
        DOS_PLATAFORMAS.put(2, set("tacubaya", "parque lira", "antonio maceo", "rio frio", "del moral",
                "canal de san juan", "nicolas bravo", "gral antonio de leon", "general antonio de leon",
                "tepalcates"));
        DOS_PLATAFORMAS.put(5, set("rio de los remedios", "314 memorial new s divine", "5 de mayo",
                "vasco de quiroga", "el coyol", "preparatoria 3", "san juan de aragon", "rio de guadalupe",
                "talisman", "victoria", "oriente 101", "rio santa coleta", "rio consulado", "canal del norte"));
        DOS_PLATAFORMAS.put(6, set("de los misterios", "hospital infantil la villa", "482", "414",
                "416 oriente", "416 poniente", "volcan de fuego", "ampliacion providencia",
                "deportivo los galeana", "deportivo galeana"));
        // Mexibús L4 Indios Verdes: 2 andenes (sur/norte) SEPARADOS — cambiar de sentido NO es gratis
        // (se paga otro pasaje). Aplica al ordinario (104) y al exprés (124).
        DOS_PLATAFORMAS.put(104, set("indios verdes conexion metrobus l1 y l7"));
        DOS_PLATAFORMAS.put(124, set("indios verdes conexion metrobus l1 y l7"));
    }

    /** ¿La estación tiene 2 plataformas? (cruzar de sentido cuesta salir y pagar otro pasaje). */
    private static boolean dosPlataformas(int linea, String nn) {
        Set<String> s = DOS_PLATAFORMAS.get(linea);
        return s != null && s.contains(nn);
    }

    /** Terminales canónicas {inicio, final} de las líneas direccionales (L2/L6/L7). */
    public static String[] terminales(int linea) {
        switch (linea) {
            // Metrobús: nombres exactos según lineas.json (primera / última estación de cada línea).
            case 1: return new String[]{"Indios Verdes", "El Caminero"};
            case 2: return new String[]{"Tacubaya", "Tepalcates"};
            case 3: return new String[]{"Pueblo Sta. Cruz Atoyac", "Tenayuca"};
            case 4: return new String[]{"Terminal 1 AICM", "Buenavista"};
            case 5: return new String[]{"Preparatoria 1", "Río de los Remedios"};
            case 6: return new String[]{"El Rosario", "Villa de Aragón"};
            case 7: return new String[]{"Indios Verdes", "Campo Marte"};
            // Mexibús (ordinarios y ramales). OJO: aquí el orden {a, b} SÍ importa (a diferencia de
            // Metrobús 1-7, arriba, no es solo cosmético) -- terminalSentido() en RecorridoService usa
            // este mismo orden para decidir cuál nombre anunciar por voz según hacia dónde avanzas: 'a'
            // debe ser la terminal del lado de índice MENOR en mexibus.json, 'b' la del lado de índice
            // MAYOR. L1 (101/121) y L2 (102) estaban al revés (verificado contra mexibus.json) y la voz
            // anunciaba la terminal contraria a la real.
            case 101: return new String[]{"MXB Ciudad Azteca", "MXB Ojo de Agua"};                            // L1
            case 111: return new String[]{"MXB Ojo de Agua", "MXB Terminal de Pasajeros"};                    // L1A (AIFA)
            case 102: return new String[]{"MXB Las Américas", "MXB La Quebrada"};                             // L2
            case 103: return new String[]{"Pantitlán (conexión Metrobús L4)", "MXB Chimalhuacán"};           // L3
            case 112: return new String[]{"MXB Las Américas", "MXB Río de los Remedios"};                     // L2A (circuito; retorno en Río de los Remedios)
            case 113: return new String[]{"MXB Acuitlapilco", "MXB Central de Abastos Chicoloapan"};           // L3A (circuito; retorno en CEDA Chicoloapan)
            case 104: return new String[]{"MXB La Raza", "MXB Universidad Mexiquense del Bicentenario"};      // L4
            // Mexibús exprés (span principal; algunos servicios tienen terminal intermedia)
            case 121: return new String[]{"MXB Ciudad Azteca", "MXB Ojo de Agua"};                            // L1 Exprés (TR3/TR4; TR4 sale de Central de Abastos)
            case 122: return new String[]{"MXB Ecatepec", "MXB Lechería"};                                    // L2 Exprés (ERO)
            case 123: return new String[]{"Pantitlán (conexión Metrobús L4)", "MXB Chimalhuacán"};           // L3 Exprés
            // Defecto real confirmado: "Indios Verdes" como terminal sur del exprés estaba mal -- La
            // Raza SÍ funciona como terminal de LLEGADA (dirección sur, canon[0]) para el exprés, igual
            // que para el ordinario (case 104, arriba); el exprés simplemente no tiene SALIDA (dirección
            // norte, canon[1], que sigue siendo UMB sin cambios) desde La Raza como sí la tiene el
            // ordinario -- esa asimetría no afecta a canon[0], que es el único valor que cambia aquí.
            case 124: return new String[]{"MXB La Raza", "MXB Universidad Mexiquense del Bicentenario"};      // L4 Exprés
            default: return null;
        }
    }

    /**
     * Terminales POR SERVICIO (además de las dos del eje principal). Algunas líneas Metrobús operan
     * varias rutas cortas con terminales distintas (L4: circuito San Lázaro / Aeropuerto / Alameda /
     * Buenavista; L7: Indios Verdes / Campo Marte / La Diana / Garibaldi / Tacubaya / París). Aquí se
     * listan TODAS para que el aviso de "estación terminal" se dispare en cualquiera de ellas.
     */
    private static final java.util.Map<Integer, String[]> TERMINALES_EXTRA = new java.util.HashMap<>();
    static {
        // Nombres EXACTOS de las variantes de servicio en RutasMixtas / lineas.json (incluye ambas
        // convenciones para las terminales del aeropuerto: "Terminal 1" y "Terminal 1 AICM").
        TERMINALES_EXTRA.put(4, new String[]{"Buenavista", "San Lázaro", "Hidalgo", "Amajac",
                "Pantitlán", "Alameda Oriente", "Terminal 1", "Terminal 2",
                "Terminal 1 AICM", "Terminal 2 AICM"});
        TERMINALES_EXTRA.put(7, new String[]{"Indios Verdes", "Campo Marte", "Hospital Infantil La Villa",
                "La Diana", "Garibaldi", "Glorieta Cuitláhuac", "París"});
        // L3 llega a Pueblo Santa Cruz Atoyac por la mixta A31 (dos grafías: "Santa" y "Sta.").
        TERMINALES_EXTRA.put(3, new String[]{"Pueblo Santa Cruz Atoyac", "Pueblo Sta. Cruz Atoyac", "Tenayuca"});
        // L2A: circuito que sale y termina en Las Américas (retorno en Río de los Remedios). Libertadores de
        // América NO es terminal: es la última estación antes de volver a Las Américas (regla del usuario).
        TERMINALES_EXTRA.put(112, new String[]{"Las Américas", "Río de los Remedios"});
        TERMINALES_EXTRA.put(113, new String[]{"Acuitlapilco", "Central de Abastos Chicoloapan",
                "CEDA Chicoloapan", "Prol. Peñón"});   // L3A
    }

    /** ¿La estación es terminal de la línea (incluye terminales por servicio)? Coincidencia por
     *  igualdad o prefijo del nombre normalizado, para tolerar sufijos ("San Lázaro L4 Pte"). */
    public static boolean esTerminalDe(int linea, String nombre) {
        String nn = norm(sinMxb(nombre));
        String[] t = terminales(linea);
        if (t != null) for (String x : t) if (x != null && coincideTerm(nn, norm(sinMxb(x)))) return true;
        String[] ex = TERMINALES_EXTRA.get(linea);
        if (ex != null) for (String x : ex) if (coincideTerm(nn, norm(x))) return true;
        return false;
    }

    private static boolean coincideTerm(String est, String term) {
        if (term.isEmpty()) return false;
        if (est.equals(term)) return true;
        return est.length() > term.length() && est.startsWith(term) && est.charAt(term.length()) == ' ';
    }

    /**
     * Estaciones (nombre normalizado) que NO se sirven en un sentido de una línea direccional.
     * haciaFinal=true → sentido hacia la terminal final (ida); false → hacia el inicio (vuelta).
     */
    public static Set<String> excluidasSentido(int linea, boolean haciaFinal) {
        if (linea == 2) return haciaFinal ? L2_IDA : L2_VUELTA;
        if (linea == 6) return haciaFinal ? L6_IDA : L6_VUELTA;
        return java.util.Collections.emptySet();
    }

    /** Terminal canónica hacia donde va cada ruta dirigida (por su id), o null. */
    /** Terminales OFICIALES por línea Mexibús troncal/ramal (base 101..104, 111..113), en orden de
     *  visualización. Fuente única para el planificador (dirección) y la tabla de estado de servicio.
     *  Se usan estos nombres aunque la exprés recorte su lista de paradas (p. ej. L4 exprés "termina"
     *  en Indios Verdes, pero como línea la dirección sur es La Raza). */
    private static final java.util.Map<Integer, String[]> TERMINALES_MXB = new java.util.HashMap<>();
    static {
        TERMINALES_MXB.put(101, new String[]{"Ojo de Agua", "Ciudad Azteca"});
        TERMINALES_MXB.put(102, new String[]{"La Quebrada", "Las Américas"});
        TERMINALES_MXB.put(103, new String[]{"Pantitlán", "Chimalhuacán"});
        TERMINALES_MXB.put(104, new String[]{"UMB Tecámac", "La Raza"});
        TERMINALES_MXB.put(111, new String[]{"AIFA", "Ojo de Agua"});
        TERMINALES_MXB.put(112, new String[]{"Las Américas", "Río de los Remedios"});
        TERMINALES_MXB.put(113, new String[]{"Acuitlapilco", "CEDA Chicoloapan"});
        TERMINALES_MXB.put(201, new String[]{"Santa Clara", "La Cañada"});
        TERMINALES_MXB.put(202, new String[]{"Indios Verdes", "Hank González II"});
    }

    /** Clave de terminales de una línea Mexibús: la exprés (12X) usa la de su troncal; ramales (11X) y
     *  troncales (10X) usan su propio número (¡NO {@code Servicios.base}, que mapea 111→101!). */
    static int claveTerminal(int linea) {
        LineaId li = LineaId.desde(linea);
        return li.variante == LineaId.Variante.EXPRES ? LineaId.de(li.sistema, li.numero).codigo() : linea;
    }

    /** Par de terminales "A – B" de una línea Mexibús (para la tabla de estado); null si no aplica. */
    public static String terminalesMexibusPar(int linea) {
        String[] t = TERMINALES_MXB.get(claveTerminal(linea));
        return t == null ? null : t[0] + " – " + t[1];
    }

    /** ¿La cadena {@code oficial} corresponde (por subcadena normalizada, en cualquier dirección) al
     *  nombre de estación {@code est}? */
    private static boolean coincideTerminal(String oficial, String est) {
        String a = norm(sinMxb(oficial)), b = norm(sinMxb(est));
        return a.contains(b) || b.contains(a);
    }

    /** Terminal OFICIAL de una línea Mexibús (base) en el sentido cuyo extremo de línea está en
     *  {@code finPos}. Ancla los nombres oficiales a los extremos reales de la línea ORDINARIA y
     *  devuelve el que corresponde al sentido de viaje (sirve igual para ordinario y exprés). */
    /** Dirección en los circuitos L2A y L3A: de la salida (Las Américas / Acuitlapilco) hasta la estación
     *  de retorno (Río de los Remedios / Central de Abastos Chicoloapan) la dirección es el retorno; de
     *  ahí en adelante, de vuelta a la salida. null si la línea no es circuito o no se ubica la estación. */
    public static String terminalCircuito(Context ctx, int linea, String abordaje) {
        if (linea != 112 && linea != 113) return null;
        String[] t = terminales(linea);
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (t == null || l == null || l.estaciones == null || l.estaciones.isEmpty()) return null;
        int ia = Horarios.idxEnLinea(l, abordaje), ir = Horarios.idxEnLinea(l, t[1]);
        if (ia < 0 || ir < 0) return null;
        return Horarios.nomNombre(ia < ir ? t[1] : t[0]);
    }

    private static String terminalMexibus(Context ctx, int lineaNum, LatLng finPos) {
        int base = claveTerminal(lineaNum);
        String[] par = TERMINALES_MXB.get(base);
        if (par == null || finPos == null) return null;
        Linea ord = GtfsRepository.porNumero(ctx, base);
        if (ord == null) return null;
        Estacion prim = null, ult = null;
        for (Estacion e : ord.estaciones) {
            if (e.soloMapa) continue;
            if (prim == null) prim = e;
            ult = e;
        }
        if (prim == null || ult == null) return null;
        // Asigna cada terminal oficial al extremo (primera/última estación) que le corresponde por nombre.
        String oFirst, oLast;
        if (coincideTerminal(par[0], prim.nombre) || coincideTerminal(par[1], ult.nombre)) {
            oFirst = par[0]; oLast = par[1];
        } else {
            oFirst = par[1]; oLast = par[0];
        }
        double dPrim = Linea.distancia(finPos, prim.posicion);
        double dUlt = Linea.distancia(finPos, ult.posicion);
        return dPrim <= dUlt ? oFirst : oLast;
    }

    // --- Correspondencias forzadas a la misma estación (parada exprés) ---
    private static volatile java.util.Map<Integer, List<LatLng>> expresPosCache;

    /** Posiciones de las paradas EXPRÉS por base troncal (101..104), desde las líneas 12X. */
    private static java.util.Map<Integer, List<LatLng>> expresPos(Context ctx) {
        java.util.Map<Integer, List<LatLng>> m = expresPosCache;
        if (m != null) return m;
        m = new java.util.HashMap<>();
        try {
            for (Linea l : GtfsRepository.getMexibus(ctx)) {
                if (l.numero < 121 || l.numero > 124) continue;
                int base = 100 + l.numero % 10;
                List<LatLng> ps = m.get(base);
                if (ps == null) { ps = new ArrayList<>(); m.put(base, ps); }
                for (Estacion e : l.estaciones) if (!e.soloMapa) ps.add(e.posicion);
            }
        } catch (Exception ignore) {}
        expresPosCache = m;
        return m;
    }

    private static boolean tieneExpres(int linea) { int b = baseLinea(linea); return b >= 101 && b <= 104; }

    /** ¿El andén {@code s} es (o está a ≤60 m de) una parada EXPRÉS de su línea? */
    private static boolean esParadaExpres(Context ctx, Stop s) {
        List<LatLng> ps = expresPos(ctx).get(baseLinea(s.linea));
        if (ps == null) return true;   // esa base no tiene exprés: no restringe
        for (LatLng p : ps) if (Linea.distancia(p, s.pos) <= 60.0) return true;
        return false;
    }

    /** ¿La correspondencia sa↔sb es válida bajo la restricción? Si un lado es troncal con exprés y la
     *  correspondencia es a OTRA base, ese andén debe ser parada EXPRÉS — así el servicio ordinario y el
     *  exprés transbordan en la MISMA estación. */
    private static boolean corrMismaEstacion(Context ctx, Stop sa, Stop sb) {
        if (baseLinea(sa.linea) == baseLinea(sb.linea)) return true;   // mismo grupo (incl. ordinario↔exprés)
        if (tieneExpres(sa.linea) && !esParadaExpres(ctx, sa)) return false;
        if (tieneExpres(sb.linea) && !esParadaExpres(ctx, sb)) return false;
        return true;
    }

    private static String terminalCanonico(String id) {
        if (id == null) return null;
        switch (id) {
            case "L2>": return "Tepalcates";
            case "L2<": return "Tacubaya";
            case "L6>": return "Villa de Aragón";
            case "L6<": return "El Rosario";
            case "L7>": return "Campo Marte";
            case "L7<": return "Indios Verdes";
            default: return null;
        }
    }

    /** ¿Línea troncal LINEAL sin couplet (L1/L3/L5), donde el sentido se decide por índice de estación
     *  y puede tener vueltas cortas documentadas en horarios.json? L2/L6/L7 son couplets de terminal fija
     *  (ver {@link #terminalCanonico}); L4 y Mexibús usan su propia lógica de terminal más abajo. */
    private static boolean esLinealSinCouplet(int linea) {
        return linea == 1 || linea == 3 || linea == 5;
    }

    /** Ruta de una línea física en un sentido (couplet), excluyendo las paradas de la otra vía. */
    private static Route dirRoute(Linea l, String id, boolean ida, Set<String> excluir) {
        // Mexibús (numero >= 100) muestra su nombre ("Mexibús L1") en vez de "L101".
        String visible = l.numero >= 100 ? l.nombre : null;
        // Mexibús: color de su SERVICIO (ordinario o exprés, servicios_mexibus.json), igual que en el mapa.
        int col = ServiciosMexibus.colorServicio(l.numero, l.color);
        Route r = new Route(id, visible, false, true, l, col);
        int n = l.estaciones.size();
        for (int k = 0; k < n; k++) {
            Estacion e = l.estaciones.get(ida ? k : n - 1 - k);
            if (e.soloMapa) continue;   // 2º andén a ras: solo mapa, no rutea
            String nn = norm(e.nombre);
            if (excluir.contains(nn)) continue;
            r.stops.add(new Stop(e.nombre, nn, e.icono, e.posicion, l.numero, col));
        }
        return r;
    }

    /**
     * Agrega al grafo las rutas de los SERVICIOS EXPRÉS Mexibús que tienen lista de paradas propia
     * (servicios_mexibus.json): cada variante (L1 TR3/TR4, L3 Express 1/2/3/Rosa) se rutea como su propia
     * secuencia de UNA VÍA (ida y vuelta), saltando las estaciones que ese servicio no hace. Devuelve el
     * conjunto de líneas 12X que quedaron cubiertas por variantes (para NO agregar además la 12X genérica).
     */
    private static Set<Integer> agregarVariantes(Context ctx, List<Route> rutas) {
        // IDEA "rebuscada" del ruteo exprés: un servicio como "L3 Express 1" NO es una línea
        // aparte en los datos; es un SUBCONJUNTO de paradas de la línea exprés 12X. Por eso,
        // por cada servicio con lista de paradas propia, construimos una RUTA nueva que solo
        // pasa por esas estaciones pero REUSA la geometría de la 12X (así el trazo sigue el
        // corredor real aunque el servicio salte paradas). Detalles:
        //   - idx: mapea nombre-limpio -> estación de la 12X, para resolver cada parada.
        //   - patrones: DEDUPE por trazo; "Rosa" es el mismo recorrido en otra unidad, así que
        //     no se agrega dos veces (TR3 vs TR3 Rosa dan la misma secuencia).
        //   - se agregan ida (">") y vuelta ("<"). 'cubiertas' evita meter además la 12X genérica.
        Set<Integer> cubiertas = new java.util.HashSet<>();
        for (int ex = 121; ex <= 124; ex++) {
            Linea l12 = GtfsRepository.porNumero(ctx, ex);
            if (l12 == null) continue;
            // Índice nombre-limpio → estación de la 12X (para resolver las paradas de cada variante).
            java.util.Map<String, Estacion> idx = new java.util.HashMap<>();
            for (Estacion e : l12.estaciones) if (!e.soloMapa) idx.put(limpiaNom(e.nombre), e);
            boolean agrego = false;
            Set<String> patrones = new java.util.HashSet<>();   // dedupe por patrón (Rosa = mismo trazo que su base)
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, 100 + ex % 10)) {
                if (s.estaciones == null || s.estaciones.size() < 2 || s.codigo == null) continue;
                List<Estacion> ests = new ArrayList<>();
                boolean ok = true;
                StringBuilder clave = new StringBuilder();
                for (String nom : s.estaciones) {
                    Estacion e = resolverEstacion(idx, nom);
                    if (e == null) { ok = false; break; }
                    ests.add(e);
                    clave.append(norm(e.nombre)).append('|');
                }
                if (!ok || ests.size() < 2) continue;
                if (!patrones.add(clave.toString())) continue;   // ese trazo ya se agregó (p. ej. TR3 vs TR3 rosa)
                String vis = (l12.nombre != null ? l12.nombre : ("L" + (ex % 100))) + " " + s.codigo;
                String base = "V" + ex + s.codigo.replaceAll("\\s+", "");
                int col = s.color != 0 ? s.color : l12.color;   // TR3/TR4, Exprés 1/2/3: su color
                rutas.add(rutaDeEstaciones(base + ">", vis, l12, ests, false, col));
                rutas.add(rutaDeEstaciones(base + "<", vis, l12, ests, true, col));
                agrego = true;
            }
            if (agrego) cubiertas.add(ex);
        }
        return cubiertas;
    }

    /** Ruta de UNA VÍA a partir de una secuencia de estaciones (para los servicios exprés por variante).
     *  Se referencia la línea 12X ({@code l12}) para que el trazo use su geometría real (sigue el corredor
     *  aunque el servicio salte estaciones) y las terminales oficiales del sentido. */
    private static Route rutaDeEstaciones(String id, String visible, Linea l12,
                                          List<Estacion> ests, boolean invertir, int color) {
        Route r = new Route(id, visible, false, true, l12, color);
        int n = ests.size();
        for (int k = 0; k < n; k++) {
            Estacion e = ests.get(invertir ? n - 1 - k : k);
            r.stops.add(new Stop(e.nombre, norm(e.nombre), e.icono, e.posicion, l12.numero, color));
        }
        return r;
    }

    /** Nombre limpio para casar variantes con la 12X: sin "MXB", sin paréntesis de conexión, normalizado. */
    private static String limpiaNom(String s) {
        return norm(sinMxb(s.replaceAll("\\(.*?\\)", "")));
    }

    /** Resuelve una parada de variante contra el índice de la 12X: exacto y, si no, por contención
     *  (la clave más corta que contiene o está contenida en el nombre buscado). null si no aparece. */
    private static Estacion resolverEstacion(java.util.Map<String, Estacion> idx, String nombre) {
        String q = limpiaNom(nombre);
        Estacion e = idx.get(q);
        if (e != null) return e;
        Estacion mejor = null; int mejorLen = Integer.MAX_VALUE;
        for (java.util.Map.Entry<String, Estacion> en : idx.entrySet()) {
            String k = en.getKey();
            if (k.isEmpty()) continue;
            if (k.contains(q) || q.contains(k)) {
                if (k.length() < mejorLen) { mejorLen = k.length(); mejor = en.getValue(); }
            }
        }
        return mejor;
    }

    /** Arma un recorrido mixto como ruta de UNA VÍA (opcionalmente invertido para el otro sentido). */
    private static Route construirMixta(Context ctx, RutasMixtas.SeqMixta sm, boolean invertir) {
        int n = sm.estaciones.length;
        Route r = null;
        LatLng prev = null;   // parada previa: para elegir el andén del sentido en curso (couplet L4/L7)
        for (int t = 0; t < n; t++) {
            int k = invertir ? n - 1 - t : t;
            String nombre, icono; LatLng pos;
            // "De la Salle" de H72 (RutasMixtas.H72): el GTFS real trae un andén DISTINTO según el
            // sentido (ver ALIAS_H72) -- "dirección Alameda Tacubaya" prácticamente sobre la troncal
            // (~8 m, se usa de REGRESO: invertir=true, vas hacia Alameda Tacubaya) y "dirección Glorieta
            // Cuitláhuac" a ~112 m de ella (se usa de IDA: invertir=false, vas hacia L7). Antes esta
            // parada resolvía siempre contra el catálogo de la troncal (mismo nombre Y punto en ambos
            // sentidos) -- defecto real confirmado: el planificador casi siempre prefería el atajo por la
            // troncal (mismo nombre que ella = "liga" gratis) y nunca llegaba a usar el andén/ícono real
            // de H72. Ahora cada andén es su PROPIO nodo (nombre único, igual que "Alameda Tacubaya"), así
            // que necesita su propia fila en CORRESP_MANUAL para no quedar sin cruce a la troncal (ver ahí).
            if ("H72".equals(sm.nombre) && sm.lineas[k] == 2 && "De la Salle".equals(sm.estaciones[k])) {
                Object[] al = andenDeLaSalleH72(invertir);
                nombre = (String) al[0]; icono = (String) al[1]; pos = (LatLng) al[2];
            } else if (sm.posiciones[k] != null) {
                // Parada con posición PROPIA (ver RutasMixtas.Seq#punto): un punto real que no está en
                // ningún catálogo de Línea, así que no se resuelve contra uno.
                nombre = sm.estaciones[k]; icono = sm.iconos[k]; pos = sm.posiciones[k];
            } else {
                Estacion e = enLinea(ctx, sm.lineas[k], sm.estaciones[k], prev);
                if (e == null) continue;
                nombre = e.nombre; icono = e.icono; pos = e.posicion;
            }
            Linea lin = GtfsRepository.porNumero(ctx, sm.lineas[k]);
            int col = lin != null ? lin.color : 0;
            if (r == null) r = new Route(sm.nombre + (invertir ? "<" : ""), sm.nombreVisible, true, true, null, col);
            r.stops.add(new Stop(nombre, norm(nombre), icono, pos, sm.lineas[k], col));
            prev = pos;
        }
        return (r != null && r.stops.size() >= 2) ? r : null;
    }

    /** Grafo del planificador (rutas + nodos + aristas), cacheado entre búsquedas. */
    private static final class Grafo {
        final List<Route> rutas;
        final List<int[]> node;
        final int[][] rango;
        final List<List<double[]>> adj;
        Grafo(List<Route> rutas, List<int[]> node, int[][] rango, List<List<double[]>> adj) {
            this.rutas = rutas; this.node = node; this.rango = rango; this.adj = adj;
        }
    }
    private static Grafo grafoCache;
    /** Candado de calcular(): una búsqueda a la vez (ver precalentar). */
    private static final Object CALCULO = new Object();

    /** Arma el grafo del planificador en un hilo de fondo (de baja prioridad) si nadie lo ha armado aún,
     *  para que el primer "Trazar" no pague esa construcción. Cualquier falla se ignora: el primer
     *  calcular() lo vuelve a intentar como siempre. */
    public static void precalentar(Context ctx) {
        if (grafoCache != null) return;
        final Context app = ctx.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                synchronized (CALCULO) {   // si el usuario ya está trazando, espera y ve que ya hay grafo
                    if (grafoCache != null) return;
                    long t0 = Rendimiento.ini();
                    int motivo = motivoFallo; String cerrada = estacionCerrada; int horario = lineaHorarioCerrado;
                    calcular(app, "Indios Verdes", "Insurgentes");
                    motivoFallo = motivo; estacionCerrada = cerrada; lineaHorarioCerrado = horario;   // no deja rastro
                    Rendimiento.fin("Planificador: armar grafo", t0);
                    Rendimiento.hito("Planificador listo");
                }
            } catch (Throwable ignore) {}
        }, "planificador-precalentar");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }
    private static final int GRAFOS_MAX = 3;
    /** Grafos armados por (aeropuerto|mexibus|cortes), los más recientes; siempre bajo el candado CALCULO. */
    private static final java.util.LinkedHashMap<String, Grafo> GRAFOS = new java.util.LinkedHashMap<String, Grafo>(4, 0.75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Grafo> e) { return size() > GRAFOS_MAX; }
    };
    private static boolean grafoAero;
    private static boolean grafoMexibus;
    private static String grafoCortes = null;

    // Motivo del último calcular() que devolvió null (para dar un toast útil al usuario). Cuando los
    // extremos son válidos pero no se halla camino, la causa REAL se distingue con dos re-búsquedas
    // de diagnóstico (ver diagnosticarFallo()): si ignorar el horario de alguna línea destraba un
    // camino, la causa es horario; si no, pero ignorar los cortes activos sí lo destraba, es una
    // afectación que de verdad interrumpe ESTA ruta (no basta con que exista alguna en otra parte de
    // la red); si ninguna de las dos lo destraba, es que de verdad no hay conexión (SIN_RUTA).
    public static final int MOTIVO_OK = 0, MOTIVO_ESTACION_CERRADA = 1, MOTIVO_HORARIO = 2,
            MOTIVO_AFECTACION = 3, MOTIVO_SIN_RUTA = 4;
    public static volatile int motivoFallo = MOTIVO_OK;
    /** Estación (nombre canónico) que quedó fuera de servicio, cuando MOTIVO_ESTACION_CERRADA. */
    public static volatile String estacionCerrada = null;
    /** Línea (código interno) identificada como la que ya cerró, cuando MOTIVO_HORARIO -- 0 si no se
     *  pudo identificar una línea específica (el mensaje cae entonces al genérico "ya terminó por hoy"). */
    public static volatile int lineaHorarioCerrado = 0;

    public static Ruta calcular(Context ctx, String origen, String destino) {
        return calcular(ctx, origen, destino, 0, 0);
    }

    /**
     * Como {@link #calcular(Context, String, String)}, pero fijando la LÍNEA de origen y/o destino
     * (0 = cualquiera). Se usa cuando el usuario desambigua una estación homónima (p. ej. "Las Américas"
     * existe en L1 y L2 sin ser correspondencia, o "Buenavista" en Metrobús y Mexibús): sólo los andenes
     * de la línea elegida son origen/destino válidos.
     */
    public static Ruta calcular(Context ctx, String origen, String destino, int lineaO, int lineaD) {
        return calcular(ctx, origen, destino, lineaO, lineaD, null);
    }

    /** Segundos de sesgo por usar el servicio NO preferido de una línea troncal (soft: permite fallback). */
    private static final double PENAL_SERVICIO = 500.0;   // fija, al abordar/transbordar (desempate en origen)
    // K del modelo C1 de penalTramo (ver más abajo): calibrado experimentalmente en un arnés de diagnóstico
    // fuera del repositorio (barrido de K contra una docena de pares reales en las 4 bases troncales con
    // exprés). 0.75 es el mayor valor que no revierte el sesgo de corredor (RATIO_ESCAPE) en ningún caso
    // probado; valores >=0.90 sí lo hacen en al menos un corredor corto.
    private static final double K_PENAL_TRAMO = 0.75;
    // Margen mínimo (ver calcular()) para aceptar una ruta que abandona la base/corredor preferido en vez
    // de la ruta confinada a ella: la externa debe tardar <= tiempoCorredor / RATIO_ESCAPE. Calibrado en el
    // mismo arnés: 1.10 es el valor más pequeño que ya no deja pasar el rodeo detectado (cruzar a Metrobús
    // L1 y volver) con un margen razonable sobre el punto exacto donde empieza a filtrarse.
    private static final double RATIO_ESCAPE = 1.10;

    /** Penalización al ABORDAR/transbordar una línea Mexibús troncal cuyo servicio (10X ordinario / 12X
     *  exprés) NO es el preferido por el usuario para esa base. Suave: si el preferido no conecta, se usa el otro. */
    private static double penalServicio(int linea, java.util.Map<Integer, Boolean> pref) {
        return noPreferido(linea, pref) ? PENAL_SERVICIO : 0;
    }

    /** Penalización por VIAJAR un tramo (arista de viaje) en el servicio no preferido. Proporcional al
     *  tiempo real de ESE tramo (no una penalización fija por arista): un tramo largo en el servicio no
     *  preferido pesa más que uno corto, en vez de que cada arista cueste lo mismo sin importar su
     *  distancia. Acumulativa por diseño: mientras más se avanza en ordinario cuando se pidió exprés (o
     *  viceversa), más conviene el otro donde exista. {@code costoBaseArista} es el costo YA calculado de
     *  esa arista (costoTramo(a,b), el mismo valor que ya se suma a dist[] antes de llamar aquí). */
    private static double penalTramo(int linea, java.util.Map<Integer, Boolean> pref, double costoBaseArista) {
        return noPreferido(linea, pref) ? K_PENAL_TRAMO * Math.max(0, costoBaseArista - DWELL_S) : 0;
    }

    /** ¿La línea es una troncal Mexibús cuyo servicio NO coincide con el preferido para su base? */
    static boolean noPreferido(int linea, java.util.Map<Integer, Boolean> pref) {
        if (pref == null || pref.isEmpty()) return false;
        LineaId li = LineaId.desde(linea);
        if (li.sistema != LineaId.Sistema.MEXIBUS) return false;
        if (li.variante == LineaId.Variante.RAMAL) return false;   // ramales 1A/2A/3A: sin exprés
        Boolean wantExp = pref.get(LineaId.de(LineaId.Sistema.MEXIBUS, li.numero).codigo());
        if (wantExp == null) return false;
        boolean isExp = li.variante == LineaId.Variante.EXPRES;
        return wantExp != isExp;
    }

    /** ¿El andén (línea {@code lineaNodo}) sirve como origen/destino fijado a {@code lineaFijada}? Acepta la
     *  línea exacta y —si hay preferencia de servicio para esa base— también el otro servicio (10X↔12X),
     *  para que la penalización elija ordinario/exprés en vez de quedar clavado en la base. */
    private static boolean okLineaPref(int lineaFijada, int lineaNodo, java.util.Map<Integer, Boolean> pref) {
        if (lineaFijada == 0 || lineaNodo == lineaFijada) return true;
        if (pref == null) return false;
        int b = baseLinea(lineaFijada);
        return pref.containsKey(b) && baseLinea(lineaNodo) == b;
    }

    /** ¿La línea de {@code s} sigue en servicio, EN ESA ESTACIÓN exacta, en el MOMENTO ESTIMADO de
     *  abordarla (no necesariamente ahora)? Sin datos de horario para esa línea (Horarios.tieneLinea ==
     *  false) se asume que sí -- permisivo, sin horario documentado no se bloquea nada.
     *
     *  OJO: se checa por ESTACIÓN (Horarios.estacionAbierta), no por línea en general -- algunas líneas
     *  Metrobús agrupan bajo el mismo número patrones con recorridos FÍSICAMENTE DISTINTOS (p. ej. L4:
     *  Ruta Norte, Ruta Sur, Aeropuerto-Amajac, Terminal 1-Terminal 2); que la lanzadera del aeropuerto
     *  siga circulando no significa que también lo haga la Ruta Norte en una estación que solo ella
     *  sirve. Para Mexibús esto bloquea el exprés/ramal (línea propia, sin alterno) una vez cerrado su
     *  único horario, empujando al Dijkstra hacia el ordinario. */
    private static boolean lineaAbierta(Context ctx, Stop s, Calendar momento) {
        if (!Horarios.tieneLinea(ctx, s.linea)) return true;
        return Horarios.estacionAbierta(ctx, s.linea, GtfsRepository.porNumero(ctx, s.linea), s.nombre, momento);
    }

    /** Calendario proyectado {@code segundos} adelante de {@code base}, para estimar si una línea de
     *  horario limitado seguirá circulando cuando el viaje realmente llegue a abordarla (no "ahora"). */
    private static Calendar proyectar(Calendar base, double segundos) {
        Calendar c = (Calendar) base.clone();
        c.add(Calendar.SECOND, (int) Math.round(segundos));
        return c;
    }

    /**
     * Como {@link #calcular(Context, String, String, int, int)}, pero con una PREFERENCIA de servicio por
     * línea troncal Mexibús: {@code svcPref} mapea base (101..104) → true (exprés) / false (ordinario).
     * Se aplica como sesgo suave al abordar/transbordar; donde el servicio elegido no llega, cae al otro
     * (p. ej. exprés L2 solo hasta Ecatepec → ordinario el resto).
     */
    public static Ruta calcular(Context ctx, String origen, String destino, int lineaO, int lineaD,
                                java.util.Map<Integer, Boolean> svcPref) {
        return calcular(ctx, origen, destino, lineaO, lineaD, svcPref, null);
    }

    /**
     * Como el anterior, pero ANCLANDO el origen a un andén físico concreto cuando {@code origen}+
     * {@code lineaO} tiene más de un nodo real en el grafo -- caso real confirmado: en correspondencias
     * con plataformas duplicadas (Buenavista, La Raza...) {@code calcular()} siembra TODOS los nodos que
     * coincidan en nombre y línea con el mismo costo inicial, así que el A* termina saliendo del que dé
     * la ruta más barata, no necesariamente el andén que el usuario tocó en el desambiguador (que sí
     * identifica el andén exacto, pero esa identidad se perdía al pasar solo el nombre). Con
     * {@code posOrigenRef} no nulo, solo se siembra el/los nodo(s) físicamente más cercano(s) a esa
     * posición (ver {@link #buscarYConstruir}). {@code null} = comportamiento de siempre, sin anclar.
     */
    public static Ruta calcular(Context ctx, String origen, String destino, int lineaO, int lineaD,
                                java.util.Map<Integer, Boolean> svcPref, LatLng posOrigenRef) {
        long t0 = Rendimiento.ini();
        synchronized (CALCULO) {   // uno a la vez: el grafo y motivoFallo/estacionCerrada son compartidos
            try {
                return calcularInterno(ctx, origen, destino, lineaO, lineaD, svcPref, posOrigenRef);
            } finally {
                Rendimiento.fin("Planificador: calcular", t0);
            }
        }
    }

    /** ¿Es una terminal del AICM (Terminal 1/2 de L4)? Antes bastaba con que el nombre dijera "terminal", y
     *  "MXB Terminal de Pasajeros" (AIFA, L1A) metía el servicio del aeropuerto y reconstruía el grafo. */
    static boolean esTerminalAicm(String nombre) {
        String n = norm(nombre);
        return n.contains("aicm") || n.matches(".*\\bterminal [12]\\b.*");
    }

    private static Ruta calcularInterno(Context ctx, String origen, String destino, int lineaO, int lineaD,
                                        java.util.Map<Integer, Boolean> svcPref, LatLng posOrigenRef) {
        // El servicio AICM (Aeropuerto–Amajac, ~$30) solo se usa si el viaje toca T1/T2;
        // si no, la troncal (~$6). Como T1/T2 solo existen en ese servicio, basta con
        // incluirlo únicamente cuando origen o destino sea una Terminal.
        boolean aeropuerto = esTerminalAicm(origen) || esTerminalAicm(destino);

        // Grafo cacheado (rutas + nodos + aristas): es estático salvo por si incluye el servicio de
        // aeropuerto y por los cortes de línea (que parten la topología). Se reconstruye SOLO cuando
        // eso cambia; las afectaciones normales NO lo invalidan (solo cambian qué nodos son origen/
        // destino válidos, lo cual se checa por consulta en el Dijkstra de abajo). Esto evita rehacer
        // el bucle de transbordos O(n²) en cada búsqueda.
        String cortesKey = Manifestaciones.cortesClave();
        boolean mexibus = Modos.mostrarMexibus(ctx);   // el grafo cambia si se prende/apaga el Mexibús
        List<Route> rutas; List<int[]> node; int[][] rango; List<List<double[]>> adj; int n;
        // Se guardan hasta GRAFOS_MAX grafos por combinación (aeropuerto, Mexibús, cortes): alternar un viaje
        // al AICM con uno normal, o el diagnóstico sin cortes de un "no hay ruta", ya no lo reconstruye
        // cada vez (en gama baja eran 1-3 s por reconstrucción).
        final String claveGrafo = aeropuerto + "|" + mexibus + "|" + cortesKey;
        Grafo enCache = GRAFOS.get(claveGrafo);
        if (enCache != null) {
            grafoCache = enCache; grafoAero = aeropuerto; grafoMexibus = mexibus; grafoCortes = cortesKey;
            rutas = enCache.rutas; node = enCache.node; rango = enCache.rango; adj = enCache.adj;
            n = node.size();
        } else {
        // 1. Construir rutas: 7 líneas físicas + recorridos mixtos + servicios exprés Mexibús por variante.
        rutas = new ArrayList<>();
        // Exprés Mexibús con lista de paradas propia (L1 TR3/TR4, L3 Express 1/2/3/Rosa): se rutea CADA
        // variante como su propia secuencia (salta las estaciones que no hace) en vez de la 12X genérica.
        ServiciosMexibus.cargar(ctx);   // colores de servicio (ver dirRoute/rutaDeEstaciones)
        Set<Integer> exprVariante = agregarVariantes(ctx, rutas);
        for (Linea l : GtfsRepository.getRuteables(ctx)) {
            if (l.numero == 4 || l.numero == 7) continue;   // L4 y L7 se rutean por sus servicios (RutasMixtas)
            if (exprVariante.contains(l.numero)) continue;  // 12X con variantes: se agregaron arriba
            if (l.numero == 2) {           // L2: el este es couplet de una vía → dos rutas dirigidas
                rutas.add(dirRoute(l, "L2>", true, L2_IDA));    // Tacubaya → Tepalcates
                rutas.add(dirRoute(l, "L2<", false, L2_VUELTA)); // Tepalcates → Tacubaya
                continue;
            }
            if (l.numero == 6) {           // L6: couplet de una vía en el tramo oriente
                rutas.add(dirRoute(l, "L6>", true, L6_IDA));    // El Rosario → Villa de Aragón
                rutas.add(dirRoute(l, "L6<", false, L6_VUELTA)); // Villa de Aragón → El Rosario
                continue;
            }
            if (l.numero == 112 || l.numero == 113) {   // L2A/L3A: CIRCUITO de una sola vía (datos en orden del bucle)
                rutas.add(dirRoute(l, "L" + l.numero + "o", true, java.util.Collections.<String>emptySet()));
                continue;
            }
            if (l.numero == 124) {   // L4 Exprés: La Raza es terminal SUR (solo descenso); el ascenso hacia
                // UMB es únicamente en Indios Verdes → se excluye La Raza del sentido NORTE (L124>).
                rutas.add(dirRoute(l, "L124>", true, set("mxb la raza")));   // norte: sin La Raza (no se aborda)
                rutas.add(dirRoute(l, "L124<", false, java.util.Collections.<String>emptySet())); // sur: con La Raza (descenso)
                continue;
            }
            if (l.numero == 3) {   // L3: Buenavista II es en realidad plataforma de L1; los camiones
                // de L3 solo llegan ahí a DESCENSO (nunca se aborda). El ascenso hacia Tenayuca es
                // aparte, en "Buenavista III". Ninguna de las 2 es parte de la troncal base en NINGÚN
                // sentido — se excluyen de L3>/L3< por completo y se rutean solo por el servicio
                // dedicado L3-TB-ida/vuelta (evita además la ambigüedad de Dijkstra entre 2 formas de
                // llegar al mismo punto, como pasó con la lanzadera T1↔T2 vs L4-AA-ida).
                // "La Raza" es igual: un ramal sin salida que se desprende de "Hospital La Raza" (no
                // continúa de largo hacia Circuito ni se llega ahí desde Circuito). Se excluye de la
                // troncal (que conecta Hospital La Raza con Circuito directo) y se agrega aparte como
                // ramal de ida y vuelta (RutasMixtas "L3-Raza"), para no inventar un atajo que no existe.
                Set<String> exclRamales = set("buenavista ii", "buenavista iii", "la raza");
                rutas.add(dirRoute(l, "L3>", true, exclRamales));
                rutas.add(dirRoute(l, "L3<", false, exclRamales));
                continue;
            }
            // L1/L5: dos rutas DIRIGIDAS (ida/vuelta) para poder bloquear y desviar por sentido.
            Set<String> excl = java.util.Collections.<String>emptySet();
            rutas.add(dirRoute(l, "L" + l.numero + ">", true, excl));
            rutas.add(dirRoute(l, "L" + l.numero + "<", false, excl));
        }
        for (RutasMixtas.SeqMixta sm : RutasMixtas.SECUENCIAS) {
            if (!aeropuerto && sm.nombre.startsWith("L4-AA")) continue;   // AICM solo si vas a T1/T2
            // Cada recorrido mixto se arma como ruta de UNA VÍA (sentido bien definido). Si es
            // bidireccional, se agrega también el sentido contrario. Así el bloqueo por sentido
            // atrapa correctamente a los mixtos (C2/C3/C21/A31) que pasan por una estación afectada.
            Route fwd = construirMixta(ctx, sm, false);
            if (fwd != null) rutas.add(fwd);
            if (!sm.unaVia) {
                Route rev = construirMixta(ctx, sm, true);
                if (rev != null) rutas.add(rev);
            }
        }

        // 2. Nodos (ruta, parada) + aristas.
        node = new ArrayList<>();   // {rutaIdx, stopIdx}
        for (int ri = 0; ri < rutas.size(); ri++) {
            for (int si = 0; si < rutas.get(ri).stops.size(); si++) node.add(new int[]{ri, si});
        }
        n = node.size();
        rango = new int[rutas.size()][2];   // primer nodo de cada ruta
        int idx = 0;
        for (int ri = 0; ri < rutas.size(); ri++) { rango[ri][0] = idx; idx += rutas.get(ri).stops.size(); rango[ri][1] = idx; }

        adj = new ArrayList<>();
        for (int i = 0; i < n; i++) adj.add(new ArrayList<>());
        // viajar dentro de la ruta (una vía = solo hacia adelante). tipo 0 = viaje (pasa de largo).
        for (int ri = 0; ri < rutas.size(); ri++) {
            boolean uni = rutas.get(ri).unaVia;
            for (int i = rango[ri][0]; i + 1 < rango[ri][1]; i++) {
                Stop sa = stopDe(rutas, node.get(i)), sb = stopDe(rutas, node.get(i + 1));
                // Tramo CORTADO: no se puede pasar por ahí (parte la línea en dos). Se elimina la arista.
                if (sa.linea == sb.linea && Manifestaciones.corte(sa.linea, sa.nn, sb.nn)) continue;
                double costo = costoTramo(sa.pos, sb.pos);   // por KILOMETRAJE (distancia real), no por nº de paradas
                adj.get(i).add(new double[]{i + 1, costo, 0});
                if (!uni) adj.get(i + 1).add(new double[]{i, costo, 0});
            }
            // Cierre del CIRCUITO (L2A/L3A): del último andén de vuelta al primero, para seguir el bucle.
            String rid = rutas.get(ri).id;
            if (rid != null && (rid.equals("L112o") || rid.equals("L113o"))) {
                int first = rango[ri][0], last = rango[ri][1] - 1;
                if (last > first) {
                    Stop sl = stopDe(rutas, node.get(last)), sf = stopDe(rutas, node.get(first));
                    if (!Manifestaciones.corte(sl.linea, sl.nn, sf.nn))
                        adj.get(last).add(new double[]{first, costoTramo(sl.pos, sf.pos), 0});
                }
            }
        }
        // transbordo: nodos co-ubicados de distinta ruta. tipo 1 = transbordo (requiere estación abierta).
        // Acelerado (mismo resultado, mismo orden de aristas): las paradas y sus datos se sacan UNA vez, y
        // un par solo puede ligarse si está a <= RADIO_CORRESP o es correspondencia manual; así que si ni
        // la diferencia de LATITUD (cota inferior exacta de Linea.distancia) cabe en el radio ni ambos andenes
        // salen en CORRESP_MANUAL, se descarta sin más cálculos. Antes eran ~1 millón de pares completos:
        // ~0.5 s en PC y ~10 s en gama baja solo en este bucle.
        Stop[] stN = new Stop[n];
        int[] rutaN = new int[n];
        double[] latN = new double[n];
        boolean[] enManual = new boolean[n];
        java.util.Set<String> clavesManual = new java.util.HashSet<>();
        for (String[] p : CORRESP_MANUAL) { clavesManual.add(p[0] + "|" + p[1]); clavesManual.add(p[2] + "|" + p[3]); }
        for (int i = 0; i < n; i++) {
            stN[i] = stopDe(rutas, node.get(i));
            rutaN[i] = node.get(i)[0];
            latN[i] = stN[i].pos.latitude;
            enManual[i] = clavesManual.contains(stN[i].linea + "|" + stN[i].nn);
        }
        final double latMax = RADIO_CORRESP / 111320.0 * (1 + 1e-9);   // Linea.distancia: dy = Δlat · 111320
        for (int a = 0; a < n; a++) {
            Stop sa = stN[a];
            for (int b = a + 1; b < n; b++) {
                if (rutaN[a] == rutaN[b]) continue;
                if (!(enManual[a] && enManual[b]) && Math.abs(latN[a] - latN[b]) > latMax) continue;
                Stop sb = stN[b];
                // Correspondencia por CERCANÍA: dos andenes de distinta ruta a <= 800 m se caminan
                // (o una correspondencia manual declarada más lejana).
                double dpar = Linea.distancia(sa.pos, sb.pos);
                if (excluidoCorresp(sa.nn, sb.nn)) continue;   // par excluido (p. ej. Casa de Morelos ↔ Puente de Fierro)
                // En Metrobús (líneas <100) NO vale la correspondencia por cercanía: solo transbordan
                // andenes del MISMO nombre (misma estación/interconexión) o un transbordo sistemático
                // declarado. Así no aparecen transbordos falsos entre estaciones vecinas de distinto
                // nombre (p. ej. "Río Bamba" con una estación de L1 a <800 m). Mexibús y los cruces entre
                // sistemas sí caminan hasta 800 m.
                boolean mismoSis = sistemaLinea(sa.linea) == sistemaLinea(sb.linea);
                boolean liga;
                if (mismoSis) {
                    // MISMO sistema (Metrobús, Mexibús o Mexicable): MISMO nombre, o mismo NÚCLEO como
                    // respaldo (p. ej. Buenavista L1/L4 vs "Buenavista II"/"Buenavista III" de L3, o
                    // "Etiopía" vs "Etiopía-Plaza de la Transparencia": mismo andén, nombre con sufijo
                    // distinto), además CO-UBICADAS (≤ RADIO_CORRESP). Puente de Fierro L2↔L4 está en el
                    // mismo punto → transbordo; pero "San Cristóbal" existe en L2 y L4 a ~1.2 km con el
                    // mismo nombre → NO es correspondencia (el radio ya lo descarta).
                    liga = ((sa.nn.equals(sb.nn) || nucleoCoincide(sa.nn, sb.nn)) && dpar <= RADIO_CORRESP)
                            || corrManual(sa.linea, sa.nn, sb.linea, sb.nn);
                } else {
                    // Entre sistemas (Mexibús↔Mexicable/Metrobús): cercanía Y núcleo del nombre coincidente,
                    // para no inventar transbordos falsos (p. ej. Cerro Gordo ↔ Santa Clara Mexicable a 500 m).
                    liga = (dpar <= RADIO_CORRESP && nucleoCoincide(sa.nn, sb.nn))
                            || corrManual(sa.linea, sa.nn, sb.linea, sb.nn);
                }
                if (!liga) continue;
                // Vuelta (ida↔vuelta de la MISMA línea): GRATIS solo en estaciones de una sola
                // plataforma (bidireccionales), donde tomas el otro sentido sin salir. En las de
                // 2 plataformas hay que SALIR y pagar OTRO pasaje -- no es gratis, pero SÍ se ofrece
                // como último recurso (PENAL_PASAJE_EXTRA) en vez de fallar con "no hay ruta" cuando
                // de verdad hace falta (p. ej. un corte solo en un sentido); el Paso resultante se
                // marca (pasajeExtra) para que la UI avise en vez de mostrarlo como una vuelta normal.
                Route ra = rutas.get(node.get(a)[0]), rb = rutas.get(node.get(b)[0]);
                boolean pasajeExtra = ra.linea != null && ra.linea == rb.linea
                        && dosPlataformas(ra.linea.numero, sa.nn);
                // L7 (estela, cobro a bordo): los 2 andenes de una estación son de sentidos opuestos
                // y cada uno es OTRO cobro; no hay vuelta gratis entre ellos. (L4 no: tiene 1 andén
                // por estación y sus servicios sí requieren transbordo entre sí.)
                if (sa.linea == sb.linea && sa.linea == 7 && sa.nn.equals(sb.nn)) continue;
                // Costo del transbordo = overhead base + caminata (según distancia, hasta 800 m) +
                // espera por frecuencia de la línea que se ABORDA (ramales Mexibús pasan menos seguido).
                double cam = caminata(dpar) + (pasajeExtra ? PENAL_PASAJE_EXTRA : 0);
                adj.get(a).add(new double[]{b, SEG_TRANSBORDO + cam + esperaExtra(sb.linea) + penalConexion(sb), 1});
                adj.get(b).add(new double[]{a, SEG_TRANSBORDO + cam + esperaExtra(sa.linea) + penalConexion(sa), 1});
            }
        }
            grafoCache = new Grafo(rutas, node, rango, adj);
            grafoAero = aeropuerto; grafoMexibus = mexibus; grafoCortes = cortesKey;
            GRAFOS.put(claveGrafo, grafoCache);
        }

        // 3-4. Búsqueda del camino + reconstrucción de la Ruta (ver buscarYConstruir()).
        //
        // D+E: cuando el usuario fijó una preferencia de servicio (svcPref), primero se busca una ruta
        // CONFINADA a la(s) base(s) troncal(es) preferida(s) -- Exprés/Ordinario siguen siendo
        // intercambiables dentro de cada base (okLineaPref no cambia), así que el fallback entre ambos
        // cuando uno no cubre el recorrido sigue funcionando igual que siempre. Solo si esa ruta
        // confinada no existe, o si una ruta SIN confinar resulta al menos RATIO_ESCAPE veces más
        // rápida, se acepta abandonar la base preferida. Sin preferencia (la enorme mayoría de las
        // llamadas, incluida la propia ruta "base" que PlanificadorFragment calcula antes de preguntar
        // el servicio), esto es exactamente una sola búsqueda sin confinar -- igual que siempre.
        if (svcPref == null || svcPref.isEmpty()) {
            return buscarYConstruir(ctx, rutas, node, rango, adj, n, origen, destino, lineaO, lineaD, svcPref, null, posOrigenRef);
        }
        java.util.Set<Integer> basesPreferidas = svcPref.keySet();
        Ruta corredor = buscarYConstruir(ctx, rutas, node, rango, adj, n, origen, destino, lineaO, lineaD, svcPref, basesPreferidas, posOrigenRef);
        Ruta externa = buscarYConstruir(ctx, rutas, node, rango, adj, n, origen, destino, lineaO, lineaD, svcPref, null, posOrigenRef);
        if (corredor == null) return externa;   // la base preferida no conecta en absoluto: no hay otra opción
        if (externa == null) {
            // No debería ocurrir (la búsqueda sin confinar nunca tiene MENOS opciones que la confinada),
            // pero por seguridad se restaura el estado de éxito que ya había dejado 'corredor'.
            motivoFallo = MOTIVO_OK; estacionCerrada = null; lineaHorarioCerrado = 0;
            return corredor;
        }
        return externa.minutos <= corredor.minutos / RATIO_ESCAPE ? externa : corredor;
    }

    /**
     * Núcleo de {@link #calcular(Context, String, String, int, int, java.util.Map)}: A* de origen a
     * destino sobre el grafo ya construido, más la reconstrucción de la {@link Ruta} resultante.
     * Separado de calcular() para poder correrlo DOS VECES cuando hay preferencia de servicio activa
     * (ver ahí): una confinada a {@code confinarBases} (FASE 1, corredor) y otra sin confinar (FASE 2,
     * ruta externa), para comparar cuál usar. {@code confinarBases} null o vacío = sin confinar (el
     * comportamiento de siempre, para cualquier llamada sin preferencia de servicio). Cuando SÍ hay
     * confinamiento, ningún TRANSBORDO puede llegar a un nodo cuya base (baseLinea) esté fuera del
     * conjunto -- Exprés y Ordinario de la MISMA base nunca se filtran entre sí (comparten baseLinea),
     * así que esto nunca convierte la preferencia de servicio en una restricción dura, solo impide
     * abandonar la base por completo sin pasar por la comparación de calcular().
     */
    private static Ruta buscarYConstruir(Context ctx, List<Route> rutas, List<int[]> node, int[][] rango,
            List<List<double[]>> adj, int n, String origen, String destino, int lineaO, int lineaD,
            java.util.Map<Integer, Boolean> svcPref, java.util.Set<Integer> confinarBases, LatLng posOrigenRef) {
        String on = norm(origen), dn = norm(destino);
        // Momento de salida (ahora): sirve para proyectar, al abordar cada línea de horario limitado
        // (exprés/ramal Mexibús), si seguirá circulando cuando el viaje realmente llegue a ese punto.
        Calendar ahoraBase = Calendar.getInstance();
        double[] dist = new double[n];
        int[] prev = new int[n];
        boolean[] esDest = new boolean[n];
        boolean hayDest = false, haySrc = false;
        // Un destino cerrado EN SU SENTIDO no es válido (no puedes bajar ahí); pasar de largo sí.
        // Destinos válidos (una sola vez; no depende de la restricción).
        for (int i = 0; i < n; i++) {
            Stop sd = stopDe(rutas, node.get(i));
            if (sd.nn.equals(dn) && okLineaPref(lineaD, sd.linea, svcPref) && !nodoBloqueado(ctx, rutas, node.get(i))) {
                esDest[i] = true; hayDest = true;
            }
        }
        for (int i = 0; i < n; i++) {
            Stop s = stopDe(rutas, node.get(i));
            if (s.nn.equals(on) && okLineaPref(lineaO, s.linea, svcPref) && !nodoBloqueado(ctx, rutas, node.get(i))) { haySrc = true; break; }
        }
        if (!haySrc || !hayDest) {
            // El origen o el destino no tienen ningún andén abierto: la estación está fuera de servicio.
            motivoFallo = MOTIVO_ESTACION_CERRADA;
            estacionCerrada = !haySrc ? origen : destino;
            return null;
        }

        // Ancla de origen (ver calcular(..., posOrigenRef)): si el nombre+línea de origen tiene más de
        // un nodo real (plataformas duplicadas de una correspondencia), sin esto se siembran TODOS con
        // el mismo costo y el A* sale del que dé la ruta más barata, no del andén que el usuario tocó en
        // el desambiguador. Se calcula la distancia MÍNIMA real entre posOrigenRef y cualquier candidato
        // válido; solo se sembrarán los que queden dentro de ese mínimo + un margen de tolerancia (GPS/
        // coordenada del catálogo, no para distinguir dos andenes genuinamente distintos).
        double minDistOrigen = Double.MAX_VALUE;
        if (posOrigenRef != null) {
            for (int i = 0; i < n; i++) {
                Stop s = stopDe(rutas, node.get(i));
                if (s.nn.equals(on) && okLineaPref(lineaO, s.linea, svcPref) && !nodoBloqueado(ctx, rutas, node.get(i)))
                    minDistOrigen = Math.min(minDistOrigen, Linea.distancia(s.pos, posOrigenRef));
            }
        }

        // Heurístico de A*: distancia en línea recta (misma fórmula que costoTramo, Linea.distancia)
        // de cada nodo al destino válido MÁS CERCANO, dividida entre VEL_MS -- nunca sobreestima el
        // tiempo real restante, porque todo tramo real cuesta AL MENOS su distancia en línea recta / VEL_MS
        // (los transbordos, esperas y sesgos de servicio solo SUMAN costo encima, nunca restan). Al
        // ser la MISMA fórmula de distancia que ya usa costoTramo (no otra aproximación), el heurístico
        // queda consistente por construcción, no solo admisible. Se calcula UNA vez (no depende de
        // 'restringir' ni cambia entre pasadas) y se reusa en las dos pasadas de abajo.
        List<LatLng> destPos = new ArrayList<>();
        for (int i = 0; i < n; i++) if (esDest[i]) destPos.add(stopDe(rutas, node.get(i)).pos);
        double[] heur = new double[n];
        for (int i = 0; i < n; i++) {
            LatLng p = stopDe(rutas, node.get(i)).pos;
            double mejor = Double.MAX_VALUE;
            for (LatLng dp : destPos) mejor = Math.min(mejor, Linea.distancia(p, dp) / VEL_MS);
            heur[i] = mejor;
        }

        // A*. 1ª pasada RESTRINGIENDO las correspondencias de troncales con exprés a sus paradas
        // exprés (ordinario y exprés transbordan en la MISMA estación). Si no hay ruta, 2ª pasada sin
        // restricción (respaldo, para no dejar sin ruta trayectos cuyo único transbordo es ordinario).
        // ========================================================
        // NÚCLEO A* (parte "rebuscada"): camino de menor TIEMPO
        // ========================================================
        // Se corre HASTA DOS VECES ('restringir' = true, luego false): la 1ª pasada
        // exige que las correspondencias exprés sean en la MISMA estación (ruta más
        // "limpia"); si no halla camino, la 2ª relaja esa regla (respaldo).
        //
        // A* en breve (es Dijkstra + heur[] para explorar menos nodos, MISMA garantía de óptimo
        // porque heur[] nunca sobreestima -- ver arriba):
        //   - dist[i]: mejor tiempo REAL conocido hasta el nodo i (empieza en ∞); esto es 'g'.
        //   - pq (PriorityQueue): guarda {f, nodo, g} y saca SIEMPRE el f = g + heur[] más bajo.
        //   - Se "siembran" los nodos ORIGEN con su espera inicial de abordaje.
        //   - Al sacar un nodo se RELAJAN sus vecinos: si llegar por aquí (nd) es más
        //     barato que dist[v], se actualiza y se reencola. 'prev[]' recuerda de dónde
        //     vino cada nodo para reconstruir el camino al final.
        //   - Termina al sacar un nodo destino (esDest) → óptimo garantizado.
        // El costo de cada arista mezcla tiempo por distancia, transbordo y sesgos de
        // servicio (penalServicio/penalTramo) y respeta las estaciones cerradas.
        int fin = -1;
        for (boolean restringir : new boolean[]{true, false}) {
            for (int i = 0; i < n; i++) { dist[i] = Double.MAX_VALUE; prev[i] = -1; }
            PriorityQueue<double[]> pq = new PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
            for (int i = 0; i < n; i++) {
                Stop s = stopDe(rutas, node.get(i));
                // Espera inicial por abordar en origen: 0 para Metrobús, más para líneas de baja frecuencia.
                if (s.nn.equals(on) && okLineaPref(lineaO, s.linea, svcPref) && !nodoBloqueado(ctx, rutas, node.get(i))) {
                    // D+E, FASE 1 (confinada): no sembrar un abordaje que ya nazca fuera de la base preferida.
                    if (confinarBases != null && !confinarBases.isEmpty()
                            && !confinarBases.contains(baseLinea(s.linea))) continue;
                    // Ancla de origen (ver arriba, minDistOrigen): descarta los andenes duplicados que NO
                    // sean el más cercano al punto elegido en el desambiguador (tolerancia ANCLA_ORIGEN_M
                    // para agrupar patrones distintos del MISMO andén físico, no para confundir dos
                    // plataformas genuinamente separadas).
                    if (posOrigenRef != null
                            && Linea.distancia(s.pos, posOrigenRef) > minDistOrigen + ANCLA_ORIGEN_M) continue;
                    double e0 = esperaExtra(s.linea) + penalServicio(s.linea, svcPref);   // sesgo por servicio al abordar
                    // No sembrar el abordaje si esta línea (exprés/ramal de horario propio, o un patrón
                    // Metrobús que no cubre esta estación) ya habrá cerrado para cuando de verdad
                    // pasarías a tomarla (proyectado, no "ahora" a secas).
                    if (!lineaAbierta(ctx, s, proyectar(ahoraBase, e0))) continue;
                    dist[i] = e0; pq.add(new double[]{e0 + heur[i], i, e0});
                }
            }
            fin = -1;
            while (!pq.isEmpty()) {
                double[] top = pq.poll();
                int u = (int) top[1];
                if (top[2] > dist[u]) continue;   // top[2] = g con el que se encoló; obsoleto si dist[u] ya mejoró
                if (esDest[u]) { fin = u; break; }
                for (double[] ar : adj.get(u)) {
                    int v = (int) ar[0];
                    boolean transbordo = ar.length > 2 && ar[2] == 1;
                    // Estación cerrada: NO se puede transbordar ahí (ni de entrada ni de salida),
                    // pero SÍ se puede pasar de largo en un viaje (tipo 0).
                    if (transbordo && (nodoBloqueado(ctx, rutas, node.get(u))
                            || nodoBloqueado(ctx, rutas, node.get(v)))) continue;
                    // Correspondencia forzada a la misma estación (parada exprés) en la 1ª pasada.
                    if (transbordo && restringir
                            && !corrMismaEstacion(ctx, stopDe(rutas, node.get(u)), stopDe(rutas, node.get(v)))) continue;
                    // D+E, FASE 1 (confinada): un transbordo que llegue a una base fuera de confinarBases
                    // queda bloqueado; Exprés<->Ordinario de la MISMA base nunca se bloquea (comparten
                    // baseLinea), así que la preferencia de servicio sigue siendo suave, no una restricción.
                    // UNA SOLA UNIDAD POR SENTIDO (Mexibús troncal): no se combina ordinario con exprés
                    // (ni dos exprés distintos, p. ej. TR3↔TR4) de la misma línea para agilizar el viaje;
                    // si el servicio elegido no cubre el tramo, se hace completo en el otro.
                    if (transbordo && UNA_UNIDAD.get() && mismaTroncalOtraUnidad(node.get(u), node.get(v),
                            stopDe(rutas, node.get(u)).linea, stopDe(rutas, node.get(v)).linea)) continue;
                    if (transbordo && confinarBases != null && !confinarBases.isEmpty()
                            && !confinarBases.contains(baseLinea(stopDe(rutas, node.get(v)).linea))) continue;
                    double nd = dist[u] + ar[1];
                    // Al transbordar a una línea, sesga si su servicio no es el preferido (soft; fallback al otro).
                    if (transbordo) nd += penalServicio(stopDe(rutas, node.get(v)).linea, svcPref);
                    // Al VIAJAR un tramo, sesga por cada segmento en el servicio no preferido (proporcional,
                    // ver penalTramo): un tramo largo pesa más que uno corto, acumulativo por diseño.
                    else nd += penalTramo(stopDe(rutas, node.get(u)).linea, svcPref, ar[1]);
                    // Al TRANSBORDAR (abordar una línea distinta EN ESA ESTACIÓN), no permitirlo si para
                    // cuando de verdad llegarías ahí (nd proyectado) ya habrá cerrado su horario (exprés/
                    // ramal Mexibús, o un patrón Metrobús que no cubre esa estación): el A* cae al
                    // ordinario/otro patrón que siga abierto. Viajar (tipo 0) no se checa: ya ibas a
                    // bordo, esa unidad termina su corrida aunque el horario nominal ya pasara.
                    if (transbordo && !lineaAbierta(ctx, stopDe(rutas, node.get(v)), proyectar(ahoraBase, nd))) continue;
                    if (nd < dist[v]) { dist[v] = nd; prev[v] = u; pq.add(new double[]{nd + heur[v], v, nd}); }
                }
            }
            if (fin >= 0) break;
        }
        if (fin < 0) {
            // Endpoints válidos pero no hay camino con las condiciones reales: antes de rendirse con
            // el genérico SIN_RUTA, se diagnostica la causa REAL (horario vs. afectación vs. de verdad
            // sin conexión) -- deja su resultado en motivoFallo/lineaHorarioCerrado.
            diagnosticarFallo(ctx, rutas, node, rango, adj, esDest, heur, on, lineaO, svcPref, ahoraBase);
            return null;
        }

        List<Integer> camino = new ArrayList<>();
        for (int u = fin; u != -1; u = prev[u]) camino.add(u);
        java.util.Collections.reverse(camino);

        // 4. Tramos por ruta.
        List<Paso> pasos = new ArrayList<>();
        List<Instruccion> instrucciones = new ArrayList<>();
        List<LatLng> trazo = new ArrayList<>();
        List<Parada> secuencia = new ArrayList<>();
        int paradasTot = 0;

        // secuencia (deslizador): ⇄ cuando cambia de ruta
        for (int k = 0; k < camino.size(); k++) {
            Stop s = stopDe(rutas, node.get(camino.get(k)));
            boolean trans = false, cambioServicio = false;
            if (k > 0 && node.get(camino.get(k))[0] != node.get(camino.get(k - 1))[0]) {
                Stop sPrev = stopDe(rutas, node.get(camino.get(k - 1)));
                // Cambio de ordinario↔exprés de la MISMA línea (claveTerminal: 104↔124) NO es correspondencia.
                // OJO: claveTerminal NO une ramales (L1↔L1A sí son correspondencia real).
                trans = claveTerminal(s.linea) != claveTerminal(sPrev.linea);
                // Es justo el caso que acaba de descartarse arriba (misma claveTerminal, pero SÍ cambió
                // de línea real 104↔124): se marca aparte para mostrarlo/anunciarlo como cambio de
                // servicio sin tocar nada de lo que ya depende de 'trans' (ver Parada.cambioServicio).
                cambioServicio = !trans && s.linea != sPrev.linea;
            }
            // Indios Verdes: plataforma según SALIDA (asciendes/board) o LLEGADA (desciendes/alight),
            // que se decide por si la línea previa/siguiente en el camino es la misma o cambia.
            int prevLin = (k > 0) ? stopDe(rutas, node.get(camino.get(k - 1))).linea : -1;
            int nextLin = (k + 1 < camino.size()) ? stopDe(rutas, node.get(camino.get(k + 1))).linea : -1;
            // prevPos usa la posición YA RESUELTA (secuencia), no la cruda del catálogo: así, si el
            // nodo anterior es Indios Verdes de otra línea, plataformaIndiosVerdes() ve el andén REAL
            // (SALE/LLEGA) al que ya se ajustó, no el punto crudo sin dirección -- ver su uso abajo.
            LatLng prevPos = (k > 0) ? secuencia.get(secuencia.size() - 1).pos : null;
            LatLng nextPos = (k + 1 < camino.size()) ? stopDe(rutas, node.get(camino.get(k + 1))).pos : null;
            LatLng pos = plataformaIndiosVerdes(s.linea, s.nombre, s.pos, prevLin, nextLin, prevPos, nextPos);
            // Metrobús con un andén por sentido (L5 en Eduardo Molina, ver AndenesMb): el punto de la
            // estación es el techo del sentido de viaje, no el punto único del catálogo.
            if (AndenesMb.tiene(s.linea, s.nombre)) {
                LatLng d = (prevLin == s.linea) ? stopDe(rutas, node.get(camino.get(k - 1))).pos : null;
                LatLng h = (nextLin == s.linea) ? nextPos : null;
                pos = AndenesMb.anden(s.linea, s.nombre, s.pos, d, h);
            }
            int lado = ladoMxb(s.linea, s.pos, prevLin, nextLin, prevPos, nextPos);
            Route rk = rutas.get(node.get(camino.get(k))[0]);
            int duenaK = rk.mixta ? RutasMixtas.lineaDuena(rk.id) : 0;
            secuencia.add(new Parada(s.nombre, s.linea, s.color, trans, cambioServicio, pos, s.icono, lado,
                    duenaK != s.linea ? duenaK : 0));
        }

        int i = 0;
        while (i < camino.size()) {
            int ri = node.get(camino.get(i))[0];
            int j = i;
            while (j + 1 < camino.size() && node.get(camino.get(j + 1))[0] == ri) j++;
            Route r = rutas.get(ri);
            Stop a = stopDe(rutas, node.get(camino.get(i))), b = stopDe(rutas, node.get(camino.get(j)));
            int siA = node.get(camino.get(i))[1], siB = node.get(camino.get(j))[1];

            // Extremos del tramo ajustados a la plataforma de Indios Verdes: 'a' es donde ABORDAS (ascenso)
            // y 'b' donde DESCIENDES (llegada). Así el trazo entra/sale por el andén real (y el tramo de
            // transbordo queda como el "caminito" entre el andén de descenso y el de ascenso siguiente).
            int prevLinSeg = (i > 0) ? stopDe(rutas, node.get(camino.get(i - 1))).linea : -1;
            int nextLinSeg = (j + 1 < camino.size()) ? stopDe(rutas, node.get(camino.get(j + 1))).linea : -1;
            LatLng aPrev = (i > 0) ? stopDe(rutas, node.get(camino.get(i - 1))).pos : null;
            LatLng aNext = (i + 1 < camino.size()) ? stopDe(rutas, node.get(camino.get(i + 1))).pos : null;
            LatLng bPrev = (j > 0) ? stopDe(rutas, node.get(camino.get(j - 1))).pos : null;
            LatLng bNext = (j + 1 < camino.size()) ? stopDe(rutas, node.get(camino.get(j + 1))).pos : null;
            LatLng aPos = plataformaIndiosVerdes(a.linea, a.nombre, a.pos, prevLinSeg, a.linea, aPrev, aNext);
            LatLng bPos = plataformaIndiosVerdes(b.linea, b.nombre, b.pos, b.linea, nextLinSeg, bPrev, bNext);

            List<LatLng> pts;
            // Estaciones del tramo en orden de viaje (respaldo si no hay geometría). Se sigue el
            // camino REAL (node/camino de i a j), no un rango numérico siA..siB asumido monótono --
            // defecto real confirmado en L2A/L3A (CIRCUITO de una sola vía, ver dirRoute("L112o"/
            // "L113o") y el cierre last→first del grafo): cuando el camino real envuelve el circuito
            // (p. ej. sube en el índice 3, baja en el índice 0 dando toda la vuelta por 4,5,6,7,8,9),
            // siA(3) > siB(0) hacía iterar HACIA ATRÁS (3,2,1,0) -- un tramo que ni siquiera existe en
            // una vía de un solo sentido -- dejando el trazo incompleto/equivocado en el mapa.
            List<LatLng> paradasPos = new ArrayList<>();
            for (int m = i; m <= j; m++) {
                int si = node.get(camino.get(m))[1];
                paradasPos.add(m == i ? aPos : (m == j ? bPos : r.stops.get(si).pos));
            }
            boolean circuito = "L112o".equals(r.id) || "L113o".equals(r.id);   // L2A/L3A

            if (r.mixta) {
                // Recorrido mixto: geometría real de cada línea que atraviesa (L7/L4 por servicio).
                pts = trazoMixto(ctx, r, siA, siB);
            } else if (r.linea != null) {
                // Rebana el shape del SENTIDO (la sublínea del GTFS que de verdad se dibuja). La
                // cobertura se checa contra ESA geometría, NO la ruta base de lineas.json (que puede
                // estar desfasada: p. ej. L3 llega a Tenayuca solo en la sublínea, no en la ruta base,
                // y eso hacía caer TODO el tramo a líneas rectas). Si no cubre, va por las estaciones.
                List<LatLng> geo = geomSentido(ctx, r.linea.numero, aPos, bPos);
                pts = (geo != null && geo.size() >= 2 && cercaDeRuta(geo, aPos) && cercaDeRuta(geo, bPos))
                        ? subRuta(geo, aPos, bPos, circuito) : paradasPos;
            } else {
                pts = paradasPos;                            // sin geometría: por las estaciones
            }
            // Asegura que el trazo TOQUE el andén exacto de Indios Verdes en los extremos (el shape del
            // GTFS pasa a unos metros del andén; se añade el punto de plataforma para cerrar el caminito).
            if (!pts.isEmpty()) {
                if (!aPos.equals(a.pos) && !pts.get(0).equals(aPos)) pts.add(0, aPos);
                if (!bPos.equals(b.pos) && !pts.get(pts.size() - 1).equals(bPos)) pts.add(bPos);
            }
            trazo.addAll(pts);

            int paradas = Math.abs(siB - siA);
            paradasTot += paradas;
            Stop finStop = siB >= siA ? r.stops.get(r.stops.size() - 1) : r.stops.get(0);
            String terminal = finStop.nombre;
            String tc = terminalCanonico(r.id);   // L2/L6/L7: terminal real (p. ej. Tacubaya, no Parque Lira)
            // Metrobús (salvo L4 y mixtas): la terminal del SERVICIO que te lleva sin bajarte y termina más
            // cerca de tu destino (Horarios.terminalServicio), no el extremo de la línea. Si ninguno cubre el
            // tramo, sigue la lógica de siempre (terminal canónica / extremo de la línea).
            String tSvc = (a.linea == b.linea && !r.mixta)
                    ? Horarios.terminalServicio(ctx, a.linea, a.nombre, b.nombre, Calendar.getInstance()) : null;
            if (tSvc != null) {
                terminal = tSvc;
            } else if (tc != null) {
                terminal = tc;
            } else if (a.linea == b.linea && esLinealSinCouplet(a.linea)) {
                // Metrobús de troncal lineal SIN couplet (L1/L3/L5): la dirección es el extremo de la
                // LÍNEA en tu sentido, no la vuelta corta de horarios.json (pedido del usuario: "manda la
                // dirección de línea, no del recorrido"), igual que la voz (RecorridoService.direccionTerminal).
                // Se consulta por la LÍNEA FÍSICA REAL de la parada (a.linea/b.linea), NO por r.linea: las
                // rutas sintéticas de RutasMixtas (p. ej. L3-TB-ida/vuelta) no cargan un objeto Linea
                // propio, así que se quedaban con el final de TODA la ruta sintética ("Buenavista II").
                Linea lineaReal = GtfsRepository.porNumero(ctx, a.linea);
                if (lineaReal != null) {
                    int ia = Horarios.idxEnLinea(lineaReal, a.nombre);
                    int ib = Horarios.idxEnLinea(lineaReal, b.nombre);
                    if (ia >= 0 && ib >= 0 && ia != ib) {
                        // Momento en que de verdad abordarías este tramo (no "ahora" a secas): así, si ya es
                        // tarde y la vuelta corta cerró, esto cae en la ruta completa que siga circulando.
                        // Dirección = extremo de la LÍNEA en tu sentido (no la vuelta corta del horario),
                        // igual que la voz del recorrido (RecorridoService.direccionTerminal).
                        terminal = Horarios.nomNombre(lineaReal.estaciones.get(ib > ia ? lineaReal.ultimaReal() : 0).nombre);
                    }
                }
            }
            // Mexibús (ordinario/exprés): usa la terminal OFICIAL del sentido (p. ej. L4 sur = La Raza,
            // no "Indios Verdes" donde la exprés recorta su lista de paradas).
            if (r.linea != null && r.linea.numero >= 100) {
                String tm = terminalMexibus(ctx, r.linea.numero, finStop.pos);
                if (tm != null) terminal = tm;
            }
            // Circuitos L2A/L3A: dirección = estación de retorno (ida) o de salida (vuelta).
            if (r.linea != null) {
                String tCirc = terminalCircuito(ctx, r.linea.numero, a.nombre);
                if (tCirc != null) terminal = tCirc;
            }
            // La dirección nunca es la estación donde abordas (mismo resguardo que la voz del recorrido,
            // RecorridoService.direccionTerminal): en el circuito L2A, subiendo en Río de los Remedios
            // hacia Paseo Ventura, la terminal oficial más cercana era la propia Río de los Remedios.
            if (norm(sinMxb(Horarios.nomNombre(terminal))).equals(norm(sinMxb(Horarios.nomNombre(a.nombre))))
                    && !norm(sinMxb(finStop.nombre)).equals(norm(sinMxb(a.nombre))))
                terminal = finStop.nombre;
            // ¿Este tramo se abordó tras una "vuelta" pagada en una estación de 2 plataformas? (mismo
            // número de línea que el tramo anterior, en una estación de la lista DOS_PLATAFORMAS).
            boolean pasajeExtra = !pasos.isEmpty() && pasos.get(pasos.size() - 1).linea == a.linea
                    && dosPlataformas(a.linea, a.nn);
            // Recorrido MIXTO que de verdad cruza de línea (A31, C2, C3, C21, H72): el tramo lleva el color y
            // la etiqueta de la línea a la que PERTENECE (RutasMixtas.lineaDuena), no la de la estación donde
            // lo abordas (pedido del usuario: C3 saliendo de Colonia del Valle es de L2).
            int duena = (r.mixta && a.linea != b.linea) ? RutasMixtas.lineaDuena(r.id) : 0;
            int colorTramo = r.color;
            String rutaVisible = r.nombreVisible;
            if (duena > 0) {
                Linea ld = GtfsRepository.porNumero(ctx, duena);
                if (ld != null) colorTramo = ld.color;
                if (rutaVisible == null)
                    rutaVisible = ctx.getString(R.string.manifest_linea_fmt, etiquetaLineaCortaPub(duena));
            }
            pasos.add(new Paso(a.linea, colorTramo, a.nombre, b.nombre, paradas, pts, r.mixta, pasajeExtra, duena));
            instrucciones.add(new Instruccion(terminal, rutaVisible, a.linea, colorTramo, paradas, i > 0));
            i = j + 1;
        }

        // Tramo EXPRÉS que termina en un cambio de servicio de su MISMA línea (p. ej. Mexibús L2 Exprés
        // hasta Ecatepec, donde el plan pasa al ordinario): la unidad exprés no sigue a la terminal
        // oficial de la línea, así que su dirección es la estación donde termina (antes la pantalla decía
        // "dirección Las Américas" mientras la voz decía bien "Ecatepec"). Si el exprés termina en un
        // transbordo a OTRA línea (L4 Exprés en Indios Verdes) se conserva la terminal oficial (La Raza).
        for (int t = 0; t + 1 < instrucciones.size() && t + 1 < pasos.size(); t++) {
            Instruccion ins = instrucciones.get(t);
            int sig = instrucciones.get(t + 1).linea;
            boolean expres = ins.linea >= 121 && ins.linea <= 124;
            if (expres && sig != ins.linea && claveTerminal(sig) == claveTerminal(ins.linea)) {
                String finExpres = sinMxb(nombreCorto(pasos.get(t).destino));
                if (finExpres != null) instrucciones.set(t, new Instruccion(finExpres, ins.ruta, ins.linea, ins.color,
                        ins.paradas, ins.transbordoAntes));
            }
        }

        // Correspondencias reales: cambios de BASE de línea (ordinario↔exprés de la misma línea no cuenta).
        int transbordos = 0;
        for (int t = 1; t < instrucciones.size(); t++)
            if (claveTerminal(instrucciones.get(t).linea) != claveTerminal(instrucciones.get(t - 1).linea)) transbordos++;
        int minutos = (int) Math.round(dist[fin] / 60.0);
        motivoFallo = MOTIVO_OK; estacionCerrada = null; lineaHorarioCerrado = 0;

        return new Ruta(pasos, instrucciones, paradasTot, transbordos, minutos, trazo, secuencia);
    }

    /** Regla de una sola unidad por sentido: el planificador no combina dos unidades de la misma
     *  línea troncal de Mexibús (ordinario↔exprés, o dos variantes exprés). Se desactiva solo al
     *  recalcular por servicio equivocado: ahí la persona YA va a bordo de la otra unidad. */
    private static final ThreadLocal<Boolean> UNA_UNIDAD = ThreadLocal.withInitial(() -> Boolean.TRUE);

    static boolean mismaTroncalOtraUnidad(int[] nu, int[] nv, int lu, int lv) {
        if (!esTroncalMxb(lu) || !esTroncalMxb(lv)) return false;
        if (baseLinea(lu) != baseLinea(lv)) return false;
        return lu != lv || nu[0] != nv[0];
    }

    private static boolean esTroncalMxb(int l) {
        return (l >= 101 && l <= 104) || (l >= 121 && l <= 124);
    }

    /** Como calcular(...) con preferencia de servicio, pero permitiendo cambiar de unidad dentro de la
     *  misma línea (para el recálculo cuando ya vas a bordo del otro servicio). */
    public static Ruta calcularPermitiendoCambioServicio(Context ctx, String origen, String destino, int lineaO,
                                                         int lineaD, java.util.Map<Integer, Boolean> pref) {
        UNA_UNIDAD.set(Boolean.FALSE);
        try { return calcular(ctx, origen, destino, lineaO, lineaD, pref); }
        finally { UNA_UNIDAD.set(Boolean.TRUE); }
    }

    private static Stop stopDe(List<Route> rutas, int[] nd) {
        return rutas.get(nd[0]).stops.get(nd[1]);
    }

    /**
     * Cuando calcular() no halla camino con extremos válidos, determina la causa REAL probando, por
     * descarte, si ignorar ÚNICAMENTE el horario (MOTIVO_HORARIO) o ÚNICAMENTE los cortes/afectaciones
     * activos (MOTIVO_AFECTACION) destraba un camino -- solo se atribuye esa causa si de verdad hace
     * la diferencia para ESTA ruta. Que exista una afectación en cualquier otra parte de la red
     * (Manifestaciones.hay()) NUNCA basta por sí sola -- eso es justo lo que esto evita. Si ninguna de
     * las dos explica el fallo, se deja MOTIVO_SIN_RUTA (de verdad no hay conexión). Dos re-búsquedas
     * de A* (una sola pasada cada una, sin restringir correspondencias exprés -- el mismo criterio que
     * ya usó la 2ª pasada real que acaba de fallar) sobre el MISMO grafo/caché real: nunca modifican
     * ni invalidan grafoCache, nunca se usan para el resultado real, solo dejan su conclusión en
     * motivoFallo/lineaHorarioCerrado.
     */
    private static void diagnosticarFallo(Context ctx, List<Route> rutas, List<int[]> node, int[][] rango,
            List<List<double[]>> adj, boolean[] esDest, double[] heur, String on, int lineaO,
            java.util.Map<Integer, Boolean> svcPref, Calendar ahoraBase) {
        int n = node.size();
        int[] prevHorario = new int[n];
        java.util.Arrays.fill(prevHorario, -1);
        int finSinHorario = diagnosticoCamino(ctx, rutas, node, adj, esDest, heur, on, lineaO,
                svcPref, ahoraBase, true, prevHorario);
        if (finSinHorario >= 0) {
            motivoFallo = MOTIVO_HORARIO;
            estacionCerrada = null;
            lineaHorarioCerrado = identificarLineaCerrada(ctx, rutas, node, prevHorario, finSinHorario, ahoraBase);
            return;
        }
        List<List<double[]>> adjSin = adjSinCortes(rutas, node, rango, adj);
        int[] prevAfect = new int[n];
        java.util.Arrays.fill(prevAfect, -1);
        int finSinCortes = diagnosticoCamino(ctx, rutas, node, adjSin, esDest, heur, on, lineaO,
                svcPref, ahoraBase, false, prevAfect);
        if (finSinCortes >= 0) {
            motivoFallo = MOTIVO_AFECTACION;
            estacionCerrada = null;
            lineaHorarioCerrado = 0;
            return;
        }
        motivoFallo = MOTIVO_SIN_RUTA;
        estacionCerrada = null;
        lineaHorarioCerrado = 0;
    }

    /**
     * Una sola pasada de A* (sin restringir correspondencias exprés a la misma estación -- el mismo
     * criterio de la 2ª pasada real) para saber si existe AL MENOS un camino bajo las condiciones
     * dadas. Usada SOLO para diagnosticar la causa de un fallo (ver diagnosticarFallo()), nunca para
     * el resultado real que se le entrega al usuario. Si {@code ignorarHorario} es true, no aplica
     * lineaAbierta() en ningún punto (prueba "¿habría ruta si el horario no fuera el problema?").
     * Llena {@code prev} (debe venir del tamaño de node, inicializado en -1) para poder reconstruir el
     * camino encontrado. Devuelve el nodo destino alcanzado, o -1 si ningún camino existe ni así.
     */
    private static int diagnosticoCamino(Context ctx, List<Route> rutas, List<int[]> node,
            List<List<double[]>> adj, boolean[] esDest, double[] heur, String on, int lineaO,
            java.util.Map<Integer, Boolean> svcPref, Calendar ahoraBase, boolean ignorarHorario, int[] prev) {
        int n = node.size();
        double[] dist = new double[n];
        for (int i = 0; i < n; i++) dist[i] = Double.MAX_VALUE;
        PriorityQueue<double[]> pq = new PriorityQueue<>((p, q) -> Double.compare(p[0], q[0]));
        for (int i = 0; i < n; i++) {
            Stop s = stopDe(rutas, node.get(i));
            if (s.nn.equals(on) && okLineaPref(lineaO, s.linea, svcPref) && !nodoBloqueado(ctx, rutas, node.get(i))) {
                double e0 = esperaExtra(s.linea) + penalServicio(s.linea, svcPref);
                if (!ignorarHorario && !lineaAbierta(ctx, s, proyectar(ahoraBase, e0))) continue;
                dist[i] = e0; pq.add(new double[]{e0 + heur[i], i, e0});
            }
        }
        while (!pq.isEmpty()) {
            double[] top = pq.poll();
            int u = (int) top[1];
            if (top[2] > dist[u]) continue;
            if (esDest[u]) return u;
            for (double[] ar : adj.get(u)) {
                int v = (int) ar[0];
                boolean transbordo = ar.length > 2 && ar[2] == 1;
                if (transbordo && (nodoBloqueado(ctx, rutas, node.get(u)) || nodoBloqueado(ctx, rutas, node.get(v)))) continue;
                double nd = dist[u] + ar[1];
                if (transbordo) nd += penalServicio(stopDe(rutas, node.get(v)).linea, svcPref);
                else nd += penalTramo(stopDe(rutas, node.get(u)).linea, svcPref, ar[1]);
                if (transbordo && !ignorarHorario && !lineaAbierta(ctx, stopDe(rutas, node.get(v)), proyectar(ahoraBase, nd))) continue;
                if (nd < dist[v]) { dist[v] = nd; prev[v] = u; pq.add(new double[]{nd + heur[v], v, nd}); }
            }
        }
        return -1;
    }

    /**
     * Copia de {@code adj} con los tramos actualmente cortados (Manifestaciones.corte) restaurados,
     * para diagnosticar si un corte/afectación es la causa REAL de un fallo. Reutiliza la MISMA
     * topología (rutas/node/rango) ya calculada -- los cortes nunca cambian qué rutas/nodos existen,
     * solo qué aristas de viaje DENTRO de una ruta se omiten (ver la construcción del grafo real) --
     * así que basta con volver a agregar esas aristas concretas, con la MISMA fórmula de costo, sin
     * reconstruir nada más. Nunca se usa para el resultado real ni se cachea.
     */
    private static List<List<double[]>> adjSinCortes(List<Route> rutas, List<int[]> node, int[][] rango,
            List<List<double[]>> adjOriginal) {
        List<List<double[]>> adj = new ArrayList<>();
        for (List<double[]> l : adjOriginal) adj.add(new ArrayList<>(l));
        for (int ri = 0; ri < rutas.size(); ri++) {
            boolean uni = rutas.get(ri).unaVia;
            for (int i = rango[ri][0]; i + 1 < rango[ri][1]; i++) {
                Stop sa = stopDe(rutas, node.get(i)), sb = stopDe(rutas, node.get(i + 1));
                if (sa.linea != sb.linea || !Manifestaciones.corte(sa.linea, sa.nn, sb.nn)) continue;
                double costo = costoTramo(sa.pos, sb.pos);
                adj.get(i).add(new double[]{i + 1, costo, 0});
                if (!uni) adj.get(i + 1).add(new double[]{i, costo, 0});
            }
            String rid = rutas.get(ri).id;
            if (rid != null && (rid.equals("L112o") || rid.equals("L113o"))) {
                int first = rango[ri][0], last = rango[ri][1] - 1;
                if (last > first) {
                    Stop sl = stopDe(rutas, node.get(last)), sf = stopDe(rutas, node.get(first));
                    if (Manifestaciones.corte(sl.linea, sl.nn, sf.nn))
                        adj.get(last).add(new double[]{first, costoTramo(sl.pos, sf.pos), 0});
                }
            }
        }
        return adj;
    }

    /** Recorre el camino de diagnóstico (horario ignorado) y devuelve la línea de la PRIMERA estación
     *  en ese camino cuyo horario REAL (sin ignorar, "ahora") ya está cerrado -- la que de verdad
     *  explica el fallo. 0 si no se puede identificar una línea específica (mensaje genérico). */
    private static int identificarLineaCerrada(Context ctx, List<Route> rutas, List<int[]> node,
            int[] prev, int fin, Calendar ahoraBase) {
        for (int u = fin; u != -1; u = prev[u]) {
            Stop s = stopDe(rutas, node.get(u));
            if (!lineaAbierta(ctx, s, ahoraBase)) return s.linea;
        }
        return 0;
    }

    /**
     * ¿El nodo está bloqueado para subir/bajar/transbordar EN SU SENTIDO de viaje? El sentido se
     * decide por GEOMETRÍA (hacia qué terminal avanza este nodo, mirando su parada siguiente), NO
     * por la terminal final de la ruta. Así el bloqueo también atrapa a los recorridos mixtos
     * (C2/C3/C21, L7…) que pasan por la estación aunque su terminal sea otra.
     */
    private static boolean nodoBloqueado(Context ctx, List<Route> rutas, int[] nd) {
        Route r = rutas.get(nd[0]);
        int idx = nd[1];
        Stop s = r.stops.get(idx);
        Set<String> sentidos = Manifestaciones.sentidosBloqueados(s.linea, s.nn, Perfil.movilidadReducida(ctx));
        if (sentidos.isEmpty()) return false;
        if (sentidos.contains(Manifestaciones.AMBOS)) return true;
        // Referencia de dirección: la parada SIGUIENTE (o la anterior si es fin de ruta).
        boolean haciaAdelante = idx + 1 < r.stops.size();
        LatLng ref = haciaAdelante ? r.stops.get(idx + 1).pos
                : (idx > 0 ? r.stops.get(idx - 1).pos : null);
        if (ref == null) return true;                 // ruta de una sola parada: conservador
        for (String term : sentidos) {
            LatLng tp = posEstacion(ctx, term);
            if (tp == null) return true;              // no ubico la terminal: conservador
            double dS = Linea.distancia(s.pos, tp), dRef = Linea.distancia(ref, tp);
            boolean haciaT = haciaAdelante ? (dRef < dS) : (dS < dRef);
            if (haciaT) return true;                  // este nodo avanza hacia la terminal bloqueada
        }
        return false;
    }

    // Plataformas de Indios Verdes por línea y ROL: LLEGADA = andén de descenso (alight); SALIDA = andén
    // de ascenso (board). El andén de llegada y el de salida son distintos (es terminal de ambas líneas).
    static final LatLng IV_L1_LLEGA = new LatLng(19.494040000000000, -99.119630000000000); // L1 sur, descenso
    static final LatLng IV_L1_SALE  = new LatLng(19.496963, -99.119262); // L1 norte, ascenso (coordenada corregida)
    static final LatLng IV_L4_LLEGA = new LatLng(19.493988000000000, -99.120012000000000); // L4 sur (dir La Raza)
    static final LatLng IV_L4_SALE  = new LatLng(19.496370747877478, -99.119083404304850); // L4 norte (dir UMB)

    // Zonas de COBERTURA (corredor A→B) de cada andén de Indios Verdes: el aviso de llegada/cambio se mide
    // como distancia al SEGMENTO (no al punto), para cubrir toda la longitud del andén (radio ~2 m de ancho).
    static final LatLng[] Z_IV_L1_SALE  = {new LatLng(19.496947292303584, -99.119243569356030), new LatLng(19.495489581666096, -99.119647241356560)};
    static final LatLng[] Z_IV_L1_LLEGA = {new LatLng(19.493379070441666, -99.119904759918270), new LatLng(19.494207749627176, -99.119649928529500)};
    static final LatLng[] Z_IV_L4_LLEGA = {new LatLng(19.494419028286020, -99.119889171399010), new LatLng(19.493412590131070, -99.120054893133240)};
    static final LatLng[] Z_IV_L4_SALE  = {new LatLng(19.495363749243566, -99.119336074990000), new LatLng(19.496896376678077, -99.118979084763800)};

    // Correspondencias Metrobús↔Mexibús con la misma lógica de Indios Verdes (aviso de llegada angosto
    // sobre el andén real; la correspondencia se anuncia ya caminando al otro sistema). Andenes de
    // Metrobús tomados del GTFS estático de Metrobús (dic-2026):
    //  - La Raza L1: una sola parada, el techo largo al norte (~70 m, medido sobre satélite).
    //  - Pantitlán L4 (cama baja): "Pantitlán." para el sentido al poniente (sale hacia Archivo General de
    //    la Nación) y "Pantitlán" para el sentido al oriente (llega desde AGN, sigue a Calle 6).
    //  - Calle 6 L4 (cama baja): "Calle 6" al poniente (hacia Pantitlán) y "Calle 6 (ret)" al oriente.
    static final LatLng RAZA_L1 = new LatLng(19.46893, -99.13874);
    static final LatLng[] Z_RAZA_L1 = {new LatLng(19.468558, -99.139141), new LatLng(19.469018, -99.138683)};
    static final LatLng PANT_L4_PONIENTE = new LatLng(19.417116657, -99.074167898);
    static final LatLng PANT_L4_ORIENTE  = new LatLng(19.416970917, -99.073421038);
    static final LatLng C6_L4_PONIENTE   = new LatLng(19.421114605, -99.058232439);
    static final LatLng C6_L4_ORIENTE    = new LatLng(19.420710253, -99.058338467);

    /** Andén de Metrobús L4 en Pantitlán / Calle 6 según el sentido (vecina de la misma línea): al
     *  poniente o al oriente. Si no es una de esas estaciones o no se sabe el sentido, devuelve 'pos'. */
    static LatLng plataformaL4Oriente(int linea, String nombre, LatLng pos, int prevLin, int nextLin,
                                      LatLng prevPos, LatLng nextPos) {
        if (pos == null || linea < 1 || linea >= 100 || baseLinea(linea) != 4) return pos;
        String n = norm(sinMxb(nombre));
        boolean pant = n.equals(norm("Pantitlán")), c6 = n.equals(norm("Calle 6"));
        if (!pant && !c6) return pos;
        Boolean poniente = null;
        if (nextPos != null && nextLin >= 1 && nextLin < 100 && baseLinea(nextLin) == 4) poniente = nextPos.longitude < pos.longitude;
        else if (prevPos != null && prevLin >= 1 && prevLin < 100 && baseLinea(prevLin) == 4) poniente = pos.longitude < prevPos.longitude;
        if (poniente == null) return pos;
        if (pant) return poniente ? PANT_L4_PONIENTE : PANT_L4_ORIENTE;
        return poniente ? C6_L4_PONIENTE : C6_L4_ORIENTE;
    }

    /** Corredor (segmento) del andén al que pertenece la parada, o null si no tiene zona de cobertura. */
    private static LatLng[] corredorZona(Parada p) {
        if (p == null || p.pos == null) return null;
        if (p.linea == 1 && Linea.distancia(p.pos, RAZA_L1) <= 5.0) return Z_RAZA_L1;
        if (p.pos.equals(PANT_L4_PONIENTE)) return new LatLng[]{PANT_L4_PONIENTE, PANT_L4_PONIENTE};
        if (p.pos.equals(PANT_L4_ORIENTE))  return new LatLng[]{PANT_L4_ORIENTE, PANT_L4_ORIENTE};
        if (p.pos.equals(C6_L4_PONIENTE))   return new LatLng[]{C6_L4_PONIENTE, C6_L4_PONIENTE};
        if (p.pos.equals(C6_L4_ORIENTE))    return new LatLng[]{C6_L4_ORIENTE, C6_L4_ORIENTE};
        if (p.pos.equals(IV_L1_SALE))  return Z_IV_L1_SALE;
        if (p.pos.equals(IV_L1_LLEGA)) return Z_IV_L1_LLEGA;
        if (p.pos.equals(IV_L4_LLEGA)) return Z_IV_L4_LLEGA;
        if (p.pos.equals(IV_L4_SALE))  return Z_IV_L4_SALE;
        return null;
    }

    /** ¿La parada tiene una ZONA de cobertura (corredor de andén, p. ej. Indios Verdes)? */
    public static boolean tieneZona(Parada p) { return corredorZona(p) != null; }

    // Zona CENTRAL de Indios Verdes (eliminada, reporte real del usuario): exigir haber pasado por
    // el centroide de las 4 plataformas antes de aceptar la correspondencia corta Mexibús→Metrobús
    // retrasaba tanto el cruce que, para cuando por fin se detectaba, el usuario ya estaba junto al
    // andén NUEVO -- el aviso de "próxima" (Metrobús) y el de "llegando" (Mexibús, cierre del lado
    // viejo) terminaban disparando los dos en el mismo ciclo, en vez de espaciados mientras caminaba
    // el cruce. Ver el commit que la quitó para el defecto original que esta zona intentaba resolver
    // (disparo prematuro desde cerca del andén de Mexibús) -- si reaparece, considerar un umbral más
    // angosto en vez de este gate de todo o nada.

    // Estaciones de Mexibús con andén largo (~100-135 m; mayoría L4, una de L1/L1 Exprés -- ver su fila
    // abajo). Solo se tiene el punto CENTRAL, así que su zona de cobertura es CIRCULAR (radio mayor) en
    // vez de corredor. La coincidencia es por cercanía al centro. Son plataformas genuinamente largas:
    // el radio amplio aplica SIEMPRE (tanto para el aviso normal de "llegando" viajando dentro de su
    // línea como para cualquier cruce de línea ahí) -- ver andenLargo().
    private static final LatLng[] ANDENES_LARGOS = {
            new LatLng(19.603558838994957, -99.033337377486620),  // Puente de Fierro L4
            new LatLng(19.591949711573108, -99.039179995606560),  // La Viga
            new LatLng(19.582648985866513, -99.041683421323100),  // Laureles
            new LatLng(19.576648789409800, -99.042500566278850),  // Nuevo Laredo
            new LatLng(19.567934453237186, -99.044314244072450),  // Tulpetlac
            new LatLng(19.562224709826860, -99.046812245993980),  // 5ta Aparición
            new LatLng(19.557130059809854, -99.049387308172480),  // Industrial
            // Clínica 93 NO está aquí -- su acceso real llega hasta ~108 m del centro registrado
            // (19.550236,-99.052184), más lejos que el radio compartido de esta lista (90 m). Vive
            // aparte con su propio radio ampliado (ver CLINICA_93/esClinica93() más abajo y
            // RecorridoService.RADIO_CLINICA_93_M = 115 m), en vez de subir el radio compartido de las
            // 16 estaciones de esta lista -- innecesario: la separación real entre estaciones vecinas
            // (≥457 m aquí) deja margen de sobra para un radio mayor solo en esta.
            new LatLng(19.546968629067063, -99.052960641578550),  // Servicios Administrativos
            new LatLng(19.543509234315128, -99.055319506424750),  // Cerro Gordo
            new LatLng(19.539169184410916, -99.058963243584430),  // Santa Clara L4
            new LatLng(19.534895773843190, -99.065043423050550),  // 5 de Febrero
            new LatLng(19.532745963096280, -99.071251378907790),  // Monumento a Morelos
            new LatLng(19.530792149456463, -99.075455040827200),  // Vía Morelos
            // Clínica 76 NO está aquí -- su acceso real llega hasta ~93 m del centro registrado
            // (19.527470,-99.081484), más que el radio compartido de esta lista (90 m). Vive aparte
            // con su propio radio ampliado (ver CLINICA_76/esClinica76() más abajo y
            // RecorridoService.RADIO_CLINICA_76_M = 100 m) -- sus vecinas (Vía Morelos, Martín Carrera)
            // quedan a ≥825 m, sin riesgo de solape.
            new LatLng(19.520976690807990, -99.092839154629400),  // Martín Carrera L4 / El Vigilante
            // 1ro de Mayo (Mexibús L1/L1 Exprés, 101/121 -- misma coordenada para ambos): acceso real
            // mide ~135 m de punta a punta (19.587210,-99.024986 a 19.588244,-99.024314), con el centro
            // registrado a ~79 m del extremo lejano -- más que el radio normal de Mexibús (50 m), pero
            // cubierto por el radio compartido de esta lista (90 m). Vecinas en L1 (Las Américas a
            // 790 m, Hospital a 928 m) sin riesgo de solape.
            new LatLng(19.587645, -99.024727),  // 1ro de Mayo L1/L1 Exprés
            // Resto de los andenes largos de Mexibús L1/L1 Exprés (101/121, misma coordenada para
            // ambos; estaciones con carril de rebase del Exprés, por eso el andén es más largo que el
            // resto de L1): separación real a sus vecinas en L1 confirmada ≥314 m en todos los casos,
            // sin riesgo de solape con el radio compartido (90 m).
            new LatLng(19.554361, -99.01925),    // UNITEC
            new LatLng(19.570011, -99.017984),   // Vocacional 3
            new LatLng(19.594708, -99.020001),   // Hospital
            new LatLng(19.600724, -99.016138),   // Jardines de Morelos
            new LatLng(19.646458, -99.005058),   // Cuahutémoc Norte
            new LatLng(19.625682, -99.003135),   // Insurgentes (solo L1 ordinario, no en el Exprés)
            new LatLng(19.633488, -99.002121),   // Hidalgo (solo L1 ordinario, no en el Exprés)
    };

    // Puente de Fierro L2 -- NO es el mismo punto que su copia L4 (ANDENES_LARGOS): quedan a 284 m
    // reales uno del otro. Su propio andén NO es largo (es una parada L2 normal, ~50 m); el bug real
    // CONFIRMADO en este punto era del lado L4 (su plataforma sí es larga, ~100 m, y el aviso de
    // "llegando" ahí no sonaba por falta de cobertura -- ya resuelto, ver ANDENES_LARGOS/andenLargo()
    // más arriba). Del lado L2 nunca se confirmó una falla real de cobertura.
    //
    // El radio ampliado de ESTE punto (ver esCruceL2PuenteDeFierro()/RecorridoService.CRUCE_PF_L2_M)
    // es PREVENTIVO, no la corrección de un defecto confirmado ahí: un margen de seguridad para el
    // cruce de línea L4→L2, dado que ambos puntos quedan a solo 284 m reales y el tramo recto de L4
    // (San Cristóbal -> Puente de Fierro L4) pasa a ~82 m de este punto. Por eso vive APARTE de
    // ANDENES_LARGOS (andenLargo(), usada por el aviso normal de "llegando", NO lo incluye -- un radio
    // amplio ahí SÍ causó un defecto real confirmado: con 90 m, el aviso de "llegando" sonaba mucho
    // antes de tiempo en el tramo corto Casa de Morelos -> Puente de Fierro L2, ~247 m real) y usa un
    // radio propio más angosto que ANDEN_LARGO_M, por debajo de esos ~82 m del tramo L4.
    private static final LatLng PUENTE_FIERRO_L2 = new LatLng(19.601038, -99.033787);

    /** ¿La parada es una estación de andén largo (~100 m, zona circular)? Coincide por cercanía al centro.
     *  NO incluye Puente de Fierro L2 (ver {@link #PUENTE_FIERRO_L2}) -- su propio andén es normal; usar
     *  {@link #esCruceL2PuenteDeFierro} donde además se quiera un margen preventivo para el cruce L4↔L2
     *  ahí (con SU PROPIO radio, más angosto que el de andén largo -- ver el comentario de
     *  {@link #PUENTE_FIERRO_L2}). */
    public static boolean andenLargo(Parada p) {
        if (p == null || p.pos == null) return false;
        for (LatLng c : ANDENES_LARGOS) if (Linea.distancia(p.pos, c) <= 30.0) return true;
        return false;
    }

    /** ¿Es el punto de Puente de Fierro L2 (el andén REAL de esa línea, no el de L4)? Para usar SOLO al
     *  evaluar un cruce de línea ahí (L4→L2), con el radio propio de ese cruce (nunca ANDEN_LARGO_M, y
     *  nunca para el aviso normal de "llegando" viajando dentro de L2). */
    public static boolean esCruceL2PuenteDeFierro(Parada p) {
        if (p == null || p.pos == null) return false;
        return Linea.distancia(p.pos, PUENTE_FIERRO_L2) <= 30.0;
    }

    // Clínica 93 (L4) -- ver el comentario donde se saca de ANDENES_LARGOS, arriba: su acceso real
    // llega hasta ~108 m del centro registrado, más que el radio compartido de esa lista (90 m).
    private static final LatLng CLINICA_93 = new LatLng(19.551183746934417, -99.051961377306110);

    /** ¿Es el punto de Clínica 93? Para darle su propio radio ampliado (ver {@link #CLINICA_93} y
     *  {@code RecorridoService.RADIO_CLINICA_93_M}), más grande que {@code ANDEN_LARGO_M} pero sin
     *  subir el radio compartido de las otras 15 estaciones de {@link #ANDENES_LARGOS}. */
    public static boolean esClinica93(Parada p) {
        if (p == null || p.pos == null) return false;
        return Linea.distancia(p.pos, CLINICA_93) <= 30.0;
    }

    // Clínica 76 (L4) -- ver el comentario donde se saca de ANDENES_LARGOS, arriba: su acceso real
    // llega hasta ~93 m del centro registrado, más que el radio compartido de esa lista (90 m).
    private static final LatLng CLINICA_76 = new LatLng(19.527056332415310, -99.082258897174240);

    /** ¿Es el punto de Clínica 76? Para darle su propio radio ampliado (ver {@link #CLINICA_76} y
     *  {@code RecorridoService.RADIO_CLINICA_76_M}), más grande que {@code ANDEN_LARGO_M} pero sin
     *  subir el radio compartido de las otras 14 estaciones de {@link #ANDENES_LARGOS}. */
    public static boolean esClinica76(Parada p) {
        if (p == null || p.pos == null) return false;
        return Linea.distancia(p.pos, CLINICA_76) <= 30.0;
    }

    /** Distancia (m) del usuario a la ZONA de cobertura (corredor) de la parada; -1 si no tiene zona
     *  (entonces se mide contra el punto). Cubre toda la longitud del andén de Indios Verdes. */
    public static double distanciaZona(Parada p, double lat, double lon) {
        LatLng[] seg = corredorZona(p);
        if (seg == null) return -1;
        LatLng u = new LatLng(lat, lon);
        return Linea.distancia(proyecta(seg[0], seg[1], u), u);
    }

    // CEDA Ecatepec (Central de Abastos): plataforma CUÁDRUPLE pero unida en un solo andén largo, tanto
    // en Mexibús L4/L4 Exprés (104/124) como en L1/L1 Exprés (101/121) -- 2 estaciones físicas distintas
    // (sus centros registrados quedan a ~37 m uno del otro, cada una con su propio corredor). Corredor
    // propio (no comparte mecanismo con las zonas de Indios Verdes, que usan un radio ancho de 70 m para
    // distinguir andenes AMBIGUOS y co-ubicados -- aquí no hay ambigüedad, cada plataforma es una sola,
    // así que el radio es angosto: 7 m, solo el margen de imprecisión del GPS a través del corredor).
    private static final LatLng CEDA_ECATEPEC_L4 = new LatLng(19.616013, -99.007485);  // coordenada corregida (catálogo real)
    private static final LatLng[] Z_CEDA_ECATEPEC_L4 = {
            new LatLng(19.615841666666668, -99.00731388888889),   // 19°36'57.03"N 99°00'26.33"W
            new LatLng(19.616183333333336, -99.00761666666666),   // 19°36'58.26"N 99°00'27.42"W
    };
    private static final LatLng CEDA_ECATEPEC_L1 = new LatLng(19.616632, -99.007987);
    // Polilínea de 3 puntos (2 tramos): el andén de L1 no es recto como el de L4.
    private static final LatLng[] Z_CEDA_ECATEPEC_L1 = {
            new LatLng(19.616233333333334, -99.00764166666667),   // 19°36'58.44"N 99°00'27.51"W
            new LatLng(19.616758333333333, -99.00809444444444),   // 19°37'00.33"N 99°00'29.14"W
            new LatLng(19.616900000000000, -99.00846666666666),   // 19°37'00.84"N 99°00'30.48"W
    };

    // Andenes POR SENTIDO de CEDA Ecatepec (confirmados por el usuario sobre la foto satelital, dic-2026):
    // cada plataforma tiene un andén por lado y cada lado es de un sentido. A/B = L1 (lado noreste hacia
    // Ojo de Agua / lado suroeste hacia Ciudad Azteca), C/D = L4 (noreste hacia UMB Tecámac / suroeste
    // hacia La Raza). Son el corredor central desplazado ~6 m (L1) / ~5 m (L4) hacia cada lado. Como en
    // Indios Verdes, la parada de la ruta se mueve al punto del andén que le toca según el sentido
    // (plataformaCedaEcatepec) y su distancia se mide contra el corredor de ESE andén.
    static final LatLng CEDA_L1_A = new LatLng(19.616799242, -99.008057188);   // hacia Ojo de Agua
    static final LatLng CEDA_L1_B = new LatLng(19.616717425, -99.008131701);   // hacia Ciudad Azteca
    static final LatLng CEDA_L4_C = new LatLng(19.616041283, -99.007428672);   // hacia UMB Tecámac
    static final LatLng CEDA_L4_D = new LatLng(19.615983717, -99.007501883);   // hacia La Raza
    private static final LatLng[] Z_CEDA_L1_A = {new LatLng(19.616267318, -99.007597255),
            new LatLng(19.616799242, -99.008057188), new LatLng(19.616949974, -99.008445231)};
    private static final LatLng[] Z_CEDA_L1_B = {new LatLng(19.616199348, -99.007686078),
            new LatLng(19.616717425, -99.008131701), new LatLng(19.616850026, -99.008488103)};
    private static final LatLng[] Z_CEDA_L4_C = {new LatLng(19.615870450, -99.007277283),
            new LatLng(19.616212116, -99.007580061)};
    private static final LatLng[] Z_CEDA_L4_D = {new LatLng(19.615812884, -99.007350494),
            new LatLng(19.616154550, -99.007653272)};

    /** Andén de CEDA Ecatepec que corresponde según el SENTIDO de viaje en la misma línea (hacia el norte
     *  = Ojo de Agua / UMB; hacia el sur = Ciudad Azteca / La Raza). Si 'pos' no es CEDA Ecatepec (o no se
     *  puede saber el sentido) devuelve 'pos' sin tocar. */
    static LatLng plataformaCedaEcatepec(int linea, LatLng pos, int prevLin, int nextLin,
                                         LatLng prevPos, LatLng nextPos) {
        if (pos == null) return pos;
        int b = baseLinea(linea);
        boolean l1 = b == 101 || linea == 101 || linea == 121, l4 = b == 104 || linea == 104 || linea == 124;
        if (!l1 && !l4) return pos;
        if (pos.equals(CEDA_L1_A) || pos.equals(CEDA_L1_B) || pos.equals(CEDA_L4_C) || pos.equals(CEDA_L4_D)) return pos;
        LatLng centro = l1 ? CEDA_ECATEPEC_L1 : CEDA_ECATEPEC_L4;
        if (Linea.distancia(pos, centro) > 30.0) return pos;
        boolean prevMisma = prevPos != null && prevLin >= 0 && baseLinea(prevLin) == b;
        boolean nextMisma = nextPos != null && nextLin >= 0 && baseLinea(nextLin) == b;
        boolean norte;
        if (nextMisma)      norte = nextPos.latitude > pos.latitude;
        else if (prevMisma) norte = pos.latitude > prevPos.latitude;
        else return pos;    // sin vecino de la misma línea: se queda el corredor central (ambos lados)
        if (l1) return norte ? CEDA_L1_A : CEDA_L1_B;
        return norte ? CEDA_L4_C : CEDA_L4_D;
    }

    /** ¿Es el punto de CEDA Ecatepec (Central de Abastos, cualquiera de sus 2 estaciones: L4/L4 Exprés o
     *  L1/L1 Exprés)? Para usar su propio corredor y radio angosto, separados del mecanismo de zonas de
     *  Indios Verdes. */
    // Andenes de Mexibús por SENTIDO y SERVICIO (AndenesMxb, medidos sobre la foto satelital, dic-2026).
    // La distancia de "llegando" se mide contra el corredor del andén que le toca a tu sentido de viaje
    // (Parada.ladoMxb) y a tu servicio (ordinario/exprés), con el radio RecorridoService.RADIO_ANDEN_MXB_M.
    // Indios Verdes y CEDA Ecatepec tienen su propio mecanismo y no están en AndenesMxb.

    /** Estación de AndenesMxb que corresponde a la línea y punto dados; null si no hay. */
    private static double[][] estacionMxb(int linea, LatLng pos) {
        if (pos == null) return null;
        if (linea >= 1 && linea < 100) return estacionMetrobus(linea, pos);
        if (linea < 100 || linea >= 200) return null;
        int ord = linea >= 120 ? linea - 20 : linea;     // el exprés comparte estación con su ordinario
        double[][] mejor = null; double dMin = 25.0;
        for (double[][] e : AndenesMxb.DATOS) {
            if ((int) e[0][0] != ord) continue;
            double d = Linea.distancia(pos, new LatLng(e[0][1], e[0][2]));
            if (d <= dMin) { dMin = d; mejor = e; }
        }
        return mejor;
    }

    /** Distancia máxima (m) del punto de la parada a algún techo de AndenesMetrobus para tomarla como esa
     *  estación. El punto de la estación (estaciones.json, o el andén de AndenesMb/Indios Verdes) suele caer
     *  sobre el techo o entre los dos techos; más lejos se deja el radio de siempre (San Lázaro L5). */
    static final double MAX_PUNTO_A_TECHO_MB_M = 35.0;

    /** Techos de Metrobús (AndenesMetrobus) de la estación de esa línea más cercana al punto; null si no hay. */
    private static double[][] estacionMetrobus(int linea, LatLng pos) {
        int base = baseLinea(linea);
        double[][] mejor = null; double dMin = MAX_PUNTO_A_TECHO_MB_M;
        for (double[][] e : AndenesMetrobus.DATOS) {
            if ((int) e[0][0] != base) continue;
            if (Linea.distancia(pos, new LatLng(e[0][1], e[0][2])) > 250.0) continue;
            for (int i = 1; i < e.length; i++) {
                double[] c = e[i];
                for (int k = 1; k + 3 < c.length; k += 2) {
                    double d = Linea.distancia(proyecta(new LatLng(c[k], c[k + 1]),
                            new LatLng(c[k + 2], c[k + 3]), pos), pos);
                    if (d <= dMin) { dMin = d; mejor = e; }
                }
            }
        }
        return mejor;
    }

    /**
     * Centro de la plataforma de una estación para PINTARLA en el mapa: el punto medio (a lo largo) de
     * cada techo medido en {@link AndenesMxb}/{@link AndenesMetrobus} y, si son varios (un andén por
     * sentido o por servicio), el promedio de esos puntos medios. {@code lado}: 0 = toda la estación;
     * 1/2 = solo el andén de ese sentido. El exprés de Mexibús (12X) usa sus techos (11/12) si los hay.
     * null si la estación no tiene techos medidos (se queda el punto del catálogo).
     */
    static LatLng centroPlataforma(int linea, LatLng pos, int lado) {
        double[][] e = estacionMxb(linea, pos);
        if (e == null) return null;
        boolean expres = linea >= 121 && linea <= 124;
        double lat = 0, lon = 0; int n = 0;
        for (int pasada = 0; pasada < 2 && n == 0; pasada++) {
            boolean usarExp = expres && pasada == 0;
            java.util.Set<String> vistos = new java.util.HashSet<>();
            for (int i = 1; i < e.length; i++) {
                double[] c = e[i];
                int l = (int) c[0];
                boolean esExp = l >= 11;
                if (esExp != usarExp) continue;
                int s = esExp ? l - 10 : l;
                if (lado != 0 && s != lado) continue;
                if (c.length < 5) continue;
                // El mismo techo repetido para los dos sentidos (plataforma central) cuenta una vez.
                StringBuilder k = new StringBuilder();
                double[] pts = java.util.Arrays.copyOfRange(c, 1, c.length);
                double[] ord = pts.clone();
                if (ord[0] > ord[ord.length - 2] || (ord[0] == ord[ord.length - 2] && ord[1] > ord[ord.length - 1])) {
                    for (int a = 0, b = ord.length - 2; a < b; a += 2, b -= 2) {
                        double t0 = ord[a], t1 = ord[a + 1];
                        ord[a] = ord[b]; ord[a + 1] = ord[b + 1]; ord[b] = t0; ord[b + 1] = t1;
                    }
                }
                for (double v : ord) k.append(Math.round(v * 1e6)).append(',');
                if (!vistos.add(k.toString())) continue;
                LatLng m = puntoMedio(pts);
                lat += m.latitude; lon += m.longitude; n++;
            }
            if (!expres) break;
        }
        return n == 0 ? null : new LatLng(lat / n, lon / n);
    }

    /** Punto a la mitad (por longitud) de una polilínea {lat1, lon1, lat2, lon2, ...}. */
    private static LatLng puntoMedio(double[] p) {
        int np = p.length / 2;
        if (np == 1) return new LatLng(p[0], p[1]);
        double total = 0;
        double[] tramo = new double[np - 1];
        for (int i = 0; i + 1 < np; i++) {
            tramo[i] = Linea.distancia(new LatLng(p[2 * i], p[2 * i + 1]), new LatLng(p[2 * i + 2], p[2 * i + 3]));
            total += tramo[i];
        }
        double mitad = total / 2;
        for (int i = 0; i + 1 < np; i++) {
            if (mitad <= tramo[i] || i == np - 2) {
                double f = tramo[i] > 0 ? Math.min(1, mitad / tramo[i]) : 0;
                return new LatLng(p[2 * i] + (p[2 * i + 2] - p[2 * i]) * f,
                        p[2 * i + 1] + (p[2 * i + 3] - p[2 * i + 1]) * f);
            }
            mitad -= tramo[i];
        }
        return new LatLng(p[0], p[1]);
    }

    private static double[][] andenMxb(Parada p) {
        return p == null ? null : estacionMxb(p.linea, p.pos);
    }

    /** Sentido de viaje en una estación de Mexibús según la estación vecina de la misma línea:
     *  1 = sentido A (el del trazo "ruta"), 2 = sentido B, 0 si no se puede saber. */
    static int ladoMxb(int linea, LatLng pos, int prevLin, int nextLin, LatLng prevPos, LatLng nextPos) {
        double[][] e = estacionMxb(linea, pos);
        if (e == null) return 0;
        int b = baseLinea(linea);
        double dLat, dLon;
        if (nextPos != null && nextLin >= 0 && baseLinea(nextLin) == b) {
            dLat = nextPos.latitude - pos.latitude; dLon = nextPos.longitude - pos.longitude;
        } else if (prevPos != null && prevLin >= 0 && baseLinea(prevLin) == b) {
            dLat = pos.latitude - prevPos.latitude; dLon = pos.longitude - prevPos.longitude;
        } else return 0;
        double este = dLon * Math.cos(Math.toRadians(pos.latitude)), norte = dLat;
        double prod = este * e[0][3] + norte * e[0][4];
        if (prod == 0) return 0;
        return prod > 0 ? 1 : 2;
    }

    /** ¿La estación tiene andenes medidos en AndenesMxb? */
    public static boolean tieneAndenMxb(Parada p) { return andenMxb(p) != null; }

    /** Distancia (m) del usuario al andén de su sentido y servicio; -1 si la estación no está en
     *  AndenesMxb. Sin sentido conocido (ladoMxb = 0) se mide contra los andenes de ambos sentidos. */
    public static double distanciaAndenMxb(Parada p, double lat, double lon) {
        return distanciaAndenMxb(p, lat, lon, false, Float.NaN);
    }

    /** Como {@link #distanciaAndenMxb(Parada, double, double)} con el RUMBO de la unidad (grados, NaN = sin
     *  rumbo): en las estaciones con límite lateral (Centro Cultural L2A) decide por el sentido de avance. */
    public static double distanciaAndenMxb(Parada p, double lat, double lon, float rumbo) {
        return distanciaAndenMxb(p, lat, lon, false, rumbo);
    }

    public static double distanciaTechoMxb(Parada p, double lat, double lon, float rumbo) {
        return distanciaAndenMxb(p, lat, lon, true, rumbo);
    }

    /** Como {@link #distanciaAndenMxb}, pero solo cuenta si estás ENTRE las dos puntas del techo del
     *  andén (la proyección sobre el corredor no se sale por sus extremos): devuelve la distancia
     *  lateral al techo, o 9999 si quedas antes o después de él. -1 si la estación no está en AndenesMxb. */
    public static double distanciaTechoMxb(Parada p, double lat, double lon) {
        return distanciaAndenMxb(p, lat, lon, true, Float.NaN);
    }

    /** Centro del andén (techo) de tu sentido y servicio en una estación de Mexibús con andenes medidos;
     *  null si no hay datos. Sirve para orientar a pie (dónde queda el andén) mejor que el punto de la
     *  estación, que está entre los dos sentidos. */
    public static LatLng centroAndenMxb(Parada p) {
        double[][] e = andenMxb(p);
        if (e == null) return null;
        boolean exp = p.linea >= 120;
        for (int intento = 0; intento < 3; intento++) {
            double sLat = 0, sLon = 0; int n = 0;
            for (int i = 1; i < e.length; i++) {
                double[] c = e[i];
                int lado = (int) c[0];
                if (intento == 0 && (lado >= 10) != exp) continue;
                if (intento <= 1 && p.ladoMxb != 0 && lado % 10 != p.ladoMxb) continue;
                for (int k = 1; k + 1 < c.length; k += 2) { sLat += c[k]; sLon += c[k + 1]; n++; }
            }
            if (n > 0) return new LatLng(sLat / n, sLon / n);
        }
        return null;
    }

    /** Distancia lateral de u al corredor c (vértices desde el índice 1) sin salirse de sus puntas;
     *  MAX_VALUE si la proyección queda antes del primer vértice o después del último. */
    /** Metros que se alarga cada punta del techo para el aviso de llegada de Mexibús. */
    static final double EXTRA_PUNTAS_TECHO_M = 30.0;

    /** Posición (m) de un punto a lo largo del eje de la estación (dirección del sentido A). */
    private static double ejeEstacion(double[] cab, double lat, double lon) {
        return (lon - cab[2]) * Math.cos(Math.toRadians(cab[1])) * 111320.0 * cab[3]
                + (lat - cab[1]) * 111320.0 * cab[4];
    }

    /** Distancia lateral de u al corredor c extendido para cubrir la estación COMPLETA de techo a techo:
     *  cada punta se alarga hasta el extremo más lejano de cualquier techo de la estación (los dos
     *  sentidos y servicios, con el hueco entre plataformas escalonadas) más EXTRA_PUNTAS_TECHO_M. */
    private static double distanciaTechoACorredor(double[][] e, double[] c, LatLng u) {
        double sMin = Double.MAX_VALUE, sMax = -Double.MAX_VALUE;
        for (int i = 1; i < e.length; i++)
            for (int k = 1; k + 1 < e[i].length; k += 2) {
                double s = ejeEstacion(e[0], e[i][k], e[i][k + 1]);
                sMin = Math.min(sMin, s); sMax = Math.max(sMax, s);
            }
        double s0 = ejeEstacion(e[0], c[1], c[2]), sN = ejeEstacion(e[0], c[c.length - 2], c[c.length - 1]);
        double extIni, extFin;
        if (s0 <= sN) { extIni = s0 - sMin; extFin = sMax - sN; }
        else { extIni = sMax - s0; extFin = sN - sMin; }
        return distanciaDentroCorredor(c, u, Math.max(0, extIni) + EXTRA_PUNTAS_TECHO_M,
                Math.max(0, extFin) + EXTRA_PUNTAS_TECHO_M);
    }

    private static double distanciaDentroCorredor(double[] c, LatLng u, double extIniM, double extFinM) {
        double min = Double.MAX_VALUE;
        int n = (c.length - 1) / 2;   // número de vértices
        double cosLat = Math.cos(Math.toRadians(c[1]));
        double px = u.longitude * cosLat, py = u.latitude;
        double tPrev = 0;   // t sobre el tramo anterior (para el hueco exterior de un quiebre)
        for (int i = 0; i + 1 < n; i++) {
            double ax = c[1 + 2 * i + 1] * cosLat, ay = c[1 + 2 * i];
            double bx = c[1 + 2 * (i + 1) + 1] * cosLat, by = c[1 + 2 * (i + 1)];
            double dx = bx - ax, dy = by - ay, len2 = dx * dx + dy * dy;
            if (len2 == 0) continue;
            double t = ((px - ax) * dx + (py - ay) * dy) / len2;
            // Del lado exterior de un quiebre interior, la proyección se sale de ambos tramos: cuenta el vértice.
            if (i > 0 && tPrev > 1 && t < 0) min = Math.min(min, Linea.distancia(new LatLng(c[1 + 2 * i], c[1 + 2 * i + 1]), u));
            tPrev = t;
            // Las puntas del techo se alargan EXTRA_PUNTAS_TECHO_M: el aviso de llegada suena a tiempo,
            // con la unidad entrando al andén, y no hasta que ya está bajo el techo.
            double tMin = i == 0 ? -extIniM / (Math.sqrt(len2) * 111320.0) : 0;
            double tMax = i + 2 == n ? 1 + extFinM / (Math.sqrt(len2) * 111320.0) : 1;
            if (t < tMin || t > tMax) continue;
            min = Math.min(min, Math.abs((px - ax) * dy - (py - ay) * dx) / Math.sqrt(len2) * 111320.0);
        }
        return min;
    }

    private static double distanciaAndenMxb(Parada p, double lat, double lon, boolean soloTecho, float rumbo) {
        double[][] e = andenMxb(p);
        if (e == null) return -1;
        boolean exp = p.linea >= 120;
        LatLng u = new LatLng(lat, lon);
        if (e[0].length > 5 && fueraPorLimiteLateral(e[0], lat, lon, rumbo)) return 9999.0;
        // 1) su servicio y su sentido; 2) su sentido, cualquier servicio; 3) cualquiera.
        for (int intento = 0; intento < 3; intento++) {
            double min = Double.MAX_VALUE;
            boolean hay = false;   // algún corredor pasó el filtro de este intento
            for (int i = 1; i < e.length; i++) {
                double[] c = e[i];
                int lado = (int) c[0];
                boolean cExp = lado >= 10;
                int sentido = lado % 10;
                if (intento == 0 && cExp != exp) continue;
                if (intento <= 1 && p.ladoMxb != 0 && sentido != p.ladoMxb) continue;
                hay = true;
                if (c.length == 3) { min = Math.min(min, Linea.distancia(new LatLng(c[1], c[2]), u)); continue; }
                if (soloTecho) { min = Math.min(min, distanciaTechoACorredor(e, c, u)); continue; }
                for (int k = 1; k + 3 < c.length; k += 2)
                    min = Math.min(min, Linea.distancia(proyecta(new LatLng(c[k], c[k + 1]),
                            new LatLng(c[k + 2], c[k + 3]), u), u));
            }
            if (min < Double.MAX_VALUE) return min;
            // Con techo: si ya hubo andenes de tu sentido/servicio y quedas fuera de sus puntas, no se
            // cae a los de OTRO sentido (contaría el techo de enfrente).
            // El techo del OTRO servicio en tu mismo sentido sí cuenta (intento 1): si vas en la unidad
            // del otro servicio para en su techo, y la llegada a la estación debe sonar igual.
            if (soloTecho && hay && (intento >= 1 || p.ladoMxb == 0)) return 9999.0;
        }
        return soloTecho ? 9999.0 : -1;
    }

    /** Holgura lateral (m) con rumbo conocido y a favor del andén: el error normal del GPS. */
    static final double LIM_LATERAL_CON_RUMBO_M = 25.0;

    /**
     * Límite lateral de AndenesMxb (Centro Cultural L2A): el trazo pasa ANTES por la calle del norte, a
     * ~9-14 m del andén y en sentido CONTRARIO, y luego da la vuelta y entra al andén en el sentido A.
     * Con rumbo: avanzar contra el sentido A = es la calle del norte, no cuenta; a favor = es el andén,
     * cuenta hasta {@link #LIM_LATERAL_CON_RUMBO_M} (antes, con solo los 8 m del límite, un error del GPS de
     * ~13 m en el andén dejaba la estación sin sonar). Sin rumbo: el límite de siempre (limIzq).
     */
    static boolean fueraPorLimiteLateral(double[] cab, double lat, double lon, float rumbo) {
        double este = (lon - cab[2]) * Math.cos(Math.toRadians(cab[1])) * 111320.0;
        double norte = (lat - cab[1]) * 111320.0;
        double izq = -cab[4] * este + cab[3] * norte;
        if (!Float.isNaN(rumbo)) {
            double r = Math.toRadians(rumbo);
            double aFavor = Math.sin(r) * cab[3] + Math.cos(r) * cab[4];   // >0: avanzas en el sentido A
            if (aFavor < 0) return izq > 0;    // a contraflujo (la calle del norte queda a la izquierda): solo del lado del andén
            return Math.abs(izq) > LIM_LATERAL_CON_RUMBO_M;
        }
        return izq > cab[5];
    }

    public static boolean esCedaEcatepec(Parada p) {
        if (p == null || p.pos == null) return false;
        return Linea.distancia(p.pos, CEDA_ECATEPEC_L4) <= 30.0 || Linea.distancia(p.pos, CEDA_ECATEPEC_L1) <= 30.0;
    }

    /** Distancia (m) del usuario al corredor de CEDA Ecatepec (el de L4 o el de L1, según corresponda);
     *  -1 si la parada no es esa estación (entonces se mide contra el punto, o contra otro mecanismo).
     *  Cubre la plataforma cuádruple unida de cada una. */
    public static double distanciaCedaEcatepec(Parada p, double lat, double lon) {
        if (p == null || p.pos == null) return -1;
        LatLng[] poli;
        if (p.pos.equals(CEDA_L1_A)) poli = Z_CEDA_L1_A;
        else if (p.pos.equals(CEDA_L1_B)) poli = Z_CEDA_L1_B;
        else if (p.pos.equals(CEDA_L4_C)) poli = Z_CEDA_L4_C;
        else if (p.pos.equals(CEDA_L4_D)) poli = Z_CEDA_L4_D;
        else if (Linea.distancia(p.pos, CEDA_ECATEPEC_L4) <= 30.0) poli = Z_CEDA_ECATEPEC_L4;
        else if (Linea.distancia(p.pos, CEDA_ECATEPEC_L1) <= 30.0) poli = Z_CEDA_ECATEPEC_L1;
        else return -1;
        LatLng u = new LatLng(lat, lon);
        double min = Double.MAX_VALUE;
        for (int i = 0; i + 1 < poli.length; i++)
            min = Math.min(min, Linea.distancia(proyecta(poli[i], poli[i + 1], u), u));
        return min;
    }

    /** Punto de Indios Verdes ajustado a la plataforma según el ROL en la ruta: si BOARD (la línea previa
     *  en el camino es otra o es el inicio) usa el andén de ascenso; si ALIGHT usa el de descenso. */
    static LatLng plataformaIndiosVerdes(int linea, String nombre, LatLng pos, int prevLin, int nextLin,
                                                 LatLng prevPos, LatLng nextPos) {
        if (pos != null && linea >= 1 && linea < 100 && baseLinea(linea) == 4)
            return plataformaL4Oriente(linea, nombre, pos, prevLin, nextLin, prevPos, nextPos);
        if (pos != null && norm(sinMxb(nombre)).contains("central de abastos"))
            return plataformaCedaEcatepec(linea, pos, prevLin, nextLin, prevPos, nextPos);
        if (pos == null || !norm(sinMxb(nombre)).contains("indios verdes")) return pos;
        boolean l1 = linea == 1;                          // Metrobús L1
        boolean l4 = linea == 104 || linea == 124;        // Mexibús L4 (ordinario/exprés)
        if (!l1 && !l4) return pos;
        if (l1) {
            // Metrobús L1 TERMINA en Indios Verdes: si abordas aquí = ascenso (norte); si llegas = descenso (sur).
            boolean inicioSegmento = prevLin < 0 || baseLinea(prevLin) != baseLinea(linea);
            boolean finSegmento    = nextLin < 0 || baseLinea(nextLin) != baseLinea(linea);
            boolean sale = inicioSegmento && !finSegmento;
            // REVERTIDO (corrección confirmada por el usuario con coordenadas reales): se había agregado
            // aquí un caso especial para usar el andén SUR (IV_L1_LLEGA) al abordar L1 tras bajar de
            // Mexibús L4-sur, a partir de una hipótesis armada con un video -- resultó estar mal: el
            // abordaje real de L1 en ese caso (venir de L4 viniendo del norte) sigue siendo por el andén
            // NORTE (IV_L1_SALE), igual que cualquier otro abordaje. Lo que de verdad hacía falta era
            // corregir la coordenada de IV_L1_SALE (ver su constante, arriba), no cambiar de andén.
            return sale ? IV_L1_SALE : IV_L1_LLEGA;
        }
        // mexibus.json (104/124) ya trae los 2 andenes como estaciones DISTINTAS y consecutivas (no un
        // solo punto promedio): si 'pos' ya es exactamente uno de los 2 andenes reales, se respeta tal
        // cual, sin heurística. Hace falta ANTES de la heurística de abajo: con 2 estaciones "Indios
        // Verdes" seguidas en la misma línea, cada una tiene a la OTRA como vecina inmediata -- la
        // heurística compararía Indios-Verdes contra Indios-Verdes (no contra La Raza/Periférico de
        // verdad) y las 2 colapsarían al mismo andén (confirmado con datos reales de la secuencia:
        // La Raza→LLEGA→SALE→Periférico, en ambos sentidos).
        if (pos.equals(IV_L4_LLEGA) || pos.equals(IV_L4_SALE)) return pos;
        // Mexibús L4 (otros casos, p. ej. si algún día vuelve a haber un solo punto promedio): la
        // plataforma depende del SENTIDO de viaje (hacia el norte / UMB Tecámac = andén norte SALE;
        // hacia el sur / La Raza = andén sur LLEGA). El sentido se determina con la estación VECINA de
        // la MISMA línea (L4), nunca con la del TRANSBORDO (Metrobús L1): su coordenada GTFS de "Indios
        // Verdes" es una representativa propia de esa agencia y no tiene por qué reflejar hacia dónde
        // caminabas en L4. Bosques→IPN es el caso real: la coordenada de Metrobús L1 (19.49678) cae
        // ~190 m al NORTE de la de Mexibús L4 (19.495027) pese a que ibas hacia el SUR — al preferir
        // siempre 'nextPos' (aquí, el nodo de L1) se leía 'norte=true' y se asignaba el andén de ascenso
        // NORTE (a solo 40 m del de abordaje de L1) en vez del de llegada SUR (a 275 m real): el aviso
        // de cambio de línea quedaba disparando casi de inmediato al llegar.
        boolean prevMismaLinea = prevPos != null && prevLin >= 0 && baseLinea(prevLin) == baseLinea(linea);
        boolean nextMismaLinea = nextPos != null && nextLin >= 0 && baseLinea(nextLin) == baseLinea(linea);
        boolean norte;
        if (nextMismaLinea)        norte = nextPos.latitude > pos.latitude;   // el siguiente (en L4) está al norte → vas al norte
        else if (prevMismaLinea)   norte = pos.latitude > prevPos.latitude;   // vienes (en L4) del sur → vas al norte
        else if (nextPos != null)  norte = nextPos.latitude > pos.latitude;   // sin vecino de L4: último recurso
        else if (prevPos != null)  norte = pos.latitude > prevPos.latitude;
        else                       norte = false;
        return norte ? IV_L4_SALE : IV_L4_LLEGA;
    }

    private static Map<String, LatLng> POS_EST;
    /** Posición de una estación por nombre normalizado (cacheada), para ubicar terminales. */
    private static LatLng posEstacion(Context ctx, String nn) {
        if (POS_EST == null) {
            POS_EST = new HashMap<>();
            for (Linea l : GtfsRepository.getRuteables(ctx))
                for (Estacion e : l.estaciones) if (!e.soloMapa) POS_EST.put(norm(e.nombre), e.posicion);
        }
        return POS_EST.get(nn);
    }

    /**
     * Trazo de un recorrido MIXTO: recorre sus estaciones en orden y, por cada tramo de la
     * misma línea, usa la geometría real de esa línea (o la sublínea por sentido en L7) para
     * seguir la calle y caer en cada estación. Si una línea no tiene trazo cercano, ese tramo
     * va por las estaciones (recto), sin desviarse.
     */
    private static List<LatLng> trazoMixto(Context ctx, Route r, int siA, int siB) {
        // Shape propio del recorrido mixto POR SENTIDO (A31/H72 son couplet: cada sentido va por
        // calles distintas). Incluye los conectores entre líneas (A31 por Eje 2 Norte, etc.).
        String base = claveMixta(r.id);
        List<LatLng> propio = elegirSentido(
                GtfsRepository.sublinea(ctx, base + "-ida"),
                GtfsRepository.sublinea(ctx, base + "-vuelta"),
                r.stops.get(siA).pos, r.stops.get(siB).pos);
        if (propio != null && propio.size() >= 2)
            return subRuta(propio, r.stops.get(siA).pos, r.stops.get(siB).pos);

        List<Integer> orden = new ArrayList<>();
        if (siA <= siB) for (int k = siA; k <= siB; k++) orden.add(k);
        else for (int k = siA; k >= siB; k--) orden.add(k);

        List<LatLng> out = new ArrayList<>();
        int i = 0;
        while (i < orden.size()) {
            int linea = r.stops.get(orden.get(i)).linea;
            int j = i;
            while (j + 1 < orden.size() && r.stops.get(orden.get(j + 1)).linea == linea) j++;
            List<LatLng> grupo = new ArrayList<>();
            for (int t = i; t <= j; t++) grupo.add(r.stops.get(orden.get(t)).pos);

            // Se dibuja por PARES consecutivos: así el trazo pasa por CADA estación intermedia
            // (p. ej. Terminal 1 entre San Lázaro y Terminal 2) y no se salta ninguna al rebanar.
            if (grupo.size() >= 2) {
                // Continuidad entre pares consecutivos: cuando dos tramos seguidos usan fuentes de
                // geometría distintas (p. ej. "L3-vuelta" para uno y "L1-ida"/"L1-vuelta" para el
                // siguiente), sus proyecciones de la MISMA estación compartida pueden no coincidir
                // espacialmente (cada shape pasa por una calle distinta) -- eso se veía como un
                // "gancho" en el mapa. 'ultimoPunto' se reinicia en cada 'grupo' (cambio de línea),
                // así nunca se compara entre estaciones que no son realmente consecutivas.
                LatLng ultimoPunto = null;
                for (int t = 0; t + 1 < grupo.size(); t++) {
                    LatLng pa = grupo.get(t), pb = grupo.get(t + 1);
                    List<LatLng> par = java.util.Arrays.asList(pa, pb);
                    List<LatLng> geo = geomLinea(ctx, linea, r.id, par);
                    List<LatLng> sub = (geo != null && geo.size() >= 2) ? subRuta(geo, pa, pb) : null;
                    // El ramal del aeropuerto (L4-aero) es geometría dedicada y correcta aunque sea
                    // larga (el bus rodea de T1 a T2 ~4.7 km): ahí NO se aplica la guarda de longitud.
                    // En el resto, si la rebanada se va por el lado largo del lazo, mejor recto.
                    boolean aero = (linea == 4 && enZonaAeropuerto(ctx, par));
                    List<LatLng> tramo = (sub != null && sub.size() >= 2
                            && (aero || longitud(sub) <= 2.2 * Linea.distancia(pa, pb) + 400))
                            ? sub : java.util.Arrays.asList(pa, pb);
                    // 'pa' (= grupo.get(t)) es la estación REAL compartida con el tramo anterior: es
                    // el mismo valor que ya era 'pb' en la iteración previa, conocido por topología
                    // (nunca se infiere por cercanía). Si el salto entre lo ya dibujado y el nuevo
                    // tramo supera 10 m, se inserta esa posición real como punto de unión, SIN
                    // desplazar ningún punto de las geometrías originales.
                    if (ultimoPunto != null && !tramo.isEmpty()
                            && Linea.distancia(ultimoPunto, tramo.get(0)) > 10.0) {
                        out.add(pa);
                    }
                    out.addAll(tramo);
                    ultimoPunto = tramo.get(tramo.size() - 1);
                }
            } else {
                out.addAll(grupo);
            }
            i = j + 1;
        }
        return out;
    }

    /** Longitud total de una polilínea (m). */
    private static double longitud(List<LatLng> pts) {
        double d = 0;
        for (int i = 0; i + 1 < pts.size(); i++) d += Linea.distancia(pts.get(i), pts.get(i + 1));
        return d;
    }

    /** Clave del shape propio de un recorrido mixto en sublineas.json (A31/H72). */
    private static String claveMixta(String id) {
        if (id == null) return null;
        return "MX-" + (id.endsWith("<") ? id.substring(0, id.length() - 1) : id);
    }

    /** Geometría real de una línea para un tramo mixto (L7: sublínea por sentido del couplet). */
    private static List<LatLng> geomLinea(Context ctx, int linea, String seqId, List<LatLng> grupo) {
        if (linea == 7) return GtfsRepository.sublinea(ctx, claveSublineaL7(seqId, grupo));
        if (linea == 4) {
            // El PAR T1<->T2 siempre usa la lanzadera dedicada (shape con buena resolución en AMBOS
            // extremos), sin importar qué servicio ganó el Dijkstra para esa arista: el shape crudo
            // de "L4-AA-ida" sí toca T1 pero se queda a ~1.5 km de T2 (nunca llega), así que si
            // Dijkstra elige AA-ida para el brinco final San Lázaro-T1-T2, la rebanada T1->T2 salía
            // trunca (el trazo se cortaba antes de llegar a Terminal 2).
            if (grupo.size() == 2) {
                LatLng t1 = posEstacion(ctx, "terminal 1"), t2 = posEstacion(ctx, "terminal 2");
                boolean t1aT2 = cerca(grupo.get(0), t1) && cerca(grupo.get(1), t2);
                boolean t2aT1 = cerca(grupo.get(0), t2) && cerca(grupo.get(1), t1);
                if (t1aT2 || t2aT1) {
                    List<LatLng> directo = GtfsRepository.sublinea(ctx, t1aT2 ? "L4-T1T2-ida" : "L4-T1T2-vuelta");
                    if (directo != null && directo.size() >= 2) return directo;
                }
            }
            // Cada servicio de L4 tiene su shape PROPIO del GTFS (Ruta Norte/Sur, Hidalgo–Alameda
            // Oriente, Aeropuerto–Amajac): se prueba PRIMERO porque es la geometría exacta de ESE
            // tramo. Se quita el sufijo "<" del sentido invertido (p. ej. "L4-RN<") para hallar la
            // sublínea; subRuta ya orienta el trazo, así que el mismo shape sirve para ambos sentidos.
            String sk = seqId != null && seqId.endsWith("<") ? seqId.substring(0, seqId.length() - 1) : seqId;
            List<LatLng> serv = sk != null ? GtfsRepository.sublinea(ctx, sk) : null;
            if (serv != null && serv.size() >= 2) return serv;
            // Sin shape propio identificado (ruta base / caller genérico): la ruta base es un lazo y
            // al rebanar San Lázaro→T2 por cercanía se salta la Terminal 1; usar el ramal dedicado
            // San Lázaro→T1→T2 cuando el tramo TOCA las terminales. OJO: este heurístico de cercanía
            // (2500 m) es deliberadamente el ÚLTIMO recurso, no el primero — antes se probaba primero
            // y daba un falso positivo real: el servicio L4-HAO (Hidalgo–Alameda Oriente) pasa por
            // Pantitlán y Calle 6, a pocos cientos de metros del aeropuerto pero en un servicio sin
            // relación con él, y su trazo se sustituía por el lazo San Lázaro-T1-T2 completo (varios
            // km de desvío ajeno al tramo real) aunque su propio shape "L4-HAO" ya existía y era correcto.
            if (enZonaAeropuerto(ctx, grupo)) {
                // Ida: San Lázaro→T1→T2 (pasa por T1). Vuelta: T2→San Lázaro DIRECTO (sin T1).
                boolean vuelta = seqId != null && seqId.toLowerCase().contains("vuelta");
                List<LatLng> aero = GtfsRepository.sublinea(ctx, vuelta ? "L4-aero-vuelta" : "L4-aero-ida");
                if (aero != null && aero.size() >= 2) return aero;
            }
        }
        if (linea == 3 && grupo.size() == 2) {
            // Desvío de "La Raza": medí contra sublineas.json que el shape genérico de L3
            // ("L3-vuelta", el que usa geomSentido() más abajo) pasa a ~269 m de la estación real
            // "La Raza" -- la calle que SÍ pasa por ahí es la de Línea 1 (comparte corredor con el
            // acceso al CETRAM La Raza): a 63-68 m de "La Raza" y a 53-80 m de "Circuito". Por eso
            // el PAR Circuito↔La Raza usa L1-ida/L1-vuelta en vez del shape de L3.
            LatLng laRaza = posEstacion(ctx, "la raza");
            LatLng hospitalLaRaza = posEstacion(ctx, "hospital la raza");
            LatLng circuito = posEstacion(ctx, "circuito");
            boolean g0LaRaza = cerca(grupo.get(0), laRaza), g1LaRaza = cerca(grupo.get(1), laRaza);
            boolean tocaCircuitoLaRaza = (cerca(grupo.get(0), circuito) && g1LaRaza)
                    || (g0LaRaza && cerca(grupo.get(1), circuito));
            if (tocaCircuitoLaRaza) {
                List<LatLng> l1 = elegirSentido(GtfsRepository.sublinea(ctx, "L1-ida"),
                        GtfsRepository.sublinea(ctx, "L1-vuelta"), grupo.get(0), grupo.get(1));
                if (l1 != null && l1.size() >= 2) return l1;
            }
            // El PAR La Raza↔Hospital La Raza SÍ tiene shape calle-por-calle real, pero NO en
            // sublineas.json (L1 pasa a ~340-375 m de Hospital La Raza; "L3-vuelta" pasa a ~269 m de
            // La Raza) sino en segmentos.json (Linea.segmentos), que ya usa MapFragment para el mapa
            // general ("trazado oficial por tramos, sin huecos"): el segmento[4] de L3 conecta ambas
            // estaciones con 9 puntos reales. Se busca ese tramo por EXTREMOS (ver segmentoEntre());
            // si algún día no calzara, se conserva la recta honesta como respaldo.
            boolean tocaLaRazaHospital = (g0LaRaza && cerca(grupo.get(1), hospitalLaRaza))
                    || (cerca(grupo.get(0), hospitalLaRaza) && g1LaRaza);
            if (tocaLaRazaHospital) {
                List<LatLng> seg = segmentoEntre(ctx, 3, grupo.get(0), grupo.get(1));
                if (seg != null && seg.size() >= 2) return seg;
                return null;   // sin segmento compatible: recta honesta (respaldo ya usado por trazoMixto())
            }

            // El PAR que toca Buenavista II o III usa el desvío dedicado (shape propio del GTFS):
            // la troncal genérica ("L3-vuelta", vía geomSentido) pasa de largo ~500 m al este y
            // NUNCA llega a esas 2 plataformas. El resto del tramo (Tenayuca hasta Ricardo Flores
            // Magón) SÍ está bien resuelto en "L3-vuelta", así que solo se sustituye este último par.
            LatLng bII = posEstacion(ctx, "buenavista ii"), bIII = posEstacion(ctx, "buenavista iii");
            boolean tocaBuenavista = cerca(grupo.get(0), bII) || cerca(grupo.get(1), bII)
                    || cerca(grupo.get(0), bIII) || cerca(grupo.get(1), bIII);
            if (tocaBuenavista) {
                boolean vuelta = seqId != null && seqId.toLowerCase().contains("vuelta");
                List<LatLng> desvio = GtfsRepository.sublinea(ctx, vuelta ? "L3-TB-vuelta" : "L3-TB-ida");
                if (desvio != null && desvio.size() >= 2) return desvio;
            }
        }
        return geomSentido(ctx, linea, grupo.get(0), grupo.get(grupo.size() - 1));
    }

    /** ¿El punto está a menos de 300 m de la referencia (p. ej. Terminal 1/2)? */
    private static boolean cerca(LatLng p, LatLng ref) {
        return ref != null && p != null && Linea.distancia(p, ref) < 300;
    }

    /**
     * Busca en Linea.segmentos (segmentos.json, el trazado "por tramos, sin huecos" que ya usa
     * MapFragment para el mapa general) un tramo cuyos EXTREMOS (primer/último punto) estén cerca
     * de p0/p1, y lo devuelve orientado p0 → p1. Uso puntual: SOLO para el carve-out La
     * Raza↔Hospital La Raza en geomLinea(); no se generaliza a otros pares ni otras líneas.
     *
     * Si el tramo encontrado requiere el sentido contrario al de "ida" (el array normal de
     * Linea.segmentos) Y existe una geometría de "vuelta" DEDICADA para ese mismo índice
     * (Linea.segmentosVuelta, ver {@link GtfsRepository}), se usa esa geometría real tal cual
     * (sin invertir nada) en vez de invertir la de ida -- para tramos de un solo sentido donde la
     * calle de vuelta NO es la misma que la de ida recorrida al revés (p. ej. un retorno vial). Si
     * no hay variante de vuelta para ese índice, se conserva el comportamiento de siempre
     * (invertir la de ida).
     */
    private static List<LatLng> segmentoEntre(Context ctx, int linea, LatLng p0, LatLng p1) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null || l.segmentos == null) return null;
        for (int i = 0; i < l.segmentos.size(); i++) {
            List<LatLng> seg = l.segmentos.get(i);
            if (seg.size() < 2) continue;
            LatLng ini = seg.get(0), fin = seg.get(seg.size() - 1);
            boolean directo = cerca(ini, p0) && cerca(fin, p1);
            boolean inverso = !directo && cerca(ini, p1) && cerca(fin, p0);
            if (!directo && !inverso) continue;
            List<LatLng> vueltaDedicada = (inverso && l.segmentosVuelta != null) ? l.segmentosVuelta.get(i) : null;
            List<LatLng> out;
            if (vueltaDedicada != null && vueltaDedicada.size() >= 2) {
                out = new ArrayList<>(vueltaDedicada);
            } else {
                out = new ArrayList<>(seg);
                if (inverso) java.util.Collections.reverse(out);
            }
            return out;
        }
        return null;
    }

    /** ¿El tramo pasa por la zona del aeropuerto (cerca de Terminal 1/2)? */
    private static boolean enZonaAeropuerto(Context ctx, List<LatLng> grupo) {
        LatLng t1 = posEstacion(ctx, "terminal 1"), t2 = posEstacion(ctx, "terminal 2");
        for (LatLng p : grupo) {
            if (t1 != null && Linea.distancia(p, t1) < 2500) return true;
            if (t2 != null && Linea.distancia(p, t2) < 2500) return true;
        }
        return false;
    }

    /**
     * Trazo del SENTIDO de viaje de una línea (carril ida/vuelta correcto). Elige el sentido
     * cuyo inicio queda más cerca del origen del tramo; si no hay sublíneas, usa la ruta base.
     */
    private static List<LatLng> geomSentido(Context ctx, int linea, LatLng desde, LatLng hasta) {
        List<LatLng> ida = GtfsRepository.sublinea(ctx, "L" + linea + "-ida");
        List<LatLng> vuelta = GtfsRepository.sublinea(ctx, "L" + linea + "-vuelta");
        if (ida == null && vuelta == null) {
            Linea l = GtfsRepository.porNumero(ctx, linea);
            if (l == null) return null;
            // Mexibús con contraflujo propio en mexibus.json (L2, L4, L2/L4 Exprés): "ruta" va de la
            // primera a la última estación y "ruta_vuelta" al revés (ver "sentido"/"sentido_vuelta" y
            // tools/mexibus_gtfs_trazos.py --sentidos), así que se elige igual que las sublíneas.
            if (l.rutaVuelta != null) return elegirSentido(l.ruta, l.rutaVuelta, desde, hasta);
            return l.ruta;
        }
        return elegirSentido(ida, vuelta, desde, hasta);
    }

    /**
     * Elige entre ida/vuelta el shape que va en la dirección origen→destino: aquel donde 'desde'
     * se proyecta ANTES que 'hasta' (robusto también para tramos a media ruta). Empata por extremos.
     */
    static List<LatLng> elegirSentido(List<LatLng> ida, List<LatLng> vuelta, LatLng desde, LatLng hasta) {
        if (ida == null) return vuelta;
        if (vuelta == null) return ida;
        boolean idaOk = idxCercano(ida, desde) <= idxCercano(ida, hasta);
        boolean vueOk = idxCercano(vuelta, desde) <= idxCercano(vuelta, hasta);
        if (idaOk != vueOk) return idaOk ? ida : vuelta;
        double dIda = Linea.distancia(ida.get(0), desde) + Linea.distancia(ida.get(ida.size() - 1), hasta);
        double dVue = Linea.distancia(vuelta.get(0), desde) + Linea.distancia(vuelta.get(vuelta.size() - 1), hasta);
        return dVue < dIda ? vuelta : ida;
    }

    /** Sentido del couplet L7: hacia Campo Marte (sur) por De los Misterios; al norte por GAM. */
    private static String claveSublineaL7(String seqId, List<LatLng> grupo) {
        if ("L7-IC".equals(seqId) || "L7-HC".equals(seqId)) return "L7-sur";      // hacia Campo Marte
        if ("L7-CI".equals(seqId) || "L7-CH".equals(seqId)) return "L7-norte";     // hacia Indios Verdes
        // Otros mixtos que tocan L7 (fuera del couplet ambos trazos coinciden): por rumbo.
        if (grupo.size() >= 2 && grupo.get(grupo.size() - 1).longitude < grupo.get(0).longitude)
            return "L7-sur";
        return "L7-norte";
    }

    /** ¿El trazado pasa a menos de ~120 m del punto? Se mide contra el SEGMENTO más cercano (no contra
     *  los vértices), porque la polilínea puede tener vértices muy espaciados en tramos rectos y aun así
     *  pasar justo sobre la estación (p. ej. el ramal norte de L4). Medir a vértice descartaba geometría
     *  válida y caía a líneas rectas. */
    private static boolean cercaDeRuta(List<LatLng> ruta, LatLng p) {
        for (int i = 0; i + 1 < ruta.size(); i++)
            if (Linea.distancia(proyecta(ruta.get(i), ruta.get(i + 1), p), p) <= 120.0) return true;
        return false;
    }

    /**
     * Rebana la geometría entre a y b: PROYECTA cada extremo sobre el segmento más cercano de la
     * ruta (así el trazo cae exactamente sobre la línea a la altura de la estación y NO se
     * extiende de más), y agrega los vértices intermedios en orden.
     */
    static List<LatLng> subRuta(List<LatLng> ruta, LatLng a, LatLng b) {
        return subRuta(ruta, a, b, false);
    }

    /** Recorta el shape entre los puntos a/b. Con {@code circuito=true} (L2A/L3A, un solo sentido en
     *  bucle -- ver dirRoute("L112o"/"L113o") y su cierre last→first en el grafo), si 'a' cae MÁS
     *  ADELANTE en el shape que 'b' (sa > sb) no se retrocede (eso no existe en una vía de un sentido):
     *  se sigue hacia ADELANTE hasta el final del shape y se envuelve al principio hasta 'b'. Defecto
     *  real confirmado: antes siempre retrocedía en ese caso (misma asunción monótona que el fallback
     *  por estaciones, ver su comentario en buscarYConstruir()), dejando el trazo de L2A/L3A en el mapa
     *  incompleto o yendo por el lado equivocado del circuito cuando el tramo envuelve el punto de cierre. */
    static List<LatLng> subRuta(List<LatLng> ruta, LatLng a, LatLng b, boolean circuito) {
        List<LatLng> out = new ArrayList<>();
        if (ruta == null || ruta.size() < 2) { out.add(a); out.add(b); return out; }
        int sa = segCercano(ruta, a), sb = segCercano(ruta, b);
        LatLng pa = proyecta(ruta.get(sa), ruta.get(sa + 1), a);
        LatLng pb = proyecta(ruta.get(sb), ruta.get(sb + 1), b);
        out.add(pa);
        if (sa < sb) {
            for (int k = sa + 1; k <= sb; k++) out.add(ruta.get(k));
        } else if (sa > sb) {
            if (circuito) {
                for (int k = sa + 1; k < ruta.size(); k++) out.add(ruta.get(k));
                for (int k = 0; k <= sb; k++) out.add(ruta.get(k));
            } else {
                for (int k = sa; k >= sb + 1; k--) out.add(ruta.get(k));
            }
        }
        out.add(pb);
        return out;
    }

    /** Índice del segmento [i,i+1] de la ruta más cercano al punto p. */
    private static int segCercano(List<LatLng> ruta, LatLng p) {
        int best = 0; double bd = Double.MAX_VALUE;
        for (int i = 0; i + 1 < ruta.size(); i++) {
            double d = Linea.distancia(proyecta(ruta.get(i), ruta.get(i + 1), p), p);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    /** Punto más cercano a p sobre el segmento a–b (proyección acotada al segmento). */
    private static LatLng proyecta(LatLng a, LatLng b, LatLng p) {
        double ax = a.longitude, ay = a.latitude, dx = b.longitude - ax, dy = b.latitude - ay;
        double len2 = dx * dx + dy * dy;
        double t = len2 == 0 ? 0 : ((p.longitude - ax) * dx + (p.latitude - ay) * dy) / len2;
        t = Math.max(0, Math.min(1, t));
        return new LatLng(ay + t * dy, ax + t * dx);
    }

    private static int idxCercano(List<LatLng> ruta, LatLng p) {
        int best = 0;
        double bd = Double.MAX_VALUE;
        for (int i = 0; i < ruta.size(); i++) {
            double d = Linea.distancia(ruta.get(i), p);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }
}
