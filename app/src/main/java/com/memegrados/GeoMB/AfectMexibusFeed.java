package com.memegrados.GeoMB;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;

import androidx.core.app.NotificationCompat;

import org.json.JSONArray;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.Normalizer;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * RESPALDO LOCAL de afectaciones Mexibús. Es el port a Java del parser del backend
 * (mexibus_afectaciones.py): lee los MISMOS feeds RSS.app (X / Facebook de Mexibús Informa /
 * SITRAMYTEM / Mexicable), interpreta cada publicación (línea, estado, lugar, info, circuito) y:
 *   · NOTIFICA las publicaciones nuevas (una sola vez por post) con el ícono y la etiqueta de la línea;
 *   · alimenta el PANEL de estado del servicio ({@link Manifestaciones#setMexibus}) y el bloqueo de ruteo.
 *
 * Se invoca desde {@link ManifestacionesService} SOLO cuando el backend (EC2) está caído
 * (afectaciones_mexibus.json obsoleto o inalcanzable): cuando el EC2 vive, él manda los push
 * (Metrobús + Mexibús) y este respaldo no corre, para no duplicar.
 */
// ============================================================
// CLASE    : AfectMexibusFeed
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// RESPALDO LOCAL de afectaciones de Mexibús: lee directo los mismos feeds
// RSS de SITRAMYTEM, interpreta las publicaciones (port a Java del parser de
// mexibus_afectaciones.py del backend), NOTIFICA y alimenta el PANEL de
// estado (Manifestaciones.setMexibus) + el bloqueo de ruteo.
//
// CUÁNDO CORRE: se invoca desde ManifestacionesService SOLO cuando el
// backend (EC2) está caído (afectaciones_mexibus.json obsoleto o
// inalcanzable). Cuando el EC2 vive, él manda los push (Metrobús + Mexibús)
// y este respaldo NO corre, para no duplicar avisos.
// ============================================================
public final class AfectMexibusFeed {

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();

    /** Un feed RSS.app con la línea Mexibús que asume por defecto (0 = ninguna, hay que detectarla
     *  del texto como siempre). El feed de "Mexibús L1 (avisos)" es una cuenta DEDICADA a esa línea:
     *  sus posts puntuales de estación (bloqueos, tránsito lento, circuitos, "tránsito cordial",
     *  "reanudamos servicio") casi nunca dicen "Mexibús"/"L1" en el texto porque el contexto ya lo da
     *  la cuenta misma -- confirmado comparando contra el feed real: sin este default, parsePost()
     *  descartaba la MAYORÍA de sus posts por no encontrar ninguna línea mencionada. */
    private static final class Feed {
        final String url; final int lineaDefecto;
        Feed(String url, int lineaDefecto) { this.url = url; this.lineaDefecto = lineaDefecto; }
    }

    /** Mismos feeds RSS.app que consume el backend (RSS_URL). */
    private static final Feed[] FEEDS = {
            new Feed("https://rss.app/feeds/iUt5KovKRZWOtnS2.xml", 0),     // Dirección del Sistema Transporte Masivo y Teleférico (Facebook, "Mexibús Informa")
            new Feed("https://rss.app/feeds/E8j2JvAwn87r9bfG.xml", 0),     // Mexicable (X)
            new Feed("https://rss.app/feeds/NWYsjr0gZzQMjU38.xml", 101),   // Mexibús L1 (avisos)
    };

    private static final long MAX_POST_AGE_MS = 90L * 60 * 1000;    // MAX_POST_AGE_MIN = 90
    private static final long ESTADO_TTL_MS   = 720L * 60 * 1000;   // MXB_ESTADO_TTL   = 720 (12 h)
    private static final String CANAL_AVISO   = "manifestaciones_avisos";   // = ManifestacionesService.CANAL_AVISO
    private static final int    ID_BASE       = 4510;              // = MensajesService.ID_BASE (misma tarjeta que el push)
    private static final String PREF          = "geomb";
    private static final String KEY_VISTOS    = "mxb_local_posts"; // dedup por publicación (id|linea)

    private AfectMexibusFeed() {}

    /** Corre el respaldo en segundo plano: fetch RSS → parse → notifica lo nuevo + actualiza el panel. */
    public static void procesar(Context ctx) {
        final Context app = ctx.getApplicationContext();
        EXEC.execute(() -> {
            try { procesarSync(app); }
            catch (Exception e) { Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "AfectMexibusFeed.procesar", String.valueOf(e)); }
        });
    }

    private static void procesarSync(Context app) {
        List<Post> posts = fetchFeeds();
        if (posts.isEmpty()) return;
        long ahora = System.currentTimeMillis();

        // --- Notificar publicaciones NUEVAS (dedup por post + línea, como el backend) ---
        Set<String> idsActuales = new HashSet<>();
        for (Post p : posts) idsActuales.add(p.id);
        Set<String> vistos = cargarVistos(app);
        boolean notifOn = Modos.notifAfectaciones(app);
        NotificationManager nm = app.getSystemService(NotificationManager.class);

        // Orden ascendente por fecha: se avisan del más viejo al más nuevo.
        posts.sort((a, b) -> Long.compare(a.timeMs, b.timeMs));
        for (Post post : posts) {
            if (ahora - post.timeMs > MAX_POST_AGE_MS) continue;
            for (Afect a : parsePost(post.message, post.lineaDefecto)) {
                String k = post.id + "|" + a.linea;
                if (vistos.contains(k)) continue;      // este post ya se procesó
                vistos.add(k);
                if (!notifOn || nm == null) continue;
                if (!Modos.notifLinea(app, a.linea)) continue;   // línea silenciada por el usuario
                emitir(app, nm, a);
            }
        }
        // Poda: conserva solo claves de posts aún presentes (no crece sin límite).
        Set<String> podado = new HashSet<>();
        for (String k : vistos) {
            int bar = k.indexOf('|');
            String id = bar > 0 ? k.substring(0, bar) : k;
            if (idsActuales.contains(id)) podado.add(k);
        }
        guardarVistos(app, podado);

        // --- Alimentar el PANEL + bloqueo de ruteo (estado vigente por línea) ---
        actualizarPanel(app, posts, ahora);
    }

    // ------------------------------------------------------------------ notificación
    private static void emitir(Context app, NotificationManager nm, Afect a) {
        String label = etiquetaLinea(app, a.linea);
        StringBuilder texto = new StringBuilder();
        if (!label.isEmpty()) texto.append(label);
        if (!a.lugar.isEmpty()) texto.append(texto.length() > 0 ? " · " : "").append(a.lugar);
        if (!a.info.isEmpty()) texto.append(texto.length() > 0 ? "\n" : "").append(a.info);
        String cuerpo = texto.toString();
        String titulo = a.estado.isEmpty() ? app.getString(R.string.manifest_generico) : a.estado;

        int id = ID_BASE + (((a.linea + "|" + a.lugar).hashCode() & 0x7fffffff) % 100000);
        NotificationCompat.Builder b = new NotificationCompat.Builder(app, CANAL_AVISO)
                .setSmallIcon(R.drawable.ic_bus)
                .setContentTitle(titulo)
                .setContentText(cuerpo.replace('\n', ' '))
                .setStyle(new NotificationCompat.BigTextStyle().bigText(cuerpo))
                .setAutoCancel(true)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setContentIntent(DestinoNotif.afectacion(app, a.linea))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);
        Linea l = GtfsRepository.porNumero(app, a.linea);
        int color = l != null ? l.color : 0xFFD40D0D;
        b.setColor(color);
        Bitmap logo = Tipografia.bitmapLineaLogo(app, a.linea, color);
        if (logo != null) b.setLargeIcon(logo);
        nm.notify(id, b.build());
    }

    /** Etiqueta como en MensajesService: "Línea N" (Metrobús), "Mexibús L2"/"L2A", "Mexicable L1". */
    private static String etiquetaLinea(Context c, int n) {
        if (n <= 0) return "";
        if (n < 100) return c.getString(R.string.manifest_linea_fmt, String.valueOf(n));
        if (n < 200) return "Mexibús L" + Planificador.etiquetaLineaCortaPub(n);
        return "Mexicable L" + (n - 200);
    }

    // ------------------------------------------------------------------ panel + bloqueo
    private static void actualizarPanel(Context app, List<Post> posts, long ahora) {
        // Situación vigente por línea: el post MÁS RECIENTE (dentro del TTL) manda.
        posts.sort((a, b) -> Long.compare(b.timeMs, a.timeMs));   // descendente
        LinkedHashMap<Integer, Afect> reciente = new LinkedHashMap<>();
        LinkedHashMap<Integer, Afect> informativo = new LinkedHashMap<>();
        for (Post post : posts) {
            for (Afect a : parsePost(post.message, post.lineaDefecto)) {
                // Horario extendido/especial: informativo, va aparte (no tapa una afectación real
                // de la línea) y vale hasta 12 h, porque la extensión corre pasada la medianoche.
                if (esInformativo(a.estado)) {
                    if (ahora - post.timeMs <= INFORMATIVO_TTL_MS && !informativo.containsKey(a.linea))
                        informativo.put(a.linea, a);
                    continue;
                }
                if (ahora - post.timeMs > ESTADO_TTL_MS) continue;
                if (!reciente.containsKey(a.linea)) reciente.put(a.linea, a);
            }
        }
        List<Manifestaciones.Afectacion> lista = new ArrayList<>();
        for (Afect a : informativo.values())
            lista.add(new Manifestaciones.Afectacion("", a.linea, a.lugar, a.estado, "", a.info,
                    false, Manifestaciones.C_ESTADO));
        Set<String> bloq = new HashSet<>();
        Set<Integer> expresBloq = new HashSet<>();
        for (Afect a : reciente.values()) {
            if (a.estado.toLowerCase(Locale.ROOT).contains("restablec")) continue;   // ya reanudada
            lista.add(new Manifestaciones.Afectacion("", a.linea, a.lugar, a.estado, "", a.info,
                    false, Manifestaciones.C_ESTADO));
            Linea l = GtfsRepository.porNumero(app, a.linea);
            if (l != null) AfectacionesMexibus.bloqueoLineaLocal(l, a.estado, a.circuito, a.lugar, bloq);
            // "Exprés no disponible" (ver E_SIN_EXPRES): no bloquea estaciones (ordinario sigue
            // corriendo), pero el planificador no debe ofrecer/usar el exprés de esa base mientras
            // siga vigente -- ver Servicios.disponibles() y MapFragment.trazarResueltoRuta().
            if ("Exprés no disponible".equals(a.estado) && a.linea >= 101 && a.linea <= 104) expresBloq.add(a.linea);
        }
        Manifestaciones.setMexibus(lista);
        Manifestaciones.setMexibusBloqueadas(bloq);
        Manifestaciones.setMexibusExpresBloqueado(expresBloq);
    }

    // ------------------------------------------------------------------ dedup persistente
    private static Set<String> cargarVistos(Context c) {
        Set<String> s = new HashSet<>();
        try {
            String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY_VISTOS, "");
            if (!raw.isEmpty()) {
                JSONArray arr = new JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) s.add(arr.optString(i));
            }
        } catch (org.json.JSONException e) {
            Telemetria.registrarError(c, Telemetria.ERR_EXCEPCION, "AfectMexibusFeed.cargarVistos", String.valueOf(e));
        }
        return s;
    }

    private static void guardarVistos(Context c, Set<String> s) {
        JSONArray arr = new JSONArray();
        for (String k : s) arr.put(k);
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString(KEY_VISTOS, arr.toString()).apply();
    }

    // ==================================================================== PARSER (port de Python)

    /** Afectación parseada de un post. */
    static final class Afect {
        final int linea; final String estado, lugar, info; final List<String[]> circuito;
        Afect(int linea, String estado, String lugar, String info, List<String[]> circuito) {
            this.linea = linea; this.estado = estado; this.lugar = lugar;
            this.info = info; this.circuito = circuito;
        }
    }

    // _LW = "línea" y variantes + "L"
    private static final String LW = "(?:linea|linia|lnea|line|l)";

    /** _pat(n): "L n"/"mexibus l n" con límite de palabra; ramal exige "na" pegado (1a, no "1 a"). */
    private static String pat(int n, boolean ramal) {
        String suf = ramal ? "a\\b" : "\\b";
        return "(?:mexibus\\s*" + LW + "\\s*" + n + suf + "|\\b" + LW + "\\s*" + n + suf + ")";
    }

    // Alias exclusivo de L1A (ninguna estación de la troncal L1 se llama así): si aparece junto con
    // una mención genérica de "línea 1" (p. ej. el hashtag #MexibusLinea1 en un post que sí es de la
    // AIFA), es la MISMA afectación de la ramal, no una aparte de la troncal — ver el remove(101) abajo.
    private static final Pattern P_AIFA =
            Pattern.compile("aifa|afia|aeropuerto|felipe angeles|terminal de pasajeros");

    // Códigos de la app: Mexibús 101-104, ramales 111-113, Mexicable 201-202. Orden: ramales/alias ANTES.
    private static final int[]     COD = new int[11];
    private static final Pattern[] RX  = new Pattern[11];
    static {
        int i = 0;
        RX[i] = P_AIFA;                                                                       COD[i++] = 111;
        RX[i] = Pattern.compile(pat(1, true));                                                COD[i++] = 111;
        RX[i] = Pattern.compile("servicio\\s*electric\\w*|servicioelectric\\w*");             COD[i++] = 112;
        RX[i] = Pattern.compile(pat(2, true));                                                COD[i++] = 112;
        RX[i] = Pattern.compile(pat(3, true));                                                COD[i++] = 113;
        RX[i] = Pattern.compile("mexicable\\s*" + LW + "\\s*1|linea roja");                   COD[i++] = 201;
        RX[i] = Pattern.compile("mexicable\\s*" + LW + "\\s*2");                              COD[i++] = 202;
        RX[i] = Pattern.compile(pat(1, false));                                               COD[i++] = 101;
        RX[i] = Pattern.compile(pat(2, false));                                               COD[i++] = 102;
        RX[i] = Pattern.compile(pat(3, false));                                               COD[i++] = 103;
        RX[i] = Pattern.compile(pat(4, false));                                               COD[i++] = 104;
    }
    private static final Pattern P_SERVELEC = Pattern.compile("servicio\\s*electric|servicioelectric");
    private static final Pattern P_GUARD = Pattern.compile(
            "mexibus|mexicable|aifa|afia|servicio electrico|servicioelectrico");

    private static Map<Integer, Boolean> lineasEnTexto(String tn) {
        LinkedHashMap<Integer, Boolean> enc = new LinkedHashMap<>();
        for (int i = 0; i < RX.length; i++)
            if (RX[i].matcher(tn).find() && !enc.containsKey(COD[i])) enc.put(COD[i], Boolean.TRUE);
        // "Servicio Eléctrico" = L2A: su "#MexibusLinea2" es solo la troncal → deja L2A, quita L2.
        if (P_SERVELEC.matcher(tn).find() && enc.containsKey(112)) enc.remove(102);
        // AIFA/Terminal de Pasajeros = L1A: su "#MexibusLinea1" es solo la troncal → deja L1A, quita L1
        // (evita que, p. ej., "Loma Bonita" -que es una estación exclusiva de L1A- salga también en L1).
        if (P_AIFA.matcher(tn).find() && enc.containsKey(111)) enc.remove(101);
        // "#Mexicable L1" es Mexicable, no Mexibús L1: sin "mexibus" en el texto se quita la troncal
        // de Mexibús del mismo número (igual que el servidor).
        if (!tn.contains("mexibus")) {
            if (enc.containsKey(201)) enc.remove(101);
            if (enc.containsKey(202)) enc.remove(102);
        }
        return enc;
    }

    // Palabras de incidente: un post que solo cae en "Afectación en el servicio" y no trae ninguna es
    // promoción/aviso informativo (aniversario, Santa en una estación…), no afectación (igual que el servidor).
    private static final Pattern P_INCIDENTE = Pattern.compile(
            "bloque|accident|manifest|percance|falla|cierre|cerrad|obra|trabajo|inundac|encharc|charco"
            + "|choque|incend|mantenimiento|evento|arbol|ruta alterna|desvi|lluvia|marcha|caravana"
            + "|contingencia|interrump|afectac|obstru|invade|descompu|averi|horario");

    // "se libera el paso de nuestras unidades" (feed de L1, avisos puntuales de estación): mismo
    // significado que "restablec"/"reanud" pero sin ninguna de esas raíces.
    private static final Pattern E_REST = Pattern.compile(
            "restablec|reanud|normaliz|opera con normalidad|libera\\s+el\\s+paso");
    // "tránsito cordial"/"tráfico cordial" (feed de L1): la estación avisa que NO hay ningún problema
    // -- caso real confirmado: ese feed, al ser una cuenta dedicada a L1, reporta el estado de CADA
    // estación aunque esté normal; sin este filtro se clasificaba como "Afectación en el servicio"
    // genérica no habiendo afectación alguna. Se revisa ANTES que todo lo demás (no hay nada que avisar).
    private static final Pattern E_NORMAL = Pattern.compile(
            "transito cordial|trafico cordial|sin incidentes|circulacion normal");
    // "circuito" suelto SÍ es la frase operativa real ("la línea realiza un circuito [recorrido
    // parcial]"), pero también aparece como parte del nombre de una vialidad ("Circuito Exterior
    // Mexiquense") en avisos que no reportan ningún problema con la línea -- caso real confirmado:
    // un post de apoyo gratuito por incendio del Metro mencionaba esa vialidad y se clasificaba como
    // "Servicio parcial" sin que hubiera afectación alguna. Se excluye esa frase específica.
    private static final Pattern E_CIRC = Pattern.compile(
            "realiza circuito|se realiza circuito|\\bcircuitos?\\b(?!\\s+exterior\\s+mexiquense)");
    // "dejando sin servicio a la estación X" SÍ contiene "sin servicio", pero es un cierre puntual de
    // esa estación (p. ej. contraflujo por manifestación), no de la línea entera -- caso real
    // confirmado: Mexibús L3, contraflujo en Palacio Municipal, bloqueaba toda la troncal en vez de
    // solo esa estación. Se revisa ANTES de E_SUSP para que la frase puntual gane.
    private static final Pattern E_CERR_PUNTUAL = Pattern.compile("sin servicio a (la|las) estacion");
    // Solo se suspende el EXPRÉS de esa base (ordinario sigue) -- caso real confirmado: Mexibús L4,
    // "debido a la demanda de usuarios, solo se brinda servicio ordinario". Esta frase NO contiene
    // "sin servicio"/"suspend" como tales, pero "sin servicio exprés" sí los contendría -- se revisa
    // ANTES de E_SUSP para que esta frase puntual (solo el exprés) gane y no bloquee la línea entera.
    private static final Pattern E_SIN_EXPRES = Pattern.compile(
            "solo\\s+se\\s+(brinda|presta|da|ofrece|opera)\\s+(el\\s+)?servicio\\s+ordinario"
            + "|solo\\s+servicio\\s+ordinario"
            + "|sin\\s+servicio\\s+expr[ée]s"
            + "|expr[ée]s\\s+(no\\s+disponible|suspendid\\w*)");
    private static final Pattern E_SUSP = Pattern.compile("suspend|sin servicio|cierre total|se cierra");
    // Avisos de EXTENSIÓN de servicio / horario especial (fin de año, conciertos, partidos): no son
    // afectaciones. Estado informativo (no bloquea nada en el ruteo). Se revisa PRIMERO: antes
    // "el cierre de estaciones será a la 01:30" caía en E_SUSP y cerraba la línea entera.
    // Misma regla que el servidor (mexibus_afectaciones._EXTENSION).
    private static final Pattern E_EXTENSION = Pattern.compile(
            "horario\\s+extendido|servicio\\s+extendido|extension\\s+(?:del?\\s+)?(?:horario|servicio)"
            + "|(?:se\\s+)?(?:extiende|extendera|extenderemos|extendemos|amplia|ampliara|ampliamos|ampliaremos)"
            + "\\s+(?:el\\s+|su\\s+|nuestro\\s+)?(?:horario|servicio)"
            + "|ampliacion\\s+(?:del?\\s+)?horario|horario\\s+ampliado|servicio\\s+ampliado");
    private static final Pattern E_HORARIO_ESP = Pattern.compile("horario\\s+especial");
    private static final Pattern E_HORARIO_RED = Pattern.compile(
            "horario\\s+reducido|(?:reduce|reducimos|reduciremos)\\s+(?:el\\s+|su\\s+|nuestro\\s+)?horario");
    // "Te compartimos los horarios de servicio…" (los horarios vienen en la imagen del post):
    // solo si no hubo ningún incidente (se revisa al final de estadoDe).
    private static final Pattern E_HORARIOS_SERV = Pattern.compile(
            "horarios?\\s+de\\s+servicio|conoce\\s+(?:los|el)\\s+horarios?");
    private static final Pattern E_MODIF = Pattern.compile(
            "(?:tendra|tendran|habra|presentara|presentaran)\\s+modificacion"
            + "|modificaciones\\s+(?:en\\s+el\\s+servicio|al\\s+servicio|por\\s+eventos?)|servicio\\s+modificado");
    private static final int[] LINEAS_MEXIBUS = {101, 102, 103, 104, 111, 112, 113};
    private static final int[] LINEAS_MEXICABLE = {201, 202};
    private static final Pattern E_RETR = Pattern.compile("retras|avance lento|servicio lento|marcha lenta|demora|\\blento\\b");
    private static final Pattern E_PASO = Pattern.compile("omite acople|pasa de largo|sin parada|no se detiene");
    private static final Pattern E_CERR = Pattern.compile("estacion(es)? cerrad|cerrad");

    private static final long INFORMATIVO_TTL_MS = 12L * 3600_000L;

    /** Estados que solo informan (extensión de horario): nunca bloquean ni tapan una afectación. */
    static boolean esInformativo(String estado) {
        return "Horario extendido".equals(estado) || "Horario especial".equals(estado)
                || "Horario reducido".equals(estado) || "Modificaciones programadas".equals(estado);
    }

    private static String estadoDe(String tn) {
        if (E_EXTENSION.matcher(tn).find()) return "Horario extendido";
        if (E_HORARIO_RED.matcher(tn).find()) return "Horario reducido";
        if (E_HORARIO_ESP.matcher(tn).find()) return "Horario especial";
        if (E_REST.matcher(tn).find()) return "Servicio restablecido";
        if (E_CIRC.matcher(tn).find()) return "Servicio parcial";
        if (E_CERR_PUNTUAL.matcher(tn).find()) return "Estación cerrada";
        if (E_SIN_EXPRES.matcher(tn).find()) return "Exprés no disponible";
        if (E_SUSP.matcher(tn).find()) return "Sin servicio";
        if (E_RETR.matcher(tn).find()) return "Retraso en el servicio";
        if (E_PASO.matcher(tn).find()) return "Paso de largo";
        if (E_CERR.matcher(tn).find()) return "Estación cerrada";
        if (E_MODIF.matcher(tn).find()) return "Modificaciones programadas";
        if (E_HORARIOS_SERV.matcher(tn).find()) return "Horario especial";
        return "Afectación en el servicio";
    }

    private static final Pattern[] L_RX = {
            Pattern.compile("a la altura de ([A-Za-zÁÉÍÓÚÑáéíóúñ0-9][\\wáéíóúñ.\\- ]{2,35})"),
            Pattern.compile("zona de ([A-ZÁÉÍÓÚÑ][\\wáéíóúñ.\\- ]{2,35})"),
            Pattern.compile("estaci[oó]n(?:es)? ([A-ZÁÉÍÓÚÑ][\\wáéíóúñ.\\- ]{2,35})"),
    };

    private static String lugarDe(String texto) {
        for (Pattern rx : L_RX) {
            Matcher m = rx.matcher(texto);
            if (m.find()) return m.group(1).split("[,.;\\n]", 2)[0].trim();
        }
        return "";
    }

    private static final Pattern I_HASH = Pattern.compile("#\\w+");
    private static final Pattern I_WARN = Pattern.compile("[⚠️]");
    private static final Pattern I_RUIDO = Pattern.compile("(?i)tome sus precauciones|ver menos|ver mas");
    private static final Pattern I_SP = Pattern.compile("[ \\t]+");
    private static final Pattern I_NL = Pattern.compile("\\s*\\n\\s*");
    private static final Pattern I_CONJ = Pattern.compile("(?i)^(y|e)\\s+");

    private static String infoDe(String texto) {
        String t = I_HASH.matcher(texto).replaceAll("");
        t = I_WARN.matcher(t).replaceAll("");
        t = I_RUIDO.matcher(t).replaceAll("");
        t = I_SP.matcher(t).replaceAll(" ");
        t = I_NL.matcher(t.trim()).replaceAll(" · ");   // multilínea → " · "
        t = stripChars(t, " ·,.-");
        t = I_CONJ.matcher(t).replaceAll("");
        return stripChars(t, " ·,.-");
    }

    private static final Pattern SEG = Pattern.compile(
            "^([A-Za-zÁÉÍÓÚÑáéíóúñ0-9.\\s]{3,32}?)\\s+-\\s+([A-Za-zÁÉÍÓÚÑáéíóúñ0-9.\\s]{3,32}?)$");

    // Quita cualquier emoji/símbolo/viñeta al INICIO de la línea (🚆, 👉, etc.): los posts reales de
    // circuito los usan para marcar cada tramo ("🚆UMB - Revolución"), y sin esto SEG nunca matcheaba
    // -- ^[A-Za-z...] no admite un emoji como primer carácter, así que el tramo se perdía entero y la
    // línea quedaba SIN bloquear nada (caso real confirmado: Mexibús L4, lluvia, circuito norte/sur).
    private static final Pattern PREFIJO_NO_TEXTO = Pattern.compile("^[^A-Za-zÁÉÍÓÚÑáéíóúñ0-9]+");

    private static List<String[]> segmentosCircuito(String texto) {
        List<String[]> segs = new ArrayList<>();
        if (!norm(texto).contains("circuito")) return segs;
        for (String ln0 : texto.split("\n")) {
            String ln = stripChars(ln0, " .");
            if (ln.isEmpty() || ln.startsWith("#") || ln.toLowerCase(Locale.ROOT).contains("circuito")) continue;
            ln = PREFIJO_NO_TEXTO.matcher(ln).replaceFirst("");
            Matcher m = SEG.matcher(ln);
            if (m.matches()) segs.add(new String[]{m.group(1).trim(), m.group(2).trim()});
        }
        return segs;
    }

    /** Interpreta un post → afectaciones (una por línea detectada). */
    static List<Afect> parsePost(String texto, int lineaDefecto) {
        List<Afect> out = new ArrayList<>();
        if (texto == null) return out;
        String tn = norm(texto);
        if (E_NORMAL.matcher(tn).find()) return out;   // "tránsito cordial": nada que avisar
        // Feeds de una sola línea (lineaDefecto != 0, ver Feed): sus posts puntuales casi nunca dicen
        // "Mexibús"/el número de línea -- el contexto ya lo da la cuenta misma. Sin lineaDefecto, un
        // post así se descartaría por completo (ni P_GUARD ni lineasEnTexto encontrarían nada).
        if (!P_GUARD.matcher(tn).find() && lineaDefecto == 0) return out;
        Map<Integer, Boolean> lineas = lineasEnTexto(tn);
        String estado = estadoDe(tn);
        if (lineas.isEmpty() && esInformativo(estado)) {
            // Aviso general de horario ("#Mexicable y #Mexibús", o la cuenta de Mexicable sin decir
            // línea): todas las líneas del sistema (misma regla que el servidor).
            lineas = new LinkedHashMap<>();
            if (tn.contains("mexibus")) for (int c : LINEAS_MEXIBUS) lineas.put(c, Boolean.TRUE);
            if (tn.contains("mexicable") || (lineaDefecto > 200 && lineaDefecto < 300))
                for (int c : LINEAS_MEXICABLE) lineas.put(c, Boolean.TRUE);
        }
        if (lineas.isEmpty()) {
            if (lineaDefecto == 0) return out;
            lineas = new LinkedHashMap<>();
            lineas.put(lineaDefecto, Boolean.TRUE);
        }
        if ("Afectación en el servicio".equals(estado) && !P_INCIDENTE.matcher(tn).find()) return out;
        String lugar = lugarDe(texto);
        String info = infoDe(texto);
        List<String[]> circ = segmentosCircuito(texto);
        for (Integer cod : lineas.keySet())
            out.add(new Afect(cod, estado, lugar, info, circ));
        return out;
    }

    // ------------------------------------------------------------------ utilidades de texto
    /** Normaliza: sin acentos, minúsculas, espacios colapsados (equiv. a _norm de Python). */
    private static String norm(String s) {
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}+", "");
        n = n.toLowerCase(Locale.ROOT);
        return n.replaceAll("\\s+", " ").trim();
    }

    /** Quita del inicio y final cualquier carácter contenido en {@code chars}. */
    private static String stripChars(String s, String chars) {
        int a = 0, b = s.length();
        while (a < b && chars.indexOf(s.charAt(a)) >= 0) a++;
        while (b > a && chars.indexOf(s.charAt(b - 1)) >= 0) b--;
        return s.substring(a, b);
    }

    // ==================================================================== FETCH RSS
    static final class Post {
        final String id, message; final long timeMs; final int lineaDefecto;
        Post(String id, String message, long timeMs, int lineaDefecto) {
            this.id = id; this.message = message; this.timeMs = timeMs; this.lineaDefecto = lineaDefecto;
        }
    }

    private static final Pattern BR = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern HTML = Pattern.compile("<[^>]+>");
    private static final Pattern PIE = Pattern.compile("(?is)—\\s*Mexib[uú]s Informa.*");

    private static List<Post> fetchFeeds() {
        List<Post> out = new ArrayList<>();
        for (Feed feed : FEEDS) {
            try {
                byte[] data = httpGet(feed.url);
                if (data == null) continue;
                XmlPullParser xp = android.util.Xml.newPullParser();
                xp.setInput(new ByteArrayInputStream(data), null);
                boolean inItem = false;
                String title = "", desc = "", guid = "", link = "", pub = "";
                int ev = xp.getEventType();
                while (ev != XmlPullParser.END_DOCUMENT) {
                    if (ev == XmlPullParser.START_TAG) {
                        String nm = xp.getName();
                        if ("item".equalsIgnoreCase(nm)) {
                            inItem = true; title = desc = guid = link = pub = "";
                        } else if (inItem && nm != null) {
                            if ("title".equalsIgnoreCase(nm)) title = safeText(xp);
                            else if ("description".equalsIgnoreCase(nm)) desc = safeText(xp);
                            else if ("guid".equalsIgnoreCase(nm)) guid = safeText(xp);
                            else if ("link".equalsIgnoreCase(nm)) link = safeText(xp);
                            else if ("pubDate".equalsIgnoreCase(nm)) pub = safeText(xp);
                        }
                    } else if (ev == XmlPullParser.END_TAG && "item".equalsIgnoreCase(xp.getName())) {
                        inItem = false;
                        String d = BR.matcher(desc).replaceAll("\n");
                        d = HTML.matcher(d).replaceAll(" ");
                        d = PIE.matcher(d).replaceAll("");
                        String texto = d.trim().isEmpty() ? title.trim() : d.trim();
                        if (!texto.isEmpty()) {
                            String id = !guid.isEmpty() ? guid : (!link.isEmpty() ? link : title);
                            out.add(new Post(id, texto, parseFecha(pub), feed.lineaDefecto));
                        }
                    }
                    ev = xp.next();
                }
            } catch (Exception ignore) { /* feed caído: se ignora */ }
        }
        return out;
    }

    /** Texto de un elemento simple; deja el parser en su END_TAG. */
    private static String safeText(XmlPullParser xp) {
        try {
            String t = xp.nextText();
            return t != null ? t.trim() : "";
        } catch (Exception e) { return ""; }
    }

    private static final SimpleDateFormat RFC822 =
            new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH);

    private static long parseFecha(String pub) {
        if (pub == null || pub.trim().isEmpty()) return System.currentTimeMillis();
        try { Date d = RFC822.parse(pub.trim()); if (d != null) return d.getTime(); }
        catch (java.text.ParseException e) {
            android.util.Log.w("AfectMexibusFeed", "fecha no reconocida: " + pub, e);
        }
        return System.currentTimeMillis();
    }

    private static byte[] httpGet(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", "GeoMB/afect");
            c.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml");
            if (c.getResponseCode() / 100 != 2) return null;
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toByteArray();
        } catch (java.io.IOException e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
