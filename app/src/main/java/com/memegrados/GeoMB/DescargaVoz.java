package com.memegrados.GeoMB;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Pre-descarga los audios del recorrido de una o varias LÍNEAS al MISMO almacenamiento que usa
 * {@link RecorridoService} (ver {@link CacheVoz} y {@link Fragmento#rutaRelativa}): los generales en
 * {@code voz/<voz>/_generales/} y los de cada estación en {@code voz/<voz>/<sistema>/<línea>/<estación>/}.
 * Lo que ya está en el teléfono (en cualquier carpeta) no se vuelve a pedir.
 */
// ============================================================
// CLASE    : DescargaVoz   (interfaz Progreso)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Pre-descarga los audios del recorrido al MISMO almacenamiento que usa
// RecorridoService (Android/data/<paquete>/files/voz/, ver CacheVoz):
//   voz/<voz>/_generales/                      conectores, tips, "N estaciones"
//   voz/<voz>/<sistema>/<línea>/<estación>/    lo de cada estación
// Una frase repetida en varias líneas se descarga UNA vez y se copia.
//
// Frases: conectores/tips/"N estaciones" (generales), nombre de cada
// estación, y avisos completos de terminal/correspondencia (Locuciones).
//
// Se baja en PAQUETES .zip (POST /api/tts/paquete del EC2, hasta 300 frases
// por petición) desde la caché permanente del servidor: cada frase se
// sintetiza con Polly/Fish Audio una sola vez para todos los dispositivos.
// Si el servidor no tiene ese endpoint, cae a una petición por frase.
//
// La interfaz Progreso reporta avance/fin para mostrar el porcentaje.
// Descarga de a una (no satura el ancho de banda). Clase de UTILIDAD.
// ============================================================
public final class DescargaVoz {

    public interface Progreso {
        void avance(int hechos, int total);
        void fin(int descargados, int total);
        void error(String msg);
    }

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean cancelar = false;
    /** Si se acumulan estos fallos SEGUIDOS, se asume que la red murió a media descarga (o nunca
     *  sirvió) y se aborta el resto -- sin esto, una Wi-Fi "conectada" pero sin internet real (portal
     *  cautivo, router sin servicio) intentaba las CENTENAS de audios uno por uno, cada uno tardando
     *  hasta ~23 s en fallar (los timeouts de descargarUno), sintiéndose "trabada" por mucho tiempo. */
    private static final int FALLOS_SEGUIDOS_ABORTAR = 6;

    /** Conectores FIJOS (sin ningún %s) que usan los avisos ya migrados a Fragmento (ver
     *  RecorridoService.avisoAbordajeFragmentos()/vozProxima()/vozLlegada()) -- reproducirlos aquí
     *  con ctx.getString(id) a secas es IDÉNTICO byte a byte a lo que arma RecorridoService en vivo
     *  (mismo recurso, cero parámetros), así que no hay riesgo de que el hash no coincida. */
    private static final int[] CONECTORES_FIJOS = {
            R.string.voz_proxima_prefijo, R.string.voz_proxima_ximena_prefijo,
            R.string.voz_llegando_est_prefijo, R.string.voz_llegando_est_ximena_prefijo,
            R.string.voz_aborda_prefijo, R.string.voz_aborda_cabina_prefijo,
            R.string.voz_tip_espacios, R.string.voz_tip_objetos, R.string.voz_tip_correr, R.string.voz_tip_rosa,
            R.string.voz_ultima_est, R.string.voz_ultima_est_cabina,
    };

    /** Tope de "N estaciones" a predescargar (catálogo COMUN, ver Fragmento) -- la línea más larga
     *  hoy tiene 51 paradas; se deja margen. Un viaje real que necesitara más caería al TTS en vivo
     *  la primera vez -- no rompe nada, solo no queda predescargado. */
    private static final int MAX_N_ESTACIONES = 60;

    private DescargaVoz() {}

    public static void cancelar() { cancelar = true; }

    /** Avisos COMPLETOS de terminal o correspondencia de cada estación de la línea (los mismos textos
     *  que arma el recorrido en vivo, vía Locuciones). Los avisos simples van en pedazos aparte. */
    static List<Fragmento> textosLinea(Context ctx, int linea) {
        // Set por (estación+texto): en la práctica los nombres de estación ya son únicos dentro de
        // una línea, así que esto rara vez deduplica algo real -- pero es la clave CORRECTA ahora que
        // la carpeta de cada texto depende de su estación (antes deduplicaba por texto a secas, sin
        // esa dependencia).
        Set<String> vistos = new LinkedHashSet<>();
        List<Fragmento> t = new ArrayList<>();
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return t;
        // Preparación con la palabra de cada tipo de cambio (debe coincidir con RecorridoService.prepTransferencia()).
        java.util.Map<Integer, String> prepPor = new java.util.HashMap<>();
        for (int pal : new int[]{R.string.voz_palabra_transbordo, R.string.voz_palabra_correspondencia, R.string.voz_palabra_conexion})
            prepPor.put(pal, ctx.getString(R.string.voz_prep_transferencia, ctx.getString(pal)));
        // Mexicable (teleférico): se viaja en CABINA, no "unidad" (debe coincidir con RecorridoService).
        String ult  = ctx.getString(linea >= 200 ? R.string.voz_ultima_est_cabina : R.string.voz_ultima_est);
        // Solo transbordo/correspondencia: su instrucción de bajada es genérica (no nombra destino),
        // ver abajo. "conexión" (Metrobús↔Edomex) NO entra aquí -- su instrucción real SÍ nombra la
        // estación+línea de destino (RecorridoService.instruccionBajada()/nombreConexion()), así que se
        // genera aparte, una vez por cada línea de conexión real de la estación (ver más abajo).
        int[] palabras = {R.string.voz_palabra_transbordo, R.string.voz_palabra_correspondencia};
        // Terminal/correspondencia en PEDAZOS (Mia y Ximena) (igual que RecorridoService.vozProxima/vozLlegada):
        // conectores generales + nombre de estación (fragmentosEstacionLinea) + transferencia compartida
        // entre estaciones. Muchos menos archivos que una frase completa por estación y variante.
        boolean enFragmentos = Locuciones.avisosEnFragmentos(ctx, linea);
        if (enFragmentos) {
            for (int id : new int[]{Locuciones.prefijoProxima(ctx, true, linea), Locuciones.prefijoLlegada(ctx, true, linea),
                    R.string.voz_camina_conexion_prefijo})
                t.add(Fragmento.comun(ctx.getString(id)));
            for (int pal : palabras)
                t.add(Fragmento.comun(ctx.getString(R.string.voz_baja_realiza, ctx.getString(pal))));
        }
        for (Estacion e : l.estaciones) {
            if (e.soloMapa) continue;
            String nom = Locuciones.nom(e.nombre);
            if (nom == null || nom.isEmpty()) continue;
            com.google.android.gms.maps.model.LatLng pos = e.posicion;
            if (enFragmentos) {
                java.util.TreeSet<Integer> bases = Locuciones.basesCorresp(ctx, linea, e.nombre, pos);
                String tf = Locuciones.tfFragmento(Locuciones.transferenciaTexto(ctx, linea, bases));
                if (!tf.isEmpty() && vistos.add("\u0000" + tf)) t.add(Fragmento.comun(tf));
                for (int b : bases) {
                    if (Locuciones.palabraTransferencia(linea, b) != R.string.voz_palabra_conexion) continue;
                    String et = Locuciones.etiquetaLinea(ctx, b, e.nombre);
                    if (vistos.add("\u0000" + et)) t.add(Fragmento.comun(et));
                }
                continue;
            }
            // El caso SIMPLE ("Próxima estación:" / "Llegando a estación:" + nombre + tip o "última
            // estación") ya va en pedazos: conectores en fragmentosComunes() y el nombre en
            // fragmentosEstacionLinea(). Aquí solo los avisos completos de terminal o correspondencia,
            // armados con las MISMAS funciones (Locuciones) y variantes de voz que el recorrido en vivo.
            if (Locuciones.esTerminal(linea, e.nombre)) {
                String tl = Locuciones.vozTerminal(ctx, linea, e.nombre, pos, true);   // llegada
                String tp = Locuciones.vozTerminal(ctx, linea, e.nombre, pos, false);  // próxima
                agregar(t, vistos, linea, nom, tl); agregar(t, vistos, linea, nom, tp); agregar(t, vistos, linea, nom, tl + ". " + ult);
                // Terminal donde se cambia de línea: "Próxima estación terminal…" + preparación, y la
                // llegada + qué hacer (como RecorridoService.vozProxima()/vozLlegada()).
                for (int b : Locuciones.basesCorresp(ctx, linea, e.nombre, pos)) {
                    int pal = Locuciones.palabraTransferencia(linea, b);
                    agregar(t, vistos, linea, nom, tp + ". " + prepPor.get(pal));
                    agregar(t, vistos, linea, nom, tl + ". " + (pal == R.string.voz_palabra_conexion
                            ? ctx.getString(R.string.voz_camina_conexion, Locuciones.nombreConexion(ctx, b, e.nombre))
                            : ctx.getString(R.string.voz_baja_realiza, ctx.getString(pal))));
                }
            } else {
                java.util.TreeSet<Integer> bases = Locuciones.basesCorresp(ctx, linea, e.nombre, pos);
                String tf = Locuciones.transferenciaTexto(ctx, linea, bases);
                if (!tf.isEmpty()) {
                    String px = ctx.getString(Locuciones.vozTxt(ctx, R.string.voz_prox_base, R.string.voz_prox_base_ximena, linea), nom) + tf;
                    agregar(t, vistos, linea, nom, px);
                    for (int b : bases)   // una variante por cada palabra real de la estación
                        agregar(t, vistos, linea, nom, px + ". " + prepPor.get(Locuciones.palabraTransferencia(linea, b)));
                    String lg = ctx.getString(Locuciones.vozTxt(ctx, R.string.voz_lleg_base, R.string.voz_lleg_base_ximena, linea), nom) + tf;
                    agregar(t, vistos, linea, nom, lg);
                    agregar(t, vistos, linea, nom, lg + ". " + ult);
                    for (int pal : palabras)
                        agregar(t, vistos, linea, nom, lg + ". " + ctx.getString(R.string.voz_baja_realiza, ctx.getString(pal)));
                    // "conexión" (Metrobús↔Edomex): una variante por cada línea de conexión real de la
                    // estación, con el texto EXACTO que usa RecorridoService.instruccionBajada() (nombra
                    // la estación+línea de destino, no el genérico de arriba).
                    for (int b : bases) {
                        if (Locuciones.palabraTransferencia(linea, b) != R.string.voz_palabra_conexion) continue;
                        agregar(t, vistos, linea, nom, lg + ". " + ctx.getString(R.string.voz_camina_conexion,
                                Locuciones.nombreConexion(ctx, b, e.nombre)));
                    }
                }
            }
        }
        return t;
    }

    /** Agrega (estacion, texto) a la lista si ese PAR no se había visto (dedup -- ver su comentario
     *  en textosLinea()). */
    private static void agregar(List<Fragmento> t, Set<String> vistos, int linea, String estacion, String texto) {
        if (vistos.add(estacion + "\u0000" + texto)) t.add(Fragmento.legacy(texto, linea, estacion));
    }

    /** Fragmentos GLOBALES que no dependen de la línea: conectores fijos, las 3 variantes de
     *  preparación de transferencia (transbordo/correspondencia/conexión -- también deterministas,
     *  mismo criterio que CONECTORES_FIJOS) y el catálogo de "N estaciones". Se piden UNA sola vez
     *  por voz real distinta en el lote (ver descargarVarias()), sin importar cuántas líneas se
     *  estén bajando -- carpeta voz/<voz>/_generales/ (ver Fragmento.rutaRelativa()).
     *
     *  OJO: queda fuera a propósito el fragmento "resto" (servicio+rosa) de
     *  RecorridoService.avisoAbordajeFragmentos() -- depende de servicioNombre()/esRosa(), lógica de
     *  viaje real que no vive aquí; reproducirla a mano arriesgaría que el texto no coincida byte a
     *  byte con lo que arma RecorridoService en vivo, dejando ese fragmento predescargado inútil. Cae
     *  al TTS en vivo la primera vez, igual que hoy. */
    private static List<Fragmento> fragmentosComunes(Context ctx) {
        List<Fragmento> f = new ArrayList<>();
        for (int id : CONECTORES_FIJOS) f.add(Fragmento.comun(ctx.getString(id)));
        for (int pal : new int[]{R.string.voz_palabra_transbordo, R.string.voz_palabra_correspondencia, R.string.voz_palabra_conexion})
            f.add(Fragmento.comun(ctx.getString(R.string.voz_prep_transferencia, ctx.getString(pal))));
        for (int n = 1; n <= MAX_N_ESTACIONES; n++) f.add(Fragmento.comun(ctx.getString(R.string.voz_n_estaciones, n)));
        return f;
    }

    /** Nombre (ya "habla-ready", ver Locuciones.nom()) de cada estación de la línea, como Fragmento
     *  ESTACION -- va en la carpeta de su estación en ESTA línea; si ya está en otra, se copia (ver
     *  CacheVoz.existente()). */
    private static List<Fragmento> fragmentosEstacionLinea(Context ctx, int linea) {
        List<Fragmento> f = new ArrayList<>();
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return f;
        LinkedHashSet<String> vistos = new LinkedHashSet<>();
        for (Estacion e : l.estaciones) {
            if (e.soloMapa) continue;
            String nom = Locuciones.nom(e.nombre);
            if (nom != null && !nom.isEmpty() && vistos.add(nom)) f.add(Fragmento.estacion(nom));
        }
        return f;
    }

    /** Descarga los audios de VARIAS líneas con la voz indicada, en segundo plano: generales en
     *  voz/<voz>/_generales/ y los de cada estación en su carpeta de sistema/línea (ver
     *  Fragmento.rutaRelativa()). Nada que ya esté en el teléfono se vuelve a pedir, y una frase
     *  repetida entre líneas se descarga una sola vez (ver Item.copias). */
    public static void descargarVarias(Context ctx, List<Integer> lineas, String voz, Progreso cb) {
        final Context app = ctx.getApplicationContext();
        cancelar = false;
        EXEC.execute(() -> {
            try {
                // Falla RÁPIDO si la red activa no tiene internet real (Wi-Fi sin servicio, portal
                // cautivo, avión, etc.), en vez de intentar las centenas de audios uno por uno.
                if (!Red.hayInternetReal(app)) {
                    MAIN.post(() -> { if (cb != null) cb.error(app.getString(R.string.audios_sin_red)); });
                    return;
                }
                // Cada frase con su archivo destino (la voz REAL por línea, ver vozReal()). Lo que ya está
                // en el teléfono (también en otra carpeta/línea, ver CacheVoz.existente()) cuenta como hecho.
                // La MISMA frase en varias carpetas (p. ej. el nombre "Indios Verdes" en L1 y en L7) se
                // pide UNA vez y se copia a las demás.
                java.util.Map<String, Item> porTexto = new java.util.LinkedHashMap<>();
                List<File> todos = new ArrayList<>();
                Set<String> rutas = new java.util.HashSet<>();
                int ok = 0;
                for (int ln : lineas) {
                    String v = vozReal(app, voz, ln);
                    List<Fragmento> frags = new ArrayList<>(textosLinea(app, ln));
                    frags.addAll(fragmentosEstacionLinea(app, ln));
                    frags.addAll(fragmentosComunes(app));
                    for (Fragmento frag : frags) {
                        File out = CacheVoz.archivo(app, v, frag, ln);
                        if (!rutas.add(out.getPath())) continue;   // generales: una sola vez por voz
                        todos.add(out);
                        if (CacheVoz.existente(app, v, frag, ln) != null) { ok++; continue; }
                        Item it = porTexto.get(v + "\u0000" + frag.texto);
                        if (it == null) porTexto.put(v + "\u0000" + frag.texto, new Item(frag.texto, v, out));
                        else it.copias.add(out);
                    }
                }
                List<Item> faltan = new ArrayList<>(porTexto.values());
                int total = todos.size();
                final int totalF = total;
                final int[] hechos = {ok};
                MAIN.post(() -> { if (cb != null) cb.avance(hechos[0], totalF); });

                // 1) Paquetes .zip del EC2 (POST /api/tts/paquete): pocas peticiones en vez de una por
                //    frase. Si el servidor aún no tiene ese endpoint, cae al modo de una por una (abajo).
                boolean sinPaquete = false;
                java.util.Map<String, List<Item>> porVoz = new java.util.LinkedHashMap<>();
                for (Item it : faltan) {
                    List<Item> l = porVoz.get(it.voz);
                    if (l == null) { l = new ArrayList<>(); porVoz.put(it.voz, l); }
                    l.add(it);
                }
                List<Item> resto = new ArrayList<>();
                for (java.util.Map.Entry<String, List<Item>> e : porVoz.entrySet()) {
                    List<Item> cola = new ArrayList<>(e.getValue());
                    while (!cola.isEmpty() && !cancelar && !sinPaquete) {
                        List<Item> lote = new ArrayList<>(cola.subList(0, Math.min(LOTE_PAQUETE, cola.size())));
                        List<Item> pendientes;
                        try {
                            pendientes = descargarPaquete(e.getKey(), lote, n -> {
                                hechos[0] += n;
                                MAIN.post(() -> { if (cb != null) cb.avance(hechos[0], totalF); });
                            });
                        } catch (PaqueteNoDisponible x) {
                            sinPaquete = true;
                            break;
                        } catch (Exception x) {
                            MAIN.post(() -> { if (cb != null) cb.error(app.getString(R.string.audios_sin_red)); });
                            return;
                        }
                        cola.subList(0, lote.size()).clear();
                        // Las que el servidor no alcanzó a sintetizar vuelven a la cola; si ninguna del lote
                        // avanzó (todas fallaron), se dejan para el modo de una por una.
                        if (pendientes.size() == lote.size()) { resto.addAll(pendientes); continue; }
                        cola.addAll(0, pendientes);
                    }
                    if (sinPaquete) resto.addAll(cola);
                }
                if (sinPaquete) {   // servidor sin /api/tts/paquete: todo lo que falte, de a una frase
                    resto.clear();
                    for (Item it : faltan) if (!CacheVoz.valido(it.out)) resto.add(it);
                }

                // 2) De a una (respaldo): lo que el paquete no pudo dar.
                int fallosSeguidos = 0;
                for (Item it : resto) {
                    if (cancelar) break;
                    int r;
                    try { r = descargarUno(it); } catch (Exception sinRed) { r = UNO_SIN_RED; }
                    if (r == UNO_OK) {
                        fallosSeguidos = 0;
                        hechos[0] += it.repartir();
                        MAIN.post(() -> { if (cb != null) cb.avance(hechos[0], totalF); });
                    } else if (r == UNO_ERROR_SERVIDOR) {
                        // El servidor SÍ respondió (p. ej. 502 porque Fish/Polly no pudo generar esa frase):
                        // hay internet, solo esa frase falta. Antes contaba como "sin red" y a los 6
                        // seguidos cancelaba todo con "Sin conexión a internet real".
                        fallosSeguidos = 0;
                    } else if (++fallosSeguidos >= FALLOS_SEGUIDOS_ABORTAR) {
                        MAIN.post(() -> { if (cb != null) cb.error(app.getString(R.string.audios_sin_red)); });
                        return;
                    }
                }
                // Avisos en pedazos: las frases completas viejas (una por estación y variante) ya no se
                // usan; se borran de las carpetas de estación de las líneas recién descargadas.
                if (!cancelar) {
                    Set<String> vigentes = new java.util.HashSet<>();
                    for (File f : todos) vigentes.add(f.getPath());
                    for (int ln : lineas)
                        if (Locuciones.avisosEnFragmentos(app, ln))
                            limpiarFrasesViejas(app, vozReal(app, voz, ln), ln, vigentes);
                }
                ok = 0;
                for (File f : todos) if (CacheVoz.valido(f)) ok++;
                final int okF = ok, totF = totalF;
                MAIN.post(() -> { if (cb != null) cb.fin(okF, totF); });
            } catch (Throwable t) {   // un error aquí (hilo de fondo) cerraría la app: se avisa como falla
                Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "DescargaVoz.descargarVarias", String.valueOf(t));
                MAIN.post(() -> { if (cb != null) cb.error(app.getString(R.string.audios_sin_red)); });
            }
        });
    }

    /** Borra de voz/<voz>/<sistema>/<línea>/<estación>/ los mp3 que ya no forman parte de la descarga
     *  (las frases completas de terminal/correspondencia de antes de partirlas en pedazos). */
    private static void limpiarFrasesViejas(Context app, String voz, int linea, Set<String> vigentes) {
        try {
            File dirLinea = new File(CacheVoz.raiz(app), voz + "/" + Fragmento.carpetaLinea(linea));
            File[] estaciones = dirLinea.listFiles();
            if (estaciones == null) return;
            for (File est : estaciones) {
                File[] fs = est.isDirectory() ? est.listFiles() : null;
                if (fs == null) continue;
                for (File f : fs)
                    if (f.getName().endsWith(".mp3") && !vigentes.contains(f.getPath())) //noinspection ResultOfMethodCallIgnored
                        f.delete();
            }
        } catch (Throwable ignore) {}
    }

    /** Una frase por descargar: texto, voz REAL, archivo destino y las otras carpetas que llevan la
     *  misma frase (se copian al terminar, sin volver a descargarla). */
    private static final class Item {
        final String texto, voz;
        final File out;
        final List<File> copias = new ArrayList<>();
        Item(String texto, String voz, File out) { this.texto = texto; this.voz = voz; this.out = out; }

        /** Copia el audio ya descargado a las demás carpetas; devuelve cuántos archivos quedaron. */
        int repartir() {
            int n = 1;
            for (File c : copias) {
                try { CacheVoz.copiar(out, c); n++; } catch (java.io.IOException ignore) {}
            }
            return n;
        }
    }

    /** La voz REAL de una línea: `vozElegida` es la PREFERENCIA del usuario ("Mia" o "Ximena"), pero
     *  cae a "Mia" para cualquier línea cuyo sistema no tenga el switch de Ximena activo (ver
     *  Modos.vozXimenaPermitida()) -- así "descargar todas" puede pedir Ximena una sola vez y que
     *  cada línea respete su propio switch, en vez de forzar Ximena (de pago) donde no se activó. */
    private static String vozReal(Context ctx, String vozElegida, int linea) {
        return "Ximena".equals(vozElegida) && Modos.vozXimenaPermitida(ctx, linea) ? "Ximena" : "Mia";
    }

    /** Frases por petición de paquete (el servidor acepta hasta 600). */
    private static final int LOTE_PAQUETE = 300;
    private static final String URL_PAQUETE = "https://geomb.duckdns.org/api/tts/paquete";

    /** El servidor todavía no tiene POST /api/tts/paquete (404/405): usar el modo de una por una. */
    private static final class PaqueteNoDisponible extends Exception {}

    private interface Avance { void mas(int n); }

    /**
     * Pide al EC2 un .zip con los audios de {@code lote} (misma caché permanente que /api/tts: lo que
     * ya existe sale sin volver a sintetizarse) y escribe cada mp3 en su archivo. El zip trae
     * "NNNN.mp3" (NNNN = índice en el lote) y "manifest.json" con los índices pendientes (el servidor
     * no alcanzó a sintetizarlos en esta petición). Devuelve los Items que siguen faltando.
     */
    private static List<Item> descargarPaquete(String voz, List<Item> lote, Avance avance) throws Exception {
        org.json.JSONArray textos = new org.json.JSONArray();
        for (Item it : lote) textos.put(it.texto);
        org.json.JSONObject cuerpo = new org.json.JSONObject().put("voz", voz).put("textos", textos);
        byte[] datos = cuerpo.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL(URL_PAQUETE).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(60000);   // el servidor puede tardar ~20 s sintetizando lo que falte
        c.setDoOutput(true);
        c.setRequestMethod("POST");
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
        c.setRequestProperty("Accept", "application/zip");
        boolean[] escrito = new boolean[lote.size()];
        boolean[] rechazado = new boolean[lote.size()];
        try {
            try (java.io.OutputStream os = c.getOutputStream()) { os.write(datos); }
            int code = c.getResponseCode();
            if (code == 404 || code == 405) throw new PaqueteNoDisponible();
            // Otro error del servidor (hay internet, pero el paquete falló): se sigue de a una frase
            // en vez de cancelar con "sin conexión".
            if (code / 100 != 2) throw new PaqueteNoDisponible();
            try (java.util.zip.ZipInputStream zin = new java.util.zip.ZipInputStream(
                    new java.io.BufferedInputStream(c.getInputStream()))) {
                java.util.zip.ZipEntry e;
                byte[] buf = new byte[8192];
                while ((e = zin.getNextEntry()) != null) {
                    String n = e.getName();
                    if ("manifest.json".equals(n)) {   // "fallidos": el motor (Fish/Polly) rechazó esas frases
                        java.io.ByteArrayOutputStream mb = new java.io.ByteArrayOutputStream();
                        int r;
                        while ((r = zin.read(buf)) > 0) mb.write(buf, 0, r);
                        try {
                            org.json.JSONArray fa = new org.json.JSONObject(mb.toString("UTF-8")).optJSONArray("fallidos");
                            if (fa != null) for (int k = 0; k < fa.length(); k++) {
                                int ix = fa.optInt(k, -1);
                                if (ix >= 0 && ix < lote.size()) rechazado[ix] = true;
                            }
                        } catch (org.json.JSONException ignore) {}
                        continue;
                    }
                    if (!n.matches("\\d{4,}\\.mp3")) continue;
                    int idx;
                    try { idx = Integer.parseInt(n.substring(0, n.length() - 4)); }
                    catch (NumberFormatException ex) { continue; }
                    if (idx < 0 || idx >= lote.size()) continue;
                    File out = lote.get(idx).out;
                    File tmp = new File(out.getPath() + ".tmp");
                    try (FileOutputStream fo = new FileOutputStream(tmp)) {
                        int r;
                        while ((r = zin.read(buf)) > 0) fo.write(buf, 0, r);
                    }
                    if (tmp.length() > 0 && tmp.renameTo(out)) {
                        escrito[idx] = true;
                        avance.mas(lote.get(idx).repartir());
                    } else {
                        tmp.delete();
                    }
                }
            }
        } finally {
            c.disconnect();
        }
        // Las que el servidor dijo que su motor RECHAZÓ (p. ej. Fish sin saldo) no se vuelven a pedir en esta
        // descarga: reintentarlas solo alargaba todo y terminaba en "sin conexión". Quedan contadas como
        // faltantes en el aviso final y se piden de nuevo la próxima vez que se descargue.
        List<Item> faltan = new ArrayList<>();
        for (int i = 0; i < lote.size(); i++) if (!escrito[i] && !rechazado[i]) faltan.add(lote.get(i));
        return faltan;
    }

    static final int UNO_OK = 1, UNO_ERROR_SERVIDOR = 0, UNO_SIN_RED = -1;

    /** Baja UNA frase con GET /api/tts (respaldo del paquete): {@link #UNO_OK} si quedó el archivo,
     *  {@link #UNO_ERROR_SERVIDOR} si el servidor respondió con error, {@link #UNO_SIN_RED} si se cortó
     *  la red a media descarga. Lanza IOException si ni siquiera hubo conexión. */
    private static int descargarUno(Item it) throws java.io.IOException {
        File out = it.out;
        if (CacheVoz.valido(out)) return UNO_OK;   // ya cacheado
        URL url = new URL("https://geomb.duckdns.org/api/tts?voz=" + it.voz + "&texto="
                + android.net.Uri.encode(it.texto));
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "audio/mpeg");
        try {
            if (c.getResponseCode() / 100 != 2) return UNO_ERROR_SERVIDOR;
            long esperado = c.getContentLength();
            File tmp = new File(out.getPath() + ".tmp");
            try (InputStream in = c.getInputStream(); FileOutputStream fo = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            } catch (java.io.IOException e) { tmp.delete(); throw e; }
            // Incompleto (la red se cortó): no se guarda, se vuelve a pedir.
            if (tmp.length() == 0 || (esperado > 0 && tmp.length() != esperado) || !tmp.renameTo(out)) { tmp.delete(); return UNO_SIN_RED; }
            return UNO_OK;
        } finally {
            c.disconnect();
        }
    }

    /** Borra TODOS los audios descargados (toda la carpeta voz/). Devuelve cuántos archivos borró. */
    public static int borrarTodo(Context ctx) {
        VozPcm.borrar(ctx);   // y sus WAV de reproducción
        return CacheVoz.borrarTodo(ctx);
    }
}
