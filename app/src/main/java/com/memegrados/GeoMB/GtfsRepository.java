package com.memegrados.GeoMB;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.JsonReader;

import com.google.android.gms.maps.model.LatLng;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Carga las redes (Metrobús desde assets/lineas.json, Mexibús desde mexibus.json) generadas del GTFS.
 *
 * <p>Rendimiento:
 * <ul>
 *   <li><b>Sin bloqueo de lectores.</b> Cada red se construye como lista INMUTABLE en 2º plano y se
 *       publica de golpe en una referencia {@code volatile}; los lectores solo leen esa referencia,
 *       así el hilo principal nunca se queda esperando un {@code synchronized} de 6 s.</li>
 *   <li><b>Sin memory churn.</b> El parseo es en STREAMING ({@link JsonReader}): no se carga el JSON
 *       completo a un {@code String}/árbol en memoria, sino que se instancian los objetos uno por uno.</li>
 * </ul>
 */
// ============================================================
// CLASE    : GtfsRepository
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Carga y GUARDA en memoria las redes de líneas: Metrobús (assets/
// lineas.json) y Mexibús (mexibus.json), generadas del GTFS. Es la
// "fuente de la verdad" de las líneas/estaciones para todo lo demás.
//
// DOS TRUCOS DE RENDIMIENTO (importantes):
//   1. SIN BLOQUEO de lectores: cada red se arma como lista INMUTABLE en
//      segundo plano y se publica de golpe en una referencia 'volatile'.
//      Los lectores solo leen esa referencia → el hilo principal nunca se
//      queda esperando (nada de 'synchronized' de varios segundos).
//   2. STREAMING (JsonReader): no carga el JSON completo a memoria; va
//      creando los objetos uno por uno (menos consumo de RAM).
//
// La capa Mexibús solo entra en 'ruteables' si el ajuste "Mostrar Mexibús"
// está activo. Clase de UTILIDAD (final + constructor privado + static).
// ============================================================
public final class GtfsRepository {

    private GtfsRepository() {}

    // Referencias "en la sombra": null hasta que la carga en 2º plano publica la lista inmutable.
    private static volatile List<Linea> lineas;             // Metrobús
    private static volatile List<Linea> mexibus;            // Mexibús
    private static volatile List<Linea> ruteables;          // Metrobús (+ Mexibús/Mexicable según sus capas)
    private static volatile boolean ruteablesConMxb;
    private static volatile boolean ruteablesConMxc;
    private static volatile Map<Integer, Linea> ruteablesParches;   // snapshot de 'parches' usado al armar 'ruteables'
    private static volatile Map<String, List<LatLng>> sublineas;
    /** Líneas cuyas estaciones se centran entre sus dos carriles (sublineas "L<n>-ida"/"L<n>-vuelta"). */
    private static final int[] LINEAS_CENTRADAS = {5};
    // Desvíos/servicios de apoyo TEMPORALES (admin /admin/trazos del backend, vía RutasTemporales):
    // numero -> Linea completa que lo reemplaza mientras esté vigente. El backend ya manda solo los
    // vigentes, así que cada refresco de RutasTemporales REEMPLAZA este mapa entero (no se acumula).
    private static volatile Map<Integer, Linea> parches = Collections.emptyMap();

    // Un único candado SOLO para la construcción (no para las lecturas ya publicadas).
    private static final Object lock = new Object();
    private static final ExecutorService IO = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(() -> {
            try {
                // Prioridad BACKGROUND: la precarga al arrancar la app (ver precargar()) no debe competir
                // por CPU con el arranque de la UI (mapa, splash); mejor que tarde un poco más a que se
                // sienta la app lenta justo al abrir.
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                r.run();
            } catch (Throwable error) {   // un error en este hilo cerraría la app
                android.util.Log.w("GeoMB", "GtfsRepository: fallo en segundo plano", error);
            }
        }, "gtfs-io");
        t.setDaemon(true);
        return t;
    });
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // ---------------------------------------------------------------- getters sin bloqueo

    public static List<Linea> getLineas(Context c) {
        // PATRÓN "rebuscado" de concurrencia: DOUBLE-CHECKED LOCKING con 'volatile'.
        // Muchas pantallas piden las líneas a la vez; queremos que la LECTURA sea sin
        // candado (rápida) pero que la CONSTRUCCIÓN ocurra UNA sola vez. El truco:
        //   1) leer la referencia 'volatile' sin bloquear; si ya está lista, devolverla;
        //   2) si es null, entrar al 'synchronized' y VOLVER a checar (otro hilo pudo
        //      construirla mientras esperábamos el candado).
        // 'volatile' garantiza que, cuando un hilo publica la lista, los demás la vean
        // COMPLETA (no a medio construir). Así el hilo principal casi nunca se bloquea.
        List<Linea> l = lineas;                 // lectura lock-free de la referencia ya publicada
        if (l != null) return l;
        synchronized (lock) {                   // solo la PRIMERA carga entra aquí
            if (lineas == null) lineas = cargarLineas(c.getApplicationContext());
            return lineas;
        }
    }

    public static List<Linea> getMexibus(Context c) {
        List<Linea> m = mexibus;
        if (m != null) return m;
        synchronized (lock) {
            if (mexibus == null) mexibus = cargarArchivo(c.getApplicationContext(), "mexibus.json", true);
            return mexibus;
        }
    }

    /**
     * Líneas ruteables por el planificador: Metrobús siempre, y además Mexibús/Mexicable según sus
     * respectivos ajustes ("Mostrar Mexibús"/"Mostrar Mexicable"), cada uno independiente. Se
     * recalcula si alguno cambia; por lo demás devuelve la referencia cacheada.
     */
    public static List<Linea> getRuteables(Context c) {
        boolean mxb = Modos.mostrarMexibus(c);
        boolean mxc = Modos.mostrarMexicable(c);
        Map<Integer, Linea> p = parches;
        List<Linea> r = ruteables;
        if (r != null && ruteablesConMxb == mxb && ruteablesConMxc == mxc && ruteablesParches == p) return r;
        List<Linea> base = getLineas(c);
        List<Linea> t = new ArrayList<>(base);
        if (mxb || mxc) {
            for (Linea l : getMexibus(c)) {
                int sis = Sistemas.sistemaDe(l.numero);
                if ((sis == Sistemas.MEXIBUS && mxb) || (sis == Sistemas.MEXICABLE && mxc)) t.add(l);
            }
        }
        if (!p.isEmpty()) {
            // Un parche reemplaza POR COMPLETO la línea/ramal 'numero' (exista ya o sea nueva),
            // SIEMPRE -- sin importar "Mostrar Mexibús/Mexicable": es un aviso de servicio real
            // vigente, no una capa de mapa que el usuario pueda apagar. Único punto donde se arma
            // el grafo ruteable, así que Planificador ve "más/otras líneas" y ya, sin tocarlo.
            java.util.Iterator<Linea> it = t.iterator();
            while (it.hasNext()) if (p.containsKey(it.next().numero)) it.remove();
            t.addAll(p.values());
        }
        List<Linea> ro = Collections.unmodifiableList(t);
        ruteables = ro; ruteablesConMxb = mxb; ruteablesConMxc = mxc; ruteablesParches = p;
        return ro;
    }

    public static Linea porNumero(Context c, int numero) {
        for (Linea l : getRuteables(c)) if (l.numero == numero) return l;
        return null;
    }

    /** Reemplaza por completo el conjunto de parches de ruta temporales vigentes (ver {@link
     *  #parches}). Lo llama {@code RutasTemporales.refrescar()} tras descargar /data/rutas_temporales.json. */
    public static void aplicarParches(Map<Integer, Linea> nuevos) {
        parches = (nuevos == null || nuevos.isEmpty())
                ? Collections.emptyMap() : Collections.unmodifiableMap(new HashMap<>(nuevos));
    }

    public static List<LatLng> sublinea(Context c, String clave) {
        Map<String, List<LatLng>> s = sublineas;
        if (s == null) {
            synchronized (lock) {
                if (sublineas == null) sublineas = cargarSublineas(c.getApplicationContext());
                s = sublineas;
            }
        }
        return s.get(clave);
    }

    /**
     * Precarga TODO (Metrobús, Mexibús, sublíneas) en un hilo de E/S y avisa en el hilo PRINCIPAL
     * cuando ya está en memoria, sin bloquear la UI. La pantalla del mapa la usa antes de dibujar,
     * de modo que dibujarRed() ya encuentre las listas cacheadas (getLineas() es instantáneo).
     * GeoMBApplication también la llama al arrancar la app, para que el primer "Trazar" del
     * Planificador no cargue todo en frío (antes eso hacía que el primer toque del botón pareciera
     * no responder, cuando en realidad estaba parseando lineas.json/mexibus.json por primera vez).
     * Cualquier falla aquí se registra y se descarta -- es solo una optimización especulativa, así
     * que un error jamás debe tumbar la app; getLineas()/getMexibus() se volverán a intentar solas
     * la próxima vez que alguien las pida.
     */
    public static void precargar(Context c, Runnable onReady) {
        final Context app = c.getApplicationContext();
        if (lineas != null && mexibus != null && sublineas != null) {
            if (onReady != null) MAIN.post(onReady);
            return;
        }
        IO.execute(() -> {
            try {
                getLineas(app); getMexibus(app);
                if (sublineas == null) synchronized (lock) { if (sublineas == null) sublineas = cargarSublineas(app); }
            } catch (Throwable t) {
                Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "GtfsRepository.precargar", String.valueOf(t));
            } finally {
                if (onReady != null) MAIN.post(onReady);
            }
        });
    }

    // ---------------------------------------------------------------- parseo en streaming

    private static JsonReader reader(Context ctx, String asset) throws IOException {
        return new JsonReader(new InputStreamReader(ctx.getAssets().open(asset), StandardCharsets.UTF_8));
    }

    /** Mueve al punto medio entre los dos carriles las estaciones de los tramos separados por sentido
     *  (ver {@link CentradoSentidos}) y guarda cuánto se movió cada una. */
    private static void centrarEntreSentidos(Context ctx, Map<Integer, List<Estacion>> ofic) {
        if (ofic == null) return;
        try {
            Map<String, List<LatLng>> sub = sublineas;
            if (sub == null) sublineas = sub = cargarSublineas(ctx);
            Map<String, Float> extra = new HashMap<>();
            for (int n : LINEAS_CENTRADAS) {
                List<Estacion> est = ofic.get(n);
                if (est == null) continue;
                CentradoSentidos.Resultado r =
                        CentradoSentidos.centrar(est, sub.get("L" + n + "-ida"), sub.get("L" + n + "-vuelta"));
                ofic.put(n, r.estaciones);
                for (Map.Entry<String, Float> e : r.extraM.entrySet()) extra.put(n + "|" + e.getKey(), e.getValue());
            }
            CentradoSentidos.registrarCobertura(extra);
        } catch (RuntimeException e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.centrarEntreSentidos", String.valueOf(e));
        }
    }

    /** lineas.json → {"lineas":[{numero,nombre,color,estaciones:[{n,lat,lon}],ruta:[[lat,lon]]}]}. */
    private static List<Linea> cargarLineas(Context ctx) {
        List<Linea> res = new ArrayList<>();
        Map<Integer, List<Estacion>> ofic = leerEstaciones(ctx);   // estaciones oficiales (opcional)
        centrarEntreSentidos(ctx, ofic);
        try (JsonReader jr = reader(ctx, "lineas.json")) {
            jr.beginObject();
            while (jr.hasNext()) {
                if (!"lineas".equals(jr.nextName())) { jr.skipValue(); continue; }
                jr.beginArray();
                while (jr.hasNext()) res.add(parseLinea(jr, ofic, false));
                jr.endArray();
            }
            jr.endObject();
            cargarSegmentos(ctx, res);
        } catch (Exception e) {
            // lineas.json es obligatorio y va empaquetado en el APK: una falla aquí es un bug real
            // (JSON corrupto/malformado), no una condición esperada -- sí vale la pena registrarla.
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.cargarLineas", String.valueOf(e));
        }
        return Collections.unmodifiableList(res);
    }

    /** Red básica {"lineas":[{numero,nombre,color,estaciones:[{n,lat,lon,icono}],ruta}]} (p. ej. Mexibús). */
    private static List<Linea> cargarArchivo(Context ctx, String archivo, boolean conIcono) {
        List<Linea> res = new ArrayList<>();
        try (JsonReader jr = reader(ctx, archivo)) {
            jr.beginObject();
            while (jr.hasNext()) {
                if (!"lineas".equals(jr.nextName())) { jr.skipValue(); continue; }
                jr.beginArray();
                while (jr.hasNext()) res.add(parseLinea(jr, null, conIcono));
                jr.endArray();
            }
            jr.endObject();
        } catch (Exception e) {
            // archivo (p. ej. mexibus.json) también es obligatorio y va en el APK -- mismo caso.
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.cargarArchivo:" + archivo, String.valueOf(e));
        }
        return Collections.unmodifiableList(res);
    }

    private static Linea parseLinea(JsonReader jr, Map<Integer, List<Estacion>> ofic, boolean conIcono) throws IOException {
        int numero = 0; String nombre = "", color = "";
        List<Estacion> est = new ArrayList<>();
        List<LatLng> ruta = new ArrayList<>();
        List<LatLng> rutaVuelta = null;
        List<Linea.Retorno> retornos = null;
        jr.beginObject();
        while (jr.hasNext()) {
            switch (jr.nextName()) {
                case "numero":       numero = jr.nextInt(); break;
                case "nombre":       nombre = jr.nextString(); break;
                case "color":        color = jr.nextString(); break;
                case "estaciones":   est = parseEstaciones(jr, conIcono); break;
                case "ruta":         ruta = parseRuta(jr); break;
                case "ruta_vuelta":  rutaVuelta = parseRuta(jr); break;   // opcional, ver Linea.rutaVuelta
                case "retornos":     retornos = parseRetornos(jr); break; // opcional, ver Linea.retornos
                default:             jr.skipValue();
            }
        }
        jr.endObject();
        if (ofic != null && ofic.containsKey(numero)) est = ofic.get(numero);
        Linea l = new Linea(numero, nombre, color, est, ruta);
        if (rutaVuelta != null && rutaVuelta.size() >= 2) l.rutaVuelta = rutaVuelta;
        if (retornos != null && !retornos.isEmpty()) l.retornos = retornos;
        return l;
    }

    /** "retornos": [{"servicio": "Express 3", "parada": "Rayito de Sol", "ruta": [[lat, lon], ...]}, ...] */
    private static List<Linea.Retorno> parseRetornos(JsonReader jr) throws IOException {
        List<Linea.Retorno> res = new ArrayList<>();
        jr.beginArray();
        while (jr.hasNext()) {
            String servicio = null, parada = null;
            List<LatLng> ruta = null;
            jr.beginObject();
            while (jr.hasNext()) {
                switch (jr.nextName()) {
                    case "servicio":
                        if (jr.peek() == android.util.JsonToken.NULL) { jr.nextNull(); } else servicio = jr.nextString();
                        break;
                    case "parada":   parada = jr.nextString(); break;
                    case "ruta":     ruta = parseRuta(jr); break;
                    default:         jr.skipValue();
                }
            }
            jr.endObject();
            if (ruta != null && ruta.size() >= 2) res.add(new Linea.Retorno(servicio, parada, ruta));
        }
        jr.endArray();
        return res;
    }

    private static List<Estacion> parseEstaciones(JsonReader jr, boolean conIcono) throws IOException {
        List<Estacion> l = new ArrayList<>();
        jr.beginArray();
        while (jr.hasNext()) {
            String n = ""; double lat = 0, lon = 0; String icono = "";
            jr.beginObject();
            while (jr.hasNext()) {
                switch (jr.nextName()) {
                    case "n":     n = jr.nextString(); break;
                    case "lat":   lat = jr.nextDouble(); break;
                    case "lon":   lon = jr.nextDouble(); break;
                    case "icono": icono = jr.nextString(); break;
                    default:      jr.skipValue();
                }
            }
            jr.endObject();
            l.add(conIcono ? new Estacion(n, lat, lon, icono) : new Estacion(n, lat, lon));
        }
        jr.endArray();
        return l;
    }

    /** Array de pares [lat,lon] → List<LatLng>. */
    private static List<LatLng> parseRuta(JsonReader jr) throws IOException {
        List<LatLng> l = new ArrayList<>();
        jr.beginArray();
        while (jr.hasNext()) {
            jr.beginArray();
            double lat = jr.nextDouble(), lon = jr.nextDouble();
            while (jr.hasNext()) jr.skipValue();   // tolera columnas extra
            jr.endArray();
            l.add(new LatLng(lat, lon));
        }
        jr.endArray();
        return l;
    }

    /** sublineas.json → [{"clave":"L7-sur","ruta":[[lat,lon],...]}, ...]. */
    private static Map<String, List<LatLng>> cargarSublineas(Context ctx) {
        Map<String, List<LatLng>> m = new HashMap<>();
        try (JsonReader jr = reader(ctx, "sublineas.json")) {
            jr.beginArray();
            while (jr.hasNext()) {
                String clave = null; List<LatLng> ruta = null;
                jr.beginObject();
                while (jr.hasNext()) {
                    String k = jr.nextName();
                    if ("clave".equals(k)) clave = jr.nextString();
                    else if ("ruta".equals(k)) ruta = parseRuta(jr);
                    else jr.skipValue();
                }
                jr.endObject();
                if (clave != null && ruta != null && ruta.size() >= 2) m.put(clave, ruta);
            }
            jr.endArray();
        } catch (java.io.FileNotFoundException e) {
            /* sin sublineas.json: mixtos por estaciones (recto) */
        } catch (IOException | NumberFormatException | IllegalStateException e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.cargarSublineas", String.valueOf(e));
        }
        return m;
    }

    /** estaciones.json (opcional) → {"lineas":[{numero,estaciones:[{n,lat,lon,icono,soloMapa}]}]}. */
    private static Map<Integer, List<Estacion>> leerEstaciones(Context ctx) {
        try (JsonReader jr = reader(ctx, "estaciones.json")) {
            Map<Integer, List<Estacion>> mapa = new HashMap<>();
            jr.beginObject();
            while (jr.hasNext()) {
                if (!"lineas".equals(jr.nextName())) { jr.skipValue(); continue; }
                jr.beginArray();
                while (jr.hasNext()) {
                    int numero = 0; List<Estacion> est = new ArrayList<>();
                    jr.beginObject();
                    while (jr.hasNext()) {
                        String k = jr.nextName();
                        if ("numero".equals(k)) numero = jr.nextInt();
                        else if ("estaciones".equals(k)) {
                            jr.beginArray();
                            while (jr.hasNext()) {
                                String n = ""; double lat = 0, lon = 0; String ic = ""; boolean solo = false;
                                jr.beginObject();
                                while (jr.hasNext()) {
                                    switch (jr.nextName()) {
                                        case "n":        n = jr.nextString(); break;
                                        case "lat":      lat = jr.nextDouble(); break;
                                        case "lon":      lon = jr.nextDouble(); break;
                                        case "icono":    ic = jr.nextString(); break;
                                        case "soloMapa": solo = jr.nextBoolean(); break;
                                        default:         jr.skipValue();
                                    }
                                }
                                jr.endObject();
                                est.add(new Estacion(n, lat, lon, ic, solo));
                            }
                            jr.endArray();
                        } else jr.skipValue();
                    }
                    jr.endObject();
                    mapa.put(numero, est);
                }
                jr.endArray();
            }
            jr.endObject();
            return mapa;
        } catch (java.io.FileNotFoundException e) {
            return null;   // sin archivo: se usan las de lineas.json
        } catch (IOException | NumberFormatException | IllegalStateException e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.leerEstaciones", String.valueOf(e));
            return null;
        }
    }

    /**
     * segmentos.json (opcional) → [{"numero":1,"segmentos":[[[lat,lon],...],...]}, ...].
     * Cada tramo de "segmentos" es normalmente un array plano de puntos (formato de siempre). Un
     * tramo puede venir en cambio como objeto {"ida":[[lat,lon],...],"vuelta":[[lat,lon],...]}
     * cuando el camino real NO es el mismo invertido en ambos sentidos (p. ej. un retorno/lazo
     * vial de un solo sentido): la geometría de "ida" se trata igual que siempre (se agrega a
     * Linea.segmentos, para el mapa general), y la de "vuelta" se guarda aparte en
     * Linea.segmentosVuelta bajo el mismo índice, para que Planificador.segmentoEntre() la use en
     * vez de invertir la de ida. Un tramo sin variante de "vuelta" (la inmensa mayoría) no cambia
     * de comportamiento.
     */
    private static void cargarSegmentos(Context ctx, List<Linea> lineas) {
        try (JsonReader jr = reader(ctx, "segmentos.json")) {
            jr.beginArray();
            while (jr.hasNext()) {
                int numero = 0;
                List<List<LatLng>> segs = new ArrayList<>();
                Map<Integer, List<LatLng>> segsVuelta = null;
                jr.beginObject();
                while (jr.hasNext()) {
                    String k = jr.nextName();
                    if ("numero".equals(k)) numero = jr.nextInt();
                    else if ("segmentos".equals(k)) {
                        jr.beginArray();
                        while (jr.hasNext()) {
                            if (jr.peek() == android.util.JsonToken.BEGIN_OBJECT) {
                                List<LatLng> ida = null, vuelta = null;
                                jr.beginObject();
                                while (jr.hasNext()) {
                                    String kk = jr.nextName();
                                    if ("ida".equals(kk)) ida = parseRuta(jr);
                                    else if ("vuelta".equals(kk)) vuelta = parseRuta(jr);
                                    else jr.skipValue();
                                }
                                jr.endObject();
                                if (ida != null && ida.size() >= 2) {
                                    segs.add(ida);
                                    if (vuelta != null && vuelta.size() >= 2) {
                                        if (segsVuelta == null) segsVuelta = new HashMap<>();
                                        segsVuelta.put(segs.size() - 1, vuelta);
                                    }
                                }
                            } else {
                                List<LatLng> pts = parseRuta(jr);
                                if (pts.size() >= 2) segs.add(pts);
                            }
                        }
                        jr.endArray();
                    } else jr.skipValue();
                }
                jr.endObject();
                if (!segs.isEmpty()) {
                    for (Linea x : lineas) if (x.numero == numero) {
                        x.segmentos = segs;
                        x.segmentosVuelta = segsVuelta;
                        break;
                    }
                }
            }
            jr.endArray();
        } catch (java.io.FileNotFoundException e) {
            /* sin segmentos.json: trazado simple (linea.ruta) */
        } catch (IOException | NumberFormatException | IllegalStateException e) {
            Telemetria.registrarError(ctx, Telemetria.ERR_EXCEPCION, "GtfsRepository.cargarSegmentos", String.valueOf(e));
        }
    }
}
