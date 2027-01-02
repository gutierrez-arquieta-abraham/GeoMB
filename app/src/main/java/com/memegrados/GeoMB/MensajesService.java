package com.memegrados.GeoMB;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/**
 * Recibe notificaciones push (FCM). Según el campo "tipo" del data:
 *  - "afectacion": muestra la tarjeta de afectación (mismos campos que el monitoreo local).
 *  - "actualizacion": avisa que hay una nueva versión y abre la ficha de la tienda.
 *  - "unidad_cerca": una unidad guardada con alerta activa entró al radio configurado (ver
 *    push_metrobus.enviar_alerta_unidad_cerca en metrobus_app) -- a diferencia de los otros dos
 *    (difundidos por tema a todos los suscritos), este SIEMPRE llega dirigido a ESTE
 *    dispositivo en particular, por su token (ver AlertasBackend/onNewToken).
 * Con esto los avisos llegan como en WhatsApp (sin servicio en primer plano) cuando el
 * backend envíe el push; el envío lo hace el servidor (EC2), no el teléfono.
 */
// ============================================================
// CLASE    : MensajesService   (extends FirebaseMessagingService)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Recibe las notificaciones PUSH (FCM) que manda el servidor. Según el
// campo "tipo" del mensaje:
//   - "afectacion"    : muestra la tarjeta de afectación (mismos campos que
//                       el monitoreo local).
//   - "actualizacion" : avisa que hay nueva versión y abre la ficha de la tienda.
//
// Con esto los avisos llegan como en WhatsApp (sin necesidad de un servicio
// en primer plano) cuando el backend envía el push. El ENVÍO lo hace el
// servidor, no el teléfono; aquí solo se RECIBE y se muestra.
// ============================================================
public class MensajesService extends FirebaseMessagingService {

    private static final String CANAL = "avisos_push";
    private static final String CANAL_ACT = "actualizaciones";
    private static final String CANAL_AVISOS = "avisos_geomb";
    private static final int ID_AVISO_BASE = 4600;
    // Mismo ID de canal que SeguimientoService.CH_ALERTA ("alertas de cercanía") -- a propósito:
    // para el usuario es el MISMO concepto ("tu unidad está cerca"), solo que esta llega por FCM
    // en vez de calcularse localmente; así comparten el mismo control de Ajustes del sistema
    // (silenciar/importancia) en vez de duplicar un canal casi idéntico. No se puede referenciar
    // la constante privada de SeguimientoService desde aquí (y no se debe tocar ese archivo en
    // esta etapa), así que se repite el mismo literal -- si alguna vez cambia allá, cambiar aquí.
    private static final String CANAL_PROXIMIDAD = "alertas";
    private static final int ID_ACT = 4501;
    private static final int ID_BASE = 4510;
    private static final int ID_PROXIMIDAD_BASE = 4520;

    @Override
    public void onMessageReceived(RemoteMessage msg) {
        // Un payload inesperado del backend (campo faltante, formato distinto) no debe tumbar la
        // app con solo recibir un push -- eso está totalmente fuera del control del usuario.
        try {
            crearCanales();
            Map<String, String> d = msg.getData();
            String tipo = d.get("tipo");

            if ("actualizacion".equals(tipo)) {
                notificarActualizacion(d.get("titulo"), d.get("texto"), largo(d.get("version_code")));
                return;
            }
            if ("unidad_cerca".equals(tipo)) {
                notificarUnidadCerca(d);
                return;
            }
            if ("aviso_geomb".equals(tipo)) {
                notificarAvisoGeoMB(d);
                return;
            }
            // Por defecto: afectación al servicio.
            notificarAfectacion(d);
        } catch (Throwable t) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "MensajesService.onMessageReceived", String.valueOf(t));
        }
    }

    @Override
    public void onNewToken(String token) {
        // Para afectaciones/actualizaciones el backend sigue difundiendo por temas (no hace
        // falta este token para eso). Pero las alertas de proximidad de unidades guardadas SÍ
        // necesitan mandar a ESTE dispositivo en particular (ver AlertasBackend) -- cualquier
        // token nuevo (primera vez, rotación, reinstalación) se cachea y se registra en el
        // backend. No bloquea nada: AlertasBackend ya corre en su propio hilo.
        AlertasBackend.registrarToken(this, token);
    }

    /** Notificación de afectación: texto plano y limpio (tipografía del sistema) + logo de línea. */
    private void notificarAfectacion(Map<String, String> d) {
        if (!Modos.notifAfectaciones(this)) return;   // el usuario desactivó las afectaciones
        String estado = valor(d.get("estado"), getString(R.string.manifest_generico));
        String lugar = valor(d.get("lugar"), "");
        String info = valor(d.get("info"), "");
        int lineaNum = entero(d.get("linea"));
        if (lineaNum > 0 && !Modos.notifLinea(this, lineaNum)) return;   // control maestro: línea apagada

        // Dedup en el cliente: si ESTA misma afectación (línea|estado|lugar) ya se mostró, no repetir
        // (FCM puede reentregar el mismo push, o coincidir con el monitor local). El "restablecido"
        // sí se muestra y limpia las afectaciones previas de esa línea+lugar, para que si reaparece,
        // vuelva a avisar.
        String clave = lineaNum + "|" + estado.toLowerCase() + "|" + lugar.toLowerCase();
        boolean restablecido = estado.toLowerCase().contains("restablec");
        SharedPreferences prefs = getSharedPreferences("geomb", MODE_PRIVATE);
        Set<String> shown = new HashSet<>(prefs.getStringSet("push_shown", new HashSet<>()));
        if (!restablecido && shown.contains(clave)) return;   // ya se avisó: no saturar

        String lineaLabel = etiquetaLineaNotif(lineaNum);
        // Aviso general (todas las líneas de un sistema, p. ej. horarios de fin de año): un solo
        // push; la etiqueta nombra el/los sistemas en vez de una línea.
        String general = valor(d.get("general"), "");
        if (!general.isEmpty()) lineaLabel = etiquetaGeneral(general);
        final String imagen = Manifestaciones.Afectacion.imagenSegura(d.get("imagen"));

        // TEXTO PLANO + logo de línea (sin layout personalizado).
        StringBuilder texto = new StringBuilder();
        if (!lineaLabel.isEmpty()) texto.append(lineaLabel);
        if (!lugar.isEmpty()) texto.append(texto.length() > 0 ? " · " : "").append(lugar);
        if (!info.isEmpty()) texto.append(texto.length() > 0 ? "\n" : "").append(info);

        // ID por AFECTACIÓN (línea + estaciones), no por línea: así conviven varias afectaciones
        // de la misma línea y el "Servicio restablecido" (misma línea + estaciones) reemplaza
        // exactamente la suya en vez de tapar otra que siga activa.
        final int id = ID_BASE + (((lineaNum + "|" + lugar).hashCode() & 0x7fffffff) % 100000);

        // Actualiza el registro de lo ya mostrado (síncrono, antes de la traducción asíncrona).
        if (restablecido) {
            // Al restablecerse, olvida las afectaciones de esa línea+lugar (para que si vuelve, avise).
            String pre = lineaNum + "|", suf = "|" + lugar.toLowerCase();
            for (Iterator<String> it = shown.iterator(); it.hasNext(); ) {
                String c = it.next();
                if (c.startsWith(pre) && c.endsWith(suf)) it.remove();
            }
        } else {
            if (shown.size() > 300) shown.clear();   // tope de seguridad
            shown.add(clave);
        }
        prefs.edit().putStringSet("push_shown", shown).apply();

        // Contenido dinámico del backend (español): se traduce al idioma efectivo con el motor de
        // Google (ML Kit). Para es/náhuatl/no soportado queda en español. Al terminar, notifica.
        final String cuerpoEs = texto.toString();
        final int lineaFin = lineaNum;
        Traductor.traducirTexto(this, estado, tituloT ->
                Traductor.traducirTexto(this, cuerpoEs, cuerpoT -> {
                    if (imagen.isEmpty()) { emitirAfectacion(tituloT, cuerpoT, lineaFin, id, null); return; }
                    // La imagen (tabla de horarios) se baja de NUESTRO servidor en segundo plano.
                    new Thread(() -> emitirAfectacion(tituloT, cuerpoT, lineaFin, id,
                            ImagenAviso.cargarYa(imagen, 1080)), "notif-imagen").start();
                }));
    }

    /** "Mexibús", "Mexicable", "Mexibús y Mexicable", "Metrobús" según las líneas del aviso general. */
    private static String etiquetaGeneral(String lineasCsv) {
        boolean mb = false, mxb = false, mxc = false;
        for (String s : lineasCsv.split(",")) {
            int n = entero(s.trim());
            if (n >= 1 && n < 100) mb = true;
            else if (n >= 100 && n < 200) mxb = true;
            else if (n >= 200) mxc = true;
        }
        java.util.List<String> p = new java.util.ArrayList<>();
        if (mb) p.add("Metrobús");
        if (mxb) p.add("Mexibús");
        if (mxc) p.add("Mexicable");
        return android.text.TextUtils.join(" y ", p);
    }

    /** Arma y lanza la notificación de afectación con textos ya resueltos (traducidos o no).
     *  Corre en el callback ASÍNCRONO de Traductor.traducirTexto, fuera del try/catch de
     *  onMessageReceived, así que necesita su propia protección. */
    private void emitirAfectacion(String titulo, String cuerpo, int lineaNum, int id, Bitmap imagen) {
        try {
            NotificationCompat.Builder b = new NotificationCompat.Builder(this, CANAL)
                    .setSmallIcon(R.drawable.ic_bus)
                    .setContentTitle(titulo)
                    .setContentText(cuerpo.replace('\n', ' '))
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(cuerpo))
                    .setAutoCancel(true)
                    .setCategory(NotificationCompat.CATEGORY_STATUS)
                    .setContentIntent(DestinoNotif.afectacion(this, lineaNum))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT);
            if (imagen != null) {
                // Imagen grande (p. ej. la tabla de horarios): al expandir la notificación.
                b.setStyle(new NotificationCompat.BigPictureStyle().bigPicture(imagen)
                        .setSummaryText(cuerpo.replace('\n', ' ')));
            }
            if (lineaNum > 0) {
                Linea l = GtfsRepository.porNumero(this, lineaNum);
                int color = l != null ? l.color : 0xFFD40D0D;
                b.setColor(color);
                Bitmap logo = Tipografia.bitmapLineaLogo(this, lineaNum, color);   // ícono PROPIO de la línea
                if (logo != null) b.setLargeIcon(logo);
            }
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(id, b.build());
        } catch (Throwable t) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "MensajesService.emitirAfectacion", String.valueOf(t));
        }
    }

    /** Etiqueta de línea para la notificación: "Línea N" (Metrobús), "Mexibús L2"/"Mexibús L2A", "Mexicable L1". */
    private String etiquetaLineaNotif(int n) {
        if (n <= 0) return "";
        if (n < 100) return getString(R.string.manifest_linea_fmt, String.valueOf(n));
        if (n < 200) return "Mexibús L" + Planificador.etiquetaLineaCortaPub(n);
        return "Mexicable L" + (n - 200);
    }

    /** Aviso de que hay una actualización; al tocar abre la ficha en la tienda. */
    /** Aviso de GeoMB publicado en Instagram (avisos_instagram.py): notificación con la imagen
     *  grande y, al abrir la app, ventana emergente una sola vez (AvisosGeoMB). */
    private void notificarAvisoGeoMB(Map<String, String> d) {
        final String id = valor(d.get("id"), "");
        if (id.isEmpty() || AvisosGeoMB.visto(this, id)) return;
        AvisosGeoMB.guardarPendiente(this, d);
        final String tit = valor(d.get("titulo"), getString(R.string.aviso_geomb_titulo));
        final String cue = valor(d.get("texto"), "");
        final String imagen = Manifestaciones.Afectacion.imagenSegura(d.get("imagen"));
        final int nid = ID_AVISO_BASE + ((id.hashCode() & 0x7fffffff) % 1000);
        Traductor.traducirTexto(this, tit, titT ->
                Traductor.traducirTexto(this, cue, cueT -> new Thread(() -> {
                    try {
                        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CANAL_AVISOS)
                                .setSmallIcon(R.drawable.ic_bus)
                                .setContentTitle(titT)
                                .setContentText(cueT)
                                .setStyle(new NotificationCompat.BigTextStyle().bigText(cueT))
                                .setAutoCancel(true)
                                .setContentIntent(DestinoNotif.mapa(this))
                                .setPriority(NotificationCompat.PRIORITY_HIGH);
                        Bitmap img = imagen.isEmpty() ? null : ImagenAviso.cargarYa(imagen, 1080);
                        if (img != null) {
                            b.setLargeIcon(img).setStyle(new NotificationCompat.BigPictureStyle()
                                    .bigPicture(img).bigLargeIcon((Bitmap) null).setSummaryText(cueT));
                        }
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.notify(nid, b.build());
                    } catch (Throwable t) {
                        Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "MensajesService.notificarAvisoGeoMB", String.valueOf(t));
                    }
                }, "notif-aviso").start()));
    }

    private void notificarActualizacion(String titulo, String texto, long versionRemota) {
        if (!Modos.notifActualizaciones(this)) return;   // el usuario desactivó los avisos de actualización
        // Solo avisa si el dispositivo está desactualizado (versionCode local < remoto).
        if (versionRemota > 0) {
            try {
                long propia = androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(
                        getPackageManager().getPackageInfo(getPackageName(), 0));
                if (propia >= versionRemota) return;
            } catch (android.content.pm.PackageManager.NameNotFoundException ignore) {}
        }
        Intent tienda = new Intent(Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + getPackageName()))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 2, tienda,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        final String tit = valor(titulo, getString(R.string.push_actualizar_titulo));
        final String cue = valor(texto, getString(R.string.push_actualizar_texto));
        final PendingIntent piFin = pi;
        // Contenido dinámico: traduce al idioma efectivo (ML Kit) y luego notifica. Corre en el
        // callback ASÍNCRONO de Traductor.traducirTexto, fuera del try/catch de onMessageReceived
        // (mismo motivo que emitirAfectacion): necesita su propia protección.
        Traductor.traducirTexto(this, tit, titT ->
                Traductor.traducirTexto(this, cue, cueT -> {
                    try {
                        Notification n = new NotificationCompat.Builder(this, CANAL_ACT)
                                .setSmallIcon(R.drawable.ic_bus)
                                .setContentTitle(titT)
                                .setContentText(cueT)
                                .setStyle(new NotificationCompat.BigTextStyle().bigText(cueT))
                                .setAutoCancel(true)
                                .setContentIntent(piFin)
                                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                                .build();
                        NotificationManager nm = getSystemService(NotificationManager.class);
                        if (nm != null) nm.notify(ID_ACT, n);
                    } catch (Throwable t) {
                        Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "MensajesService.notificarActualizacion", String.valueOf(t));
                    }
                }));
    }

    /** "unidad_cerca": una unidad guardada con alerta activa entró al radio configurado (ver
     *  push_metrobus.enviar_alerta_unidad_cerca). Contenido fijo, no dinámico/traducido como
     *  afectación/actualización (no viene del backend en español libre, son campos estructurados
     *  ya resueltos aquí con los strings de la app, igual que SeguimientoService ya hace para su
     *  propia versión LOCAL de este mismo tipo de aviso). Solo informa que ENTRÓ al radio --
     *  nunca que "está llegando" (ver el string unidad_cerca_texto_*: eso sería inventar un dato
     *  que el evento no tiene). */
    private void notificarUnidadCerca(Map<String, String> d) {
        String economico = valor(d.get("economico"), "");
        if (economico.isEmpty()) return;   // payload incompleto: nada que mostrar
        int lineaNum = entero(d.get("linea"));
        int distanciaM = entero(d.get("distancia_m"));
        String lineaLabel = etiquetaLineaNotif(lineaNum);
        String distTxt = distanciaM >= 1000
                ? String.format(java.util.Locale.getDefault(), "%.1f km", distanciaM / 1000f)
                : Math.max(distanciaM, 0) + " m";
        String texto = lineaLabel.isEmpty()
                ? getString(R.string.unidad_cerca_texto_sin_linea, economico, distTxt)
                : getString(R.string.unidad_cerca_texto_con_linea, economico, lineaLabel, distTxt);

        Notification n = new NotificationCompat.Builder(this, CANAL_PROXIMIDAD)
                .setSmallIcon(R.drawable.ic_bus)
                .setContentTitle(getString(R.string.unidad_cerca_titulo))
                .setContentText(texto)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(texto))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setAutoCancel(true)
                .setContentIntent(piAbrirUnidad(economico))
                .build();
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(idUnidadCerca(economico), n);
    }

    private static int idUnidadCerca(String eco) {
        return ID_PROXIMIDAD_BASE + Math.abs(eco.hashCode() % 10000);
    }

    /** Abre GeoMB enfocando esta unidad en el mapa (ver MainActivity.EXTRA_ECONOMICO_FOCO) --
     *  reutiliza la infraestructura de navegación que ya existe para "Mis unidades", no una
     *  nueva. requestCode por económico (como idUnidadCerca) para que el PendingIntent de una
     *  unidad no pise el de otra si llegan varias notificaciones "unidad_cerca" a la vez. */
    private PendingIntent piAbrirUnidad(String economico) {
        Intent i = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_ECONOMICO_FOCO, economico);
        return PendingIntent.getActivity(this, idUnidadCerca(economico), i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void crearCanales() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;
            nm.createNotificationChannel(new NotificationChannel(CANAL,
                    getString(R.string.canal_manifestaciones_avisos), NotificationManager.IMPORTANCE_DEFAULT));
            nm.createNotificationChannel(new NotificationChannel(CANAL_ACT,
                    getString(R.string.canal_actualizaciones), NotificationManager.IMPORTANCE_DEFAULT));
            nm.createNotificationChannel(new NotificationChannel(CANAL_AVISOS,
                    getString(R.string.canal_avisos_geomb), NotificationManager.IMPORTANCE_HIGH));
            // Mismas propiedades que SeguimientoService.crearCanales() para este mismo ID de
            // canal (ver CANAL_PROXIMIDAD arriba) -- createNotificationChannel() es idempotente,
            // así que no importa cuál de los dos servicios lo registre primero.
            NotificationChannel proximidad = new NotificationChannel(CANAL_PROXIMIDAD,
                    getString(R.string.canal_alertas), NotificationManager.IMPORTANCE_HIGH);
            proximidad.enableVibration(true);
            nm.createNotificationChannel(proximidad);
        }
    }

    private static String valor(String s, String porDefecto) {
        return (s != null && !s.trim().isEmpty()) ? s.trim() : porDefecto;
    }

    private static int entero(String s) {
        if (s == null) return -1;
        try { return Integer.parseInt(s.trim()); } catch (NumberFormatException e) { return -1; }
    }

    private static long largo(String s) {
        if (s == null) return 0L;
        try { return Long.parseLong(s.trim()); } catch (NumberFormatException e) { return 0L; }
    }
}
