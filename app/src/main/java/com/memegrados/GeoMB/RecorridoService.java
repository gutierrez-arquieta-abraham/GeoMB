package com.memegrados.GeoMB;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;
import android.widget.RemoteViews;

import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationCallback;
import com.google.android.gms.location.LocationRequest;
import com.google.android.gms.location.LocationResult;
import com.google.android.gms.maps.model.LatLng;
import com.google.android.gms.location.LocationServices;
import com.google.android.gms.location.Priority;

import java.util.List;
import java.util.Locale;

/**
 * Rastreo de "recorrido" (estilo Maps): sigue la ubicación del usuario por la secuencia
 * de estaciones y muestra una notificación (diseño propio, en pantalla de bloqueo y centro)
 * con la PRÓXIMA ESTACIÓN, origen/destino y pictograma, más avisos de voz (TTS) de
 * próxima estación, transbordo, llegada y afectaciones del servicio.
 */
// ============================================================
// CLASE    : RecorridoService   (extends Service)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// El "modo recorrido" estilo Google Maps: es un SERVICIO EN PRIMER PLANO
// que sigue la ubicación del usuario a lo largo de la secuencia de
// estaciones de su ruta y lo va GUIANDO POR VOZ y con una notificación.
//
// QUÉ HACE:
//   - Muestra una notificación (diseño propio, visible en pantalla de
//     bloqueo) con la PRÓXIMA ESTACIÓN, origen/destino y pictograma.
//   - Da avisos de voz (TTS): próxima estación, llegada, transbordo/
//     correspondencia/conexión, cambio de servicio y afectaciones.
//   - Usa la voz "Mia" (AWS Polly) cacheada; si no hay, la voz local del
//     teléfono como respaldo.
//   - Pega el puntero al trazo (snap) y tiene brújula propia.
//
// ¿POR QUÉ SERVICIO EN PRIMER PLANO? Para seguir funcionando (GPS + voz)
// aunque el usuario apague la pantalla o cambie de app (onTaskRemoved lo
// mantiene). Es la clase MÁS GRANDE del proyecto: coordina ubicación,
// audio, notificación y la lógica de "¿qué aviso toca ahora?".
//
// (El detalle fino de radios/avisos está documentado en MEMORIA.md.)
// ============================================================
public class RecorridoService extends Service {

    public static final String ACCION_DETENER = "detener_recorrido";
    private static final String CANAL = "recorrido";
    private static final int ID = 4401;
    private static final String CANAL_VELOCIDAD = "velocidad";
    private static final int ID_VELOCIDAD = 4402;
    public static final float UMBRAL_VELOCIDAD_KMH = 60f;
    // Histéresis: hay que bajar un poco más del umbral (no solo cruzarlo de vuelta) para poder
    // volver a avisar -- si no, un GPS oscilando justo en 60 dispararía un aviso por cada fix.
    private static final float UMBRAL_VELOCIDAD_RESET_KMH = 55f;
    // MISMA fórmula para Metrobús y Mexibús (Haversine): a ≤50 m del punto avisa la LLEGADA; y al
    // alejarse ~70 m del punto más cercano (cruzando hacia la siguiente) avisa la PRÓXIMA estación.
    private static final float CERCA_M = 50f;   // "llegando a estación" cuando estás a ≤50 m del punto
    private static final float CERCA_MXB_M = 50f;
    // Anillo de cobertura extra: dentro de (llegada 50 m + 20 m) NO se anuncia la próxima estación,
    // solo la llegada. La "próxima" se dispara al SALIR de esos ~70 m del punto más cercano.
    private static final float COBERTURA_EXTRA_M = 20f;
    // En una correspondencia, el aviso cambia de línea SOLO cuando estás en el andén de la otra línea.
    // ~15 m (el usuario pidió <10 m; se deja un poco más por el error típico del GPS para no quedar clavado).
    private static final float CAMBIO_LINEA_M = 15f;
    // Fin de recorrido: el "llegaste" suena al llegar al punto de la estación final. Se usa un radio
    // ALCANZABLE por GPS (≈30 m; 5 m casi nunca se cumple y el aviso no sonaba). Excepción: Mexibús L4
    // (Indios Verdes) son 2 andenes y la unidad avanza hasta el fondo rebasando el punto → radio normal.
    private static final float FIN_M = 30f;
    private static final long INTERVALO_MS = 1000L;   // revisa la ubicación cada 1 s durante el recorrido
    // Cadencia de GPS ADAPTATIVA: a más de CADENCIA_LEJOS_M de la próxima parada a anunciar (normalmente
    // varias cuadras, no unos pasos) se relaja el muestreo a INTERVALO_LEJOS_MS en vez de INTERVALO_MS.
    // El GPS de alta precisión encendido de forma continua es lo que más batería consume y calienta el
    // equipo en recorridos largos; la mayor parte del trayecto NO necesita precisión al segundo, solo el
    // tramo final de acercamiento (donde SÍ se vuelve a INTERVALO_MS para no perder el aviso "casi
    // instantáneo"). Se usan 500 m porque a la velocidad típica de un camión eso son varias decenas de
    // segundos: de sobra para volver a cadencia rápida antes de necesitar precisión real.
    private static final float CADENCIA_LEJOS_M = 500f;
    private static final long INTERVALO_LEJOS_MS = 3000L;
    /** Ximena a −4 dB respecto a Mia y el jingle (ver reproducir()). */
    static final float RECORTE_XIMENA = 0.63f;

    /** VOLUMEN: un solo control, el volumen MULTIMEDIA del teléfono. Todos los avisos (jingle, Mia,
     *  Ximena) vienen NORMALIZADOS (−16 LUFS) y se reproducen al 100 % del reproductor (Ximena con su
     *  recorte): lo que suba o baje el usuario con los botones es lo que cambia el aviso. (Hubo un
     *  control de volumen propio en Configuración solo para diagnosticar; se quitó.) Mientras suenan,
     *  Android baja lo demás con AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK (ver pedirFocoAudio()). */
    private static final float VOLUMEN_REPRODUCTOR = 1f;

    /** Margen para que el búfer de salida termine de sonar antes de liberar el reproductor: más con
     *  audífonos Bluetooth (su latencia es de 150–300 ms). */
    private long colaSalidaMs() {
        if (audioManager != null) {
            try {
                for (android.media.AudioDeviceInfo d : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    int t = d.getType();
                    if (t == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || t == 26 /* BLE_HEADSET */) return 450L;
                }
            } catch (Throwable ignore) {}
        }
        return 200L;
    }

    /** Arranque suave (~150 ms) del volumen de un reproductor: evita el golpe al iniciar el aviso. */
    private void subirSuave(android.media.MediaPlayer mp, float destino) {
        final int pasos = 6;
        try { mp.setVolume(0f, 0f); } catch (IllegalStateException ignore) { return; }
        for (int i = 1; i <= pasos; i++) {
            final float v = destino * i / pasos;
            handler.postDelayed(() -> {
                if (mpActual != mp) return;   // ya terminó o lo reemplazó otro audio
                try { mp.setVolume(v, v); } catch (IllegalStateException ignore) {}
            }, 25L * i);
        }
    }

    /** Posición ACTUAL de la perilla de medios (0..1). MediaPlayer ya aplica el volumen del sistema;
     *  esto es SOLO para el TTS de respaldo de Android (su KEY_PARAM_VOLUME no sigue de forma confiable
     *  el volumen de medios en varios motores: se queda fijo alto). */
    private float volumenMedios() {
        if (audioManager == null) return 1f;
        try {
            int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
            int cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
            return max > 0 ? (float) cur / max : 1f;
        } catch (Exception ignore) { return 1f; }
    }
    // Subido de 4000 -> 7000: con el radio de "próxima estación" más angosto (COBERTURA_EXTRA_M=20,
    // ver radioCerca()), paradas cercanas entre sí (p. ej. 1a de Villa / Eje 8) encolan avisos más
    // seguido -- 4 s no alcanzaba a bajar la voz Mia antes de caer al TTS de respaldo con esa cadencia,
    // así que el TTS sonaba más seguido de lo deseado. La cola (sonarYHablar/colaVoz) sigue esperando a
    // que cada aviso termine antes del siguiente, así que un margen mayor no hace que se amontonen.
    private static final long VOZ_TIMEOUT_MS = 7000L; // margen para descargar la voz Mia antes de caer al TTS

    // Andenes con ZONA de cobertura (Indios Verdes) miden ~100 m de largo. Como la distancia se mide al
    // corredor, el andén ya queda cubierto; además se amplía el radio de llegada para el aproche y, con
    // ello, el de "próxima estación" (que es radioCerca + COBERTURA_EXTRA_M).
    private static final float ZONA_CERCA_M = 70f;    // corredor de andén (Indios Verdes): radio amplio
    // Radio de las estaciones Mexibús L4 de "andén largo" (ANDENES_LARGOS en Planificador -- coordenada de
    // CENTRO ajustada a mano, no la cruda del JSON, porque solo se tiene un punto por plataforma de ~100 m).
    // Puente de Fierro es una de ellas: su acceso peatonal real queda ~85 m del centro registrado, más lejos
    // de lo que cubría el radio anterior (55 m); antes esto se resolvía con un punto de acceso adicional
    // (PF_L4_ACC_LAT/LON, ya quitado) que solo cubría UNA estación y de forma puntual. En vez de eso, el
    // radio se sube aquí para las 16 estaciones de la lista, cubriendo la plataforma completa (~100 m) más
    // el acceso real, sin necesitar coordenadas extra por estación.
    private static final float ANDEN_LARGO_M = 90f;

    // Radio del CRUCE de línea (L4→L2) en Puente de Fierro L2 -- SOLO para ese umbral, nunca para el
    // aviso normal de "llegando"/"próxima" viajando dentro de L2 (ver radioCruce() y su comentario).
    // PREVENTIVO (no la corrección de un defecto confirmado de este lado: el bug real confirmado en
    // Puente de Fierro fue la llegada a la plataforma L4, ya resuelto por ANDEN_LARGO_M) -- un margen
    // de seguridad para el cruce, dado que ambos puntos quedan a solo 284 m reales entre sí. No puede
    // ser tan amplio como ANDEN_LARGO_M (90 m): el propio tramo recto de L4 (San Cristóbal -> Puente de
    // Fierro L4) pasa a solo ~82 m reales de este punto, así que con 90 m viajando en L4 (antes incluso
    // de llegar a SU propia parada) ya se entraba al radio de "cruce" de L2. 60 m queda con margen bajo
    // esos 82 m (deja espacio para la imprecisión normal del GPS) y sigue siendo más amplio que el
    // radio normal de Mexibús (50 m).
    private static final float CRUCE_PF_L2_M = 60f;

    // Radio propio de Clínica 93 (L4) -- su acceso real llega hasta ~108 m del centro registrado
    // (19.550236,-99.052184), más que el radio compartido de ANDEN_LARGO_M (90 m). Se le da su propio
    // radio (115 m: 108 m reales + margen) en vez de subir el compartido de las 16 estaciones de
    // ANDENES_LARGOS -- innecesario, la separación real entre estaciones vecinas (≥457 m) deja margen
    // de sobra para un radio mayor solo aquí (ver Planificador.esClinica93()).
    private static final float RADIO_CLINICA_93_M = 115f;

    // Radio propio de Clínica 76 (L4) -- su acceso real llega hasta ~93 m del centro registrado
    // (19.527470,-99.081484), más que el radio compartido de ANDEN_LARGO_M (90 m). Se le da su propio
    // radio (100 m: 93 m reales + margen) en vez de subir el compartido de las 14 estaciones restantes
    // de ANDENES_LARGOS -- innecesario, sus vecinas (Vía Morelos, Martín Carrera) quedan a ≥825 m, sin
    // riesgo de solape (ver Planificador.esClinica76()).
    private static final float RADIO_CLINICA_76_M = 100f;

    // Radio alrededor del CORREDOR del andén de Mexibús de tu sentido y servicio (AndenesMxb, medidos
    // sobre la foto satelital). Se mide contra el corredor, no contra el punto, así que basta un margen
    // de GPS (~40 m) en vez de un círculo enorme que adelantaría el aviso del lado sin andén. Tiene
    // prioridad sobre los radios amplios de andén largo y Clínica 93/76: el corredor ya cubre todo el
    // andén real.
    private static final float RADIO_ANDEN_MXB_M = 40f;

    // Radio propio de CEDA Ecatepec (Central de Abastos, L4/L4 Exprés) -- plataforma CUÁDRUPLE unida,
    // medida contra su propio corredor (ver Planificador.Z_CEDA_ECATEPEC/distanciaCedaEcatepec()), así
    // que el radio solo necesita cubrir la imprecisión normal del GPS a través del corredor, no la
    // longitud completa del andén (eso ya lo cubre el corredor). Nunca ZONA_CERCA_M (70 m, Indios
    // Verdes): ahí no hay ambigüedad entre andenes distintos que distinguir.
    private static final float RADIO_CEDA_ECATEPEC_M = 7f;

    // Radio ANGOSTO del aviso de "llegando" (propio) para las 4 plataformas con zona de Indios Verdes --
    // SOLO para ese aviso de la línea en la que ya vas viajando (ver radioLlegada()/su único uso, línea
    // ~905): el radio ANCHO (ZONA_CERCA_M=70 m) sigue intacto en radioCerca()/radioCruce() para la
    // lógica de correspondencia/cruce (distinguir entre los 4 andenes co-ubicados, "fin" de recorrido en
    // L4, "próxima estación" al alejarse) -- esa SÍ necesita el radio ancho a propósito (ver sus propios
    // comentarios). Defecto real confirmado (Mexibús L4 sur viniendo del norte): el corredor de cobertura
    // de Indios Verdes (Z_IV_L4_LLEGA, ~112 m) tiene su extremo norte a solo ~50 m del andén de Metrobús
    // L1 sur -- MENOS que ZONA_CERCA_M (70 m) -- así que el aviso de "llegando a tu Mexibús" podía sonar
    // estando aún a la altura del andén de Metrobús, no genuinamente sobre el andén de Mexibús. Mismo
    // criterio que CEDA Ecatepec (RADIO_CEDA_ECATEPEC_M=7): el corredor ya cubre toda la longitud real
    // del andén por SEGMENTO, así que el radio perpendicular solo necesita cubrir el margen normal de
    // imprecisión del GPS, no la ambigüedad entre plataformas (eso lo sigue resolviendo el radio ancho
    // en la lógica de cruce). Un poco más amplio que CEDA Ecatepec (7 m, coordenada medida con precisión)
    // porque estos 4 corredores se ubicaron a ojo sobre el mapa, no con una medición exacta.
    // Se sube de 10 a 20 m (simulación Bosques del Valle → IPN): con ~14 m de error de GPS, 10 m nunca se
    // cumplía y la llegada al andén L4 se anunciaba hasta la mitad de la caminata. 20 m cubre el error
    // normal sin llegar al andén de Metrobús L1 sur (su corredor queda a ≥16 m y solo el viajero de esa
    // línea usa este radio para él), y sigue muy por debajo de los ~50 m del defecto original.
    private static final float RADIO_LLEGADA_ZONA_M = 20f;

    /** Ciclos de GPS SEGUIDOS exigidos para confirmar una "correspondencia corta" (ver su uso en
     *  procesarInterno): antes eran 2; defecto real confirmado (viaje real, Indios Verdes) con
     *  ruido/multipath del GPS que puede durar más de 1 ciclo cerca de estructuras elevadas. */
    private static final int CORRESP_CORTA_CICLOS_MIN = 3;

    /** Radio ANGOSTO de "llegando" para Indios Verdes (ver {@link #RADIO_LLEGADA_ZONA_M}); el resto de
     *  casos es idéntico a {@link #radioCerca}. Úsese SOLO para el aviso de llegada a la parada en la
     *  que ya vas viajando -- nunca para el umbral de cruce de línea ({@link #radioCruce}) ni para
     *  "fin"/"próxima", que necesitan el radio ancho a propósito. */
    /** Punto de referencia del andén de una parada para caminar: el techo de tu sentido en Mexibús
     *  (AndenesMxb), o el punto de la estación (ya ajustado a su plataforma en Indios Verdes, CEDA, etc.). */
    private static LatLng puntoAnden(Planificador.Parada p) {
        LatLng c = Planificador.centroAndenMxb(p);
        return c != null ? c : p.pos;
    }

    /** Orientación a pie al llegar a donde cambias de LÍNEA (no de servicio en el mismo andén): "El andén
     *  de {línea} está a unos N metros hacia el frente / atrás / la derecha / la izquierda, según el avance
     *  de la unidad". La referencia es el sentido en que venía la unidad (de la parada anterior a esta).
     *  null si no aplica o si el otro andén está a menos de 25 m (misma plataforma). */
    String guiaCaminar(List<Planificador.Parada> seq, int best) {
        if (best <= 0 || best + 1 >= seq.size()) return null;
        Planificador.Parada aqui = seq.get(best), sig = seq.get(best + 1), ant = seq.get(best - 1);
        if (baseLinea(sig.linea) == baseLinea(aqui.linea)) return null;   // mismo andén / cambio de servicio
        if (!sig.transbordo) return null;   // recorrido mixto (A31…): sigues en la misma unidad, no caminas
        if (baseLinea(ant.linea) != baseLinea(aqui.linea) || ant.pos == null || aqui.pos == null) return null;
        LatLng a = puntoAnden(aqui), b = puntoAnden(sig);
        if (a == null || b == null) return null;
        double d = haversine(a.latitude, a.longitude, b.latitude, b.longitude);
        if (d < 25) return null;
        int dir = CARDINALES[(int) Math.round(rumbo(a, b) / 45.0) % 8];   // por puntos cardinales
        int metros = (int) (Math.round(d / 10.0) * 10);
        return getString(R.string.voz_guia_caminar,
                Locuciones.etiquetaLinea(this, sig.linea, sig.nombre), metros, getString(dir));
    }

    /** Rumbo en 8 puntos cardinales (0 = norte, sentido horario), con el uso de la CDMX (oriente/poniente). */
    static final int[] CARDINALES = {R.string.voz_guia_norte, R.string.voz_guia_nororiente,
            R.string.voz_guia_oriente, R.string.voz_guia_suroriente, R.string.voz_guia_sur,
            R.string.voz_guia_surponiente, R.string.voz_guia_poniente, R.string.voz_guia_norponiente};

    /** Rumbo (grados desde el norte, sentido horario) de a hacia b. */
    static double rumbo(LatLng a, LatLng b) {
        double dE = (b.longitude - a.longitude) * Math.cos(Math.toRadians((a.latitude + b.latitude) / 2));
        double dN = b.latitude - a.latitude;
        return (Math.toDegrees(Math.atan2(dE, dN)) + 360) % 360;
    }

    /** Umbrales (m, de mayor a menor) del aviso "faltan N metros" hacia la estación donde bajas. */
    private static final int[] DIST_AVISO_M = {500, 200};
    private int distAvisoIdx = -1;            // parada (índice) a la que se refieren esos avisos
    private int distAvisoHecho = 0;           // umbrales ya anunciados (bit k = DIST_AVISO_M[k])
    private double distAlAnunciarProx = 0;    // distancia a esa parada cuando sonó su "próxima estación"

    /** ¿En la parada idx bajas? (fin del recorrido, o la siguiente parada es otra línea/servicio/ruta). */
    private boolean esBajada(List<Planificador.Parada> seq, int idx) {
        if (idx >= seq.size() - 1) return true;
        return tipoCambio(seq, idx + 1) != 0 || seq.get(idx + 1).transbordo;
    }

    /** Margen LATERAL (m) del aviso de llegada en Mexibús: el aviso suena solo entre las dos puntas
     *  del techo del andén de tu sentido (AndenesMxb), y a los lados se tolera el error normal del GPS. */
    private static final float RADIO_TECHO_MXB_M = 20f;

    /** ¿Ya llegaste a la parada? En Mexibús con andén medido: estás entre las puntas del techo de tu
     *  andén (a ≤{@link #RADIO_TECHO_MXB_M} de él a los lados); en el resto, el radio de siempre. */
    /** Estación de ABORDAJE (la primera del recorrido) a la que no se le anunció llegada -- empezaste ya
     *  en la unidad, o el GPS no cayó sobre el techo --, pero sí estuviste en ella: al salir se anuncia
     *  la próxima igual. Antes las primeras estaciones quedaban en silencio hasta la siguiente llegada. */
    private boolean origenSinLlegada(List<Planificador.Parada> seq, int best) {
        return best == 0 && ultLlegando < 0 && estSeguida == 0
                && distMin <= radioCerca(seq.get(0)) + COBERTURA_EXTRA_M;
    }

    private static boolean llegaste(android.location.Location l, Planificador.Parada p, double bd) {
        if (Planificador.tieneAndenMxb(p))
            return Planificador.distanciaTechoMxb(p, l.getLatitude(), l.getLongitude(), rumbo(l)) <= RADIO_TECHO_MXB_M;
        return bd <= radioLlegada(p);
    }

    /** Rumbo de avance (grados) si el GPS lo da con la unidad en movimiento (≥ 1.5 m/s); NaN si no. */
    static float rumbo(android.location.Location l) {
        return (l != null && l.hasBearing() && l.hasSpeed() && l.getSpeed() >= 1.5f) ? l.getBearing() : Float.NaN;
    }

    static float radioLlegada(Planificador.Parada p) {
        if (Planificador.tieneZona(p)) return RADIO_LLEGADA_ZONA_M;
        return radioCerca(p);
    }

    /** Radio de "llegando" según la parada: corredor (Indios Verdes) > CEDA Ecatepec > andén de Mexibús
     *  medido (AndenesMxb) > andén largo > Clínica 93/76 > Mexibús/Metrobús normal. */
    private static float radioCerca(Planificador.Parada p) {
        if (Planificador.tieneZona(p)) return ZONA_CERCA_M;
        if (Planificador.esCedaEcatepec(p)) return RADIO_CEDA_ECATEPEC_M;
        if (Planificador.tieneAndenMxb(p)) return RADIO_ANDEN_MXB_M;
        if (Planificador.andenLargo(p)) return ANDEN_LARGO_M;
        if (Planificador.esClinica93(p)) return RADIO_CLINICA_93_M;
        if (Planificador.esClinica76(p)) return RADIO_CLINICA_76_M;
        return ((p != null && p.linea >= 100) ? CERCA_MXB_M : CERCA_M) + extraCentrado(p);
    }

    /** Lo que se movió la estación al centrarla entre los dos carriles de su línea (tramos separados
     *  por sentido de L5, ver {@link CentradoSentidos}): su radio crece eso mismo. 0 en el resto. */
    private static float extraCentrado(Planificador.Parada p) {
        if (p == null || AndenesMb.tiene(p.linea, p.nombre)) return 0f;   // ya apunta al andén de su sentido
        return CentradoSentidos.coberturaExtra(p.linea, p.nombre);
    }

    /** Como {@link #radioCerca}, pero ampliando TAMBIÉN para Puente de Fierro L2 (ver
     *  {@code Planificador.esCruceL2PuenteDeFierro}) -- SOLO para el umbral de un CRUCE de línea ahí
     *  (L4→L2), con SU PROPIO radio ({@link #CRUCE_PF_L2_M}, no {@link #ANDEN_LARGO_M}). Nunca para el
     *  aviso normal de "llegando"/"próxima" viajando dentro de L2 (ese usa radioCerca(), que ya no
     *  incluye ese punto: su propio andén es normal, ~50 m -- caso real confirmado: con el radio amplio
     *  aplicado también ahí, el aviso sonaba mucho antes de tiempo en el tramo corto, ~247 m, Casa de
     *  Morelos→Puente de Fierro). */
    private static float radioCruce(Planificador.Parada p) {
        if (Planificador.tieneZona(p)) return ZONA_CERCA_M;
        if (Planificador.esCedaEcatepec(p)) return RADIO_CEDA_ECATEPEC_M;
        if (Planificador.esCruceL2PuenteDeFierro(p)) return CRUCE_PF_L2_M;
        if (Planificador.tieneAndenMxb(p)) return RADIO_ANDEN_MXB_M;
        if (Planificador.andenLargo(p)) return ANDEN_LARGO_M;
        if (Planificador.esClinica93(p)) return RADIO_CLINICA_93_M;
        if (Planificador.esClinica76(p)) return RADIO_CLINICA_76_M;
        return ((p != null && p.linea >= 100) ? CERCA_MXB_M : CERCA_M) + extraCentrado(p);
    }

    /** Distancia en metros por la Fórmula de Haversine. */
    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        double R = 6371000.0;
        double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }

    public static volatile List<Planificador.Parada> paradas;
    public static volatile String terminal = "";
    public static volatile int actualIdx = -1;
    public static volatile boolean activo = false;
    public static volatile String servicioTexto = null;   // aviso único del servicio elegido (Ordinario/Express/Rosa)
    // Terminal (dirección) que calculó el planificador por TRAMO (índice de tramo = nº de transbordos hasta
    // ese punto). Respaldo autoritativo para la dirección hablada, correcto también en couplets (L4/L7).
    public static volatile java.util.List<String> terminalesTramo = null;
    private static volatile boolean servicioAnunciado = false;
    private static volatile int avanceMin = 0;             // índice mínimo ya alcanzado (progreso monótono)
    public static volatile com.google.android.gms.maps.model.LatLng ultimaPos;   // última ubicación GPS (para el puntero)
    // Velocidad del último fix en km/h (-1 = el GPS no la reporta todavía); ver UMBRAL_VELOCIDAD_KMH.
    public static volatile float ultimaVelocidadKmh = -1f;
    private static volatile boolean avisoVelocidad = false;   // evita repetir el aviso mientras sigues arriba del umbral

    private final Handler handler = new Handler(Looper.getMainLooper());
    private FusedLocationProviderClient loc;
    private AudioManager audioManager;
    private AudioFocusRequest focusRequest;   // API 26+
    // No reacciona a pérdidas de foco: los avisos son cortos y transitorios; al terminar se suelta solo.
    private final AudioManager.OnAudioFocusChangeListener focusListener = f -> {};
    private boolean ciclando = false;
    private boolean recibiendo = false;   // ya se pidió el stream continuo de ubicación
    private boolean cadenciaRapida = true;   // modo GPS actual (rápido cerca de una parada, relajado lejos)
    private boolean cadenciaIniciada = false;   // ya se registró un request de ubicación (permite el primero)
    private final Runnable tick = this::ciclo;

    /** Stream continuo de ubicación (como Google Maps): entrega en cuanto el GPS tiene un fix. El
     *  request pide lote (ver {@link #aplicarCadencia}, setMaxUpdateDelayMillis) para ahorrar batería;
     *  con la pantalla apagada Android puede retener varios fixes y entregarlos juntos en un solo
     *  LocationResult. Defecto real confirmado: quedarse solo con getLastLocation() descartaba los
     *  fixes intermedios del lote, así que un recorrido con pantalla apagada podía saltar de "aún
     *  lejos" a "ya pasaste la estación" en una sola llamada -- y el SIGUIENTE lote (casi sin pausa
     *  real, apenas el siguiente puñado de fixes) completaba el aviso de "próxima estación" enseguida,
     *  sonando los dos avisos pegados en el mismo punto. Procesando TODOS los fixes del lote, en orden,
     *  cada transición de estado (ultLlegando/ultProxima) avanza una por una como si no hubiera lote. */
    private final LocationCallback locCb = new LocationCallback() {
        @Override public void onLocationResult(LocationResult r) {
            if (r == null) return;
            for (android.location.Location l : r.getLocations()) if (l != null) procesar(l);
        }
    };

    private TextToSpeech tts;
    private boolean ttsListo = false;
    /** Acción a ejecutar cuando TERMINE la voz actual (p. ej. finalizar el recorrido tras el aviso final). */
    private Runnable alFinVoz = null;

    /** Ejecuta (una sola vez) la acción pendiente para el fin de la voz. */
    private void dispararFinVoz() {
        Runnable r = alFinVoz;
        alFinVoz = null;
        if (r != null) handler.post(r);
    }

    /** Se llama cuando TERMINA de sonar un aviso completo (tururu + voz): sigue con el siguiente aviso
     *  en cola si hay, y SOLO si la cola queda REALMENTE vacía (procesarSiguienteVoz() dejó
     *  vozOcupada=false) dispara la acción pendiente de fin de recorrido, si la hay -- igual que ya
     *  hacía {@code detenerPendiente} para la salida manual. Antes se disparaba ANTES de intentar sacar
     *  el siguiente de la cola: si el aviso final ("llegaste") se encolaba detrás de uno que ya estaba
     *  sonando (p. ej. "próxima estación: terminal" todavía reproduciéndose cuando el GPS detecta la
     *  llegada), ese aviso anterior terminaba, alFinVoz disparaba stopSelf() de inmediato, y onDestroy()
     *  llamaba colaVoz.clear()+tts.shutdown() -- el aviso final nunca llegaba a sonar completo (o ni
     *  llegaba a empezar). Por eso se notaba sobre todo en la última estación: es el único lugar del
     *  archivo donde se fija alFinVoz. */
    /** Respaldo del cierre al llegar a la última estación, por si el aviso de fin de voz no llega.
     *  Antes era un stopSelf() fijo a los 15 s: el aviso final (tururu + "Llegando a estación X" +
     *  "Última estación de tu recorrido…", ~13 s) más la descarga de la voz o los avisos que iban antes
     *  en la cola (p. ej. "faltan unos 200 metros") pasaban de 15 s y el servicio se cerraba A MEDIA
     *  FRASE: el audio se oía cortado. Ahora solo cierra cuando ya no suena nada (o tras un tope). */
    private static final long RESPALDO_FIN_REVISION_MS = 3000L, RESPALDO_FIN_TOPE_MS = 90_000L;
    private long respaldoFinDesde = 0;
    private void armarRespaldoFin() {
        respaldoFinDesde = android.os.SystemClock.elapsedRealtime();
        handler.postDelayed(this::revisarRespaldoFin, 15000);
    }
    private void revisarRespaldoFin() {
        if (destruido) return;
        boolean sonando = vozOcupada || !colaVoz.isEmpty();
        long transcurrido = android.os.SystemClock.elapsedRealtime() - respaldoFinDesde;
        if (sonando && transcurrido < RESPALDO_FIN_TOPE_MS) {
            handler.postDelayed(this::revisarRespaldoFin, RESPALDO_FIN_REVISION_MS);
            return;
        }
        stopSelf();
    }

    private void vozTerminada() {
        procesarSiguienteVoz();
        if (!vozOcupada) dispararFinVoz();
        if (detenerPendiente && !vozOcupada) detenerDeVerdad();
    }
    private int ultVoz = -99;              // índice ya anunciado por voz (solo "llegaste" al final)
    private int ultLlegando = -99;         // estación cuya llegada ya se anunció ("Llegando a…")
    private int ultProxima = -99;          // próxima estación ya anunciada al salir de la anterior
    private int estSeguida = -99;          // estación cuyo acercamiento se está midiendo
    // Candidato de CRUCE DIRECTO de una correspondencia corta (ver procesarInterno, bloque de cambio de
    // línea): cuando la separación real entre las dos plataformas ya excede el radioCerca() de la
    // anterior, "llegar" a la anterior es geométricamente imposible desde el lado de la nueva (p. ej.
    // Puente de Fierro L2↔L4, 284 m, radioCerca=100 m). Para ese caso puntual se acepta la llegada a la
    // plataforma NUEVA como evidencia suficiente, pero nunca de un solo fix: se exige ver el MISMO índice
    // candidato en dos ciclos consecutivos (mismo criterio que MARGEN_MEJORA_M en reanclarOtraLinea).
    // -1 = sin candidato pendiente.
    private int corresPendienteIdx = -1;
    // Cuántos ciclos SEGUIDOS lleva 'corresPendienteIdx' con la condición cumplida (ver más abajo,
    // CORRESP_CORTA_CICLOS_MIN): antes bastaban 2 ciclos seguidos (uno de margen); defecto real
    // confirmado (viaje real, Indios Verdes Mexibús→Metrobús): el aviso seguía disparando de más,
    // consistente con ruido/multipath del GPS que puede durar más de 1 ciclo cerca de estructuras
    // elevadas -- se sube a 3 ciclos seguidos para exigir más margen.
    private int corresPendienteCiclos = 0;
    // Candidato de reanclarOtraLinea() visto en el ciclo ANTERIOR, aún sin confirmar: un salto de línea
    // nunca se acepta de un solo fix de GPS (una lectura suelta -rebote/multipath, p. ej. bajo un
    // puente- podía ganar la comparación de distancia una sola vez y ya quedaba fijo, pues avanceMin
    // nunca retrocede). Se exige ver el MISMO índice candidato en dos ciclos consecutivos antes de
    // saltar -mismo criterio que corresPendienteIdx, arriba-. -1 = sin candidato pendiente.
    private int reanclajeCandidatoPendiente = -1;
    // Cambio de servicio en la MISMA estación (ordinario↔exprés, L4 Norte↔Sur): reporte real del
    // usuario -- se pasaba al servicio nuevo en cuanto sonaba la llegada, y si en ese momento pasaba
    // otra unidad (o seguías en la misma) el recorrido ya iba en el servicio equivocado. Ahora se exige
    // seguir EN la estación, sin salir de su radio, al menos PERMANENCIA_CAMBIO_MS desde que se anunció
    // la llegada. Si te vas antes, el cambio solo se acepta por reanclaje al recorrer DOS estaciones
    // seguidas del servicio nuevo (ver visitada[] y reanclarOtraLinea()).
    static final long PERMANENCIA_CAMBIO_MS = 50_000L;
    // Correspondencia/conexión/transbordo: el aviso de la línea NUEVA solo sale si tu GPS está sobre su
    // trazo (≤ TRAZO_NUEVA_M, perpendicular a la polilínea de esa línea alrededor de la estación, en
    // RADIO_TRAZO_ESTACION_M). Estar cerca del PUNTO de la estación no basta: la unidad de la línea
    // anterior puede pasar junto al andén nuevo (Indios Verdes: Mexibús L4 roza el andén de Metrobús
    // L1). Si el andén mismo ya queda fuera de su trazo, la tolerancia es esa separación + 20 m. Con
    // precisión peor que PRECISION_TRAZO_M no se decide con esa lectura.
    static final double TRAZO_NUEVA_M = 35.0;
    static final double RADIO_TRAZO_ESTACION_M = 600.0;
    static final float PRECISION_TRAZO_M = 40f;
    private int permanenciaIdx = -1;        // estación donde se mide la permanencia (-1 = ninguna)
    private long permanenciaDesdeMs = 0;
    private boolean permanenciaRota = false; // saliste del radio antes de cumplirla
    // Paradas de la secuencia por las que ya pasaste (dentro de su radioCerca()), para exigir
    // continuidad estación-a-estación antes de reanclar a otro servicio de la misma línea.
    private boolean[] visitada = null;
    private float distMin = Float.MAX_VALUE;   // distancia mínima alcanzada a estSeguida (para medir "ya la pasé")
    private boolean afectacionAvisada = false;
    private boolean finalizado = false;    // ya se llegó al destino: se detiene el servicio
    private android.media.MediaPlayer mpActual;   // reproductor en curso (tururu o voz): evita traslapes
    // Cola de avisos pendientes (tururu+voz), en vez de cancelar el que sigue sonando: dos eventos
    // seguidos (p. ej. "llegando con transbordo" y, segundos después, "próxima estación" del nuevo
    // tramo) antes SE PERDÍAN si el segundo llegaba mientras el primero aún esperaba la voz (descarga
    // Mia hasta 4 s). Cada aviso es una SECUENCIA de Fragmento (ver decirFragmentos()): lo normal es
    // un solo fragmento LEGACY con el texto completo de siempre, cero cambio de comportamiento; los
    // avisos ya migrados al esquema fino (ver avisoAbordajeFragmentos()) traen 2+ fragmentos que se
    // reproducen uno tras otro antes de pasar al siguiente aviso de la cola.
    private final java.util.ArrayDeque<Aviso> colaVoz = new java.util.ArrayDeque<>();
    /** Un aviso encolado: su secuencia de fragmentos + la línea (decide el tururu y la voz Mia/Ximena). */
    private static final class Aviso {
        final java.util.List<Fragmento> fragmentos;
        final int linea;
        Aviso(java.util.List<Fragmento> fragmentos, int linea) { this.fragmentos = fragmentos; this.linea = linea; }
    }
    // A qué llamar cuando el motor TTS de Android (respaldo offline/sin Mia) termina de hablar -- el
    // listener de abajo (onCreate) es GLOBAL y antes llamaba a vozTerminada() directo; ahora llama a
    // esto, que decirConVoz() apunta al siguiente FRAGMENTO del aviso en curso (o a vozTerminada() si
    // ya era el último). Por defecto vozTerminada(), igual que el comportamiento de siempre.
    private Runnable alTerminarVoz = this::vozTerminada;
    private boolean vozOcupada = false;            // hay un aviso sonando/hablando ahora mismo
    private volatile boolean destruido = false;    // el servicio ya se detuvo: no reproducir nada más
    // El usuario pidió salir del recorrido (ACCION_DETENER) mientras sonaba/había en cola un aviso: no se
    // apaga de inmediato (cortaría el audio a media palabra), se espera a que termine TODO lo pendiente.
    private boolean detenerPendiente = false;

    public static void iniciar(android.content.Context c, List<Planificador.Parada> seq, String term) {
        rutaRecalculada = null;   // recorrido nuevo: vuelve a mandar la ruta que trazó el usuario
        if (rutaBase != null && rutaBase.secuencia != seq) rutaBase = null;   // no es la de este recorrido
        bitacora.clear(); bitUltIdx = -1;
        c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit().remove("prog").apply();
        guardarBase(c);
        paradas = seq; terminal = term; actualIdx = -1; servicioAnunciado = false; avanceMin = 0;
        avisoVelocidad = false; ultimaVelocidadKmh = -1f;
        persistir(c);   // guarda la ruta: si el SO mata el proceso, el servicio (START_STICKY) la restaura
        if (seq != null && !seq.isEmpty())
            Telemetria.iniciarRecorrido(c, seq.get(0).nombre, seq.get(seq.size() - 1).nombre, seq.size());
        try { ContextCompat.startForegroundService(c, new Intent(c, RecorridoService.class)); }
        catch (Exception ignore) {}   // Android puede negar el arranque del foreground service
    }

    /** Pide salir del recorrido. NO detiene el servicio directo (stopService cortaría de inmediato
     *  cualquier audio sonando/en cola a media palabra): manda ACCION_DETENER para que la propia
     *  instancia decida, con su estado de voz, si apagarse ya o esperar a que termine lo pendiente
     *  (ver el manejo de ACCION_DETENER en onStartCommand). */
    public static void detener(android.content.Context c) {
        try { c.startService(new Intent(c, RecorridoService.class).setAction(ACCION_DETENER)); }
        catch (Exception ignore) {}   // el servicio ya no estaba corriendo
    }

    private static final String PREFS = "recorrido_estado";

    /** Serializa la ruta activa (paradas + terminal + servicio) para poder resumir tras muerte de proceso. */
    private static void persistir(android.content.Context c) {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("term", terminal == null ? "" : terminal);
            o.put("svc", servicioTexto == null ? org.json.JSONObject.NULL : servicioTexto);
            org.json.JSONArray arr = new org.json.JSONArray();
            if (paradas != null) for (Planificador.Parada p : paradas) {
                org.json.JSONObject j = new org.json.JSONObject();
                j.put("n", p.nombre); j.put("l", p.linea); j.put("c", p.color);
                j.put("t", p.transbordo); j.put("la", p.pos.latitude); j.put("lo", p.pos.longitude);
                j.put("cs", p.cambioServicio);
                j.put("i", p.icono == null ? org.json.JSONObject.NULL : p.icono);
                arr.put(j);
            }
            o.put("paradas", arr);
            c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                    .edit().putString("ruta", o.toString()).apply();
        } catch (org.json.JSONException ignore) {}
    }

    /** Reconstruye {@link #paradas} desde disco cuando el proceso revivió sin la ruta en memoria. */
    private boolean restaurar() {
        try {
            String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString("ruta", null);
            if (s == null) return false;
            org.json.JSONObject o = new org.json.JSONObject(s);
            terminal = o.optString("term", "");
            servicioTexto = o.isNull("svc") ? null : o.optString("svc", null);
            org.json.JSONArray arr = o.getJSONArray("paradas");
            java.util.List<Planificador.Parada> seq = new java.util.ArrayList<>();
            for (int k = 0; k < arr.length(); k++) {
                org.json.JSONObject j = arr.getJSONObject(k);
                seq.add(new Planificador.Parada(j.getString("n"), j.getInt("l"), j.getInt("c"),
                        j.getBoolean("t"), j.optBoolean("cs"),
                        new com.google.android.gms.maps.model.LatLng(j.getDouble("la"), j.getDouble("lo")),
                        j.isNull("i") ? null : j.getString("i")));
            }
            if (seq.isEmpty()) return false;
            paradas = seq; actualIdx = -1; servicioAnunciado = false; avanceMin = 0; visitada = null;
            // La ruta completa (para el mapa y la bitácora): si se guardó y es la misma, se usa SU
            // secuencia, para que rutaBase.secuencia == paradas (lo exige el recálculo).
            String b = getSharedPreferences(PREFS, MODE_PRIVATE).getString("base", null);
            if (b != null) {
                try {
                    Planificador.Ruta r = Planificador.rutaDeJson(new org.json.JSONObject(b));
                    if (r.secuencia.size() == seq.size()) {
                        rutaBase = r; paradas = r.secuencia;
                        rutaRecalculada = r; CitiActivity.trayecto = r;
                    }
                } catch (Exception ignore) {}
            }
            restaurarProgreso();
            return true;
        } catch (org.json.JSONException e) { return false; }
    }

    /** Guarda en disco la ruta completa que se sigue (para redibujarla si el SO mata la app). */
    private static void guardarBase(android.content.Context c) {
        Planificador.Ruta r = rutaBase;
        android.content.SharedPreferences.Editor e = c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE).edit();
        try {
            if (r != null) e.putString("base", Planificador.rutaAJson(r).toString()); else e.remove("base");
        } catch (org.json.JSONException ex) { e.remove("base"); }
        e.apply();
    }

    // Último progreso guardado (para no escribir en disco en cada fix de GPS si nada cambió).
    private String progGuardado = null;

    /** Guarda el PROGRESO del viaje: en qué estación va, qué avisos ya sonaron (llegadas, próximas,
     *  así las correspondencias/conexiones/transbordos ya hechos no se repiten) y la bitácora. Hasta que
     *  el viaje termine o el usuario lo detenga (limpiarPersistencia). */
    private void guardarProgreso() {
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("av", avanceMin); o.put("ai", actualIdx); o.put("ul", ultLlegando); o.put("up", ultProxima);
            o.put("sa", servicioAnunciado); o.put("bu", bitUltIdx);
            org.json.JSONArray tt = new org.json.JSONArray();
            java.util.List<String> ts = terminalesTramo;
            if (ts != null) for (String t : ts) tt.put(t == null ? org.json.JSONObject.NULL : t);
            o.put("tt", tt);
            org.json.JSONArray bt = new org.json.JSONArray();
            for (TramoBitacora t : bitacora) {
                org.json.JSONObject j = new org.json.JSONObject();
                j.put("l", t.linea); j.put("d", t.desde); j.put("h", t.hasta == null ? org.json.JSONObject.NULL : t.hasta);
                j.put("i", t.inicioMs); j.put("f", t.finMs);
                bt.put(j);
            }
            o.put("bit", bt);
            String txt = o.toString();
            if (txt.equals(progGuardado)) return;
            progGuardado = txt;
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("prog", txt).apply();
        } catch (Exception ignore) {}
    }

    /** Inverso de {@link #guardarProgreso()} (al revivir el proceso). */
    private void restaurarProgreso() {
        String s = getSharedPreferences(PREFS, MODE_PRIVATE).getString("prog", null);
        if (s == null) return;
        try {
            org.json.JSONObject o = new org.json.JSONObject(s);
            int n = paradas.size();
            avanceMin = Math.max(0, Math.min(o.optInt("av", 0), n - 1));
            actualIdx = Math.min(o.optInt("ai", -1), n - 1);
            ultLlegandoRestaurado = Math.min(o.optInt("ul", -99), n - 1);
            ultProximaRestaurado = Math.min(o.optInt("up", -99), n - 1);
            servicioAnunciado = o.optBoolean("sa", false);
            bitUltIdx = Math.min(o.optInt("bu", -1), n - 1);
            org.json.JSONArray tt = o.optJSONArray("tt");
            if (tt != null) {
                java.util.List<String> ts = new java.util.ArrayList<>();
                for (int k = 0; k < tt.length(); k++) ts.add(tt.isNull(k) ? null : tt.getString(k));
                terminalesTramo = ts;
            }
            bitacora.clear();
            org.json.JSONArray bt = o.optJSONArray("bit");
            if (bt != null) for (int k = 0; k < bt.length(); k++) {
                org.json.JSONObject j = bt.getJSONObject(k);
                bitacora.add(new TramoBitacora(j.getInt("l"), j.getString("d"), j.isNull("h") ? null : j.getString("h"),
                        j.optLong("i"), j.optLong("f")));
            }
            progRestaurado = true;
            progGuardado = s;
        } catch (Exception ignore) {}
    }

    // Lo restaurado de los avisos ya dados (se aplica en onStartCommand en vez de reiniciarlos).
    private boolean progRestaurado = false;
    private int ultLlegandoRestaurado = -99, ultProximaRestaurado = -99;

    /** Registra en la bitácora el avance a 'best': si cambió el servicio (otra línea u ordinario ↔
     *  exprés), cierra el tramo anterior en su última estación y abre uno nuevo. */
    private void actualizarBitacora(List<Planificador.Parada> seq, int best) {
        if (best < 0 || best >= seq.size()) return;
        long ahora = System.currentTimeMillis();
        Planificador.Parada p = seq.get(best);
        if (bitacora.isEmpty()) {
            bitacora.add(new TramoBitacora(p.linea, p.nombre, null, ahora, 0));
            bitUltIdx = best;
            return;
        }
        if (best <= bitUltIdx) return;
        TramoBitacora t = bitacora.get(bitacora.size() - 1);
        if (p.linea != t.linea) {
            String fin = null;
            for (int k = best - 1; k >= 0; k--) if (seq.get(k).linea == t.linea) { fin = seq.get(k).nombre; break; }
            t.hasta = fin != null ? fin : seq.get(best - 1).nombre;
            t.finMs = ahora;
            bitacora.add(new TramoBitacora(p.linea, p.nombre, null, ahora, 0));
        }
        bitUltIdx = best;
    }

    private void limpiarPersistencia() { limpiarPersistencia(this); }
    private static void limpiarPersistencia(android.content.Context c) {
        c.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
                .edit().remove("ruta").remove("prog").remove("base").apply();
    }

    @Override public void onCreate() {
        super.onCreate();
        loc = LocationServices.getFusedLocationProviderClient(this);
        audioManager = (AudioManager) getSystemService(AUDIO_SERVICE);
        crearCanal();
        tts = new TextToSpeech(this, status -> {
            // Callback async de inicialización de TextToSpeech, sin protección hasta ahora.
            try {
                if (status == TextToSpeech.SUCCESS && tts != null) {
                    tts.setLanguage(new Locale("es", "MX"));
                    tts.setAudioAttributes(new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build());               // mismo canal que el tururu, voz audible
                    seleccionarVozFemenina();     // mejor aproximación a "Ximena" con el motor instalado
                    tts.setSpeechRate(0.98f);
                    tts.setPitch(1.05f);          // timbre ligeramente más agudo (femenino)
                    tts.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override public void onStart(String id) {}
                        @Override public void onDone(String id) {
                            if (id != null && id.startsWith(TTS_ARCHIVO_ID)) { handler.post(() -> ttsGrabado(id, true)); return; }
                            handler.post(() -> { try { alTerminarVoz.run(); } catch (Exception ignore) {} });
                        }
                        @Override public void onError(String id) {
                            if (id != null && id.startsWith(TTS_ARCHIVO_ID)) { handler.post(() -> ttsGrabado(id, false)); return; }
                            handler.post(() -> { try { alTerminarVoz.run(); } catch (Exception ignore) {} });
                        }
                    });
                    ttsListo = true;
                }
            } catch (Exception ignore) {}
        });
    }

    /** Apaga el servicio de verdad: limpia persistencia, cierra telemetría y se detiene. Lo llama
     *  ACCION_DETENER directo si no hay voz sonando, o {@link #vozTerminada()} en cuanto la cola
     *  quede vacía (si el usuario salió del recorrido a media reproducción) -- ver detenerPendiente. */
    private void detenerDeVerdad() {
        detenerPendiente = false;
        limpiarPersistencia();
        Telemetria.finalizarRecorrido(this);
        stopSelf();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACCION_DETENER.equals(intent.getAction())) {
            if (vozOcupada) {
                // Deja terminar el aviso en curso (y los que sigan en cola) antes de apagar el
                // servicio del todo, para no cortar a media palabra el último audio al salir del
                // recorrido -- antes se llamaba stopSelf() aquí mismo, de inmediato.
                detenerPendiente = true;
                handler.postDelayed(this::detenerDeVerdad, 15000);   // respaldo si el callback no llega
            } else {
                detenerDeVerdad();
            }
            return START_NOT_STICKY;
        }
        // Proceso revivido por el SO (intent null) sin la ruta en memoria: recárgala del disco.
        boolean revivido = false;
        if (paradas == null) {
            if (!restaurar()) { limpiarPersistencia(); stopSelf(); return START_NOT_STICKY; }
            revivido = true;
        }
        activo = true;
        ultVoz = -99; ultLlegando = -99; ultProxima = -99; afectacionAvisada = false;
        if (revivido && progRestaurado) {
            // El SO mató la app a media ruta: se retoma donde iba, sin repetir los avisos (llegadas,
            // correspondencias, conexiones y transbordos) que ya habían sonado.
            ultLlegando = ultLlegandoRestaurado; ultProxima = ultProximaRestaurado;
        } else {
            progGuardado = null;
        }
        estSeguida = -99; distMin = Float.MAX_VALUE; finalizado = false;
        corresPendienteIdx = -1;   // nuevo recorrido (o reinicio tras revivir): sin candidato pendiente
        corresPendienteCiclos = 0;
        reanclajeCandidatoPendiente = -1;
        permanenciaIdx = -1; permanenciaRota = false; visitada = null;
        reiniciarDetector();
        Notification n = construir(getString(R.string.recorrido_ubicando), "", null, "", null, "", null, "", "", 0, 0, 0, 0);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(ID, n);
            }
        } catch (Exception e) {
            // El SO puede negar el inicio en primer plano -- nunca debe tumbar la app, solo
            // cancela el recorrido en vez de dejar la excepción subir.
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.onStartCommand", String.valueOf(e));
            limpiarPersistencia();
            stopSelf();
            return START_NOT_STICKY;
        }
        pedirUbicacion();
        return START_STICKY;
    }

    /** Al cerrar/deslizar la app de recientes, el recorrido sigue en segundo plano (no se detiene). */
    @Override public void onTaskRemoved(Intent rootIntent) {
        if (activo && !finalizado) {
            pedirUbicacion();   // reasegura el stream de ubicación aunque la UI ya no exista
        }
    }

    /**
     * Pide actualizaciones de ubicación CONTINUAS (alta precisión), en vez de un fix por ciclo. El GPS
     * entrega en cuanto tiene una lectura, igual que Google Maps, así el puntero y la detección Haversine
     * de la estación se refrescan sin retraso. Arranca en cadencia RÁPIDA (~1 s) porque aún no se conoce
     * la distancia a la próxima parada; procesar() la ajusta cada fix según {@link #CADENCIA_LEJOS_M}.
     */
    @SuppressLint("MissingPermission")
    private void pedirUbicacion() {
        if (recibiendo || !tienePermiso()) return;
        recibiendo = true;
        aplicarCadencia(true);
    }

    /** Cambia la frecuencia de las actualizaciones de ubicación entre RÁPIDA (~1 s / mín 0.5 s, igual que
     *  antes) y RELAJADA (~3 s / mín 2 s) según qué tan lejos esté la próxima parada a anunciar. El GPS de
     *  alta precisión encendido de forma continua es lo que más batería consume y calienta el equipo en
     *  recorridos largos; relajar la cadencia mientras se está a media cuadra de cualquier parada ahorra
     *  batería sin afectar el aviso "casi instantáneo" (que solo necesita la cadencia rápida cerca de la
     *  parada, momento en el que ya se vuelve a activar). Solo re-registra el request si el modo cambió,
     *  para no pedirle de más al proveedor de ubicación en cada fix. */
    @SuppressLint("MissingPermission")
    private void aplicarCadencia(boolean rapida) {
        if (loc == null || !tienePermiso()) return;
        if (cadenciaIniciada && rapida == cadenciaRapida) return;   // ya está en ese modo: no re-registrar
        cadenciaRapida = rapida;
        cadenciaIniciada = true;
        long intervalo = rapida ? INTERVALO_MS : INTERVALO_LEJOS_MS;
        long minIntervalo = rapida ? 500L : 2000L;
        LocationRequest req = new LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, intervalo)
                .setMinUpdateIntervalMillis(minIntervalo)
                .setMaxUpdateDelayMillis(intervalo)
                .build();
        loc.requestLocationUpdates(req, locCb, Looper.getMainLooper());
    }

    @SuppressLint("MissingPermission")
    private void ciclo() {
        try {
            if (!ciclando && paradas != null && tienePermiso()) {
                ciclando = true;
                loc.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                        .addOnSuccessListener(this::procesar)
                        .addOnFailureListener(e -> ciclando = false);
            }
        } catch (RuntimeException e) {   // p. ej. permiso revocado justo entre tienePermiso() y la llamada
            ciclando = false;
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.ciclo", String.valueOf(e));
        } finally {
            handler.postDelayed(tick, INTERVALO_MS);
        }
    }

    private java.util.List<com.google.android.gms.maps.model.LatLng> ivPlataformas;

    /** Las 4 plataformas de Indios Verdes (Metrobús L1/L7, Mexibús L4, Mexicable L2), cacheadas. */
    private java.util.List<com.google.android.gms.maps.model.LatLng> plataformasIV() {
        if (ivPlataformas != null) return ivPlataformas;
        java.util.List<com.google.android.gms.maps.model.LatLng> ls = new java.util.ArrayList<>();
        try {
            java.util.List<Linea> todas = new java.util.ArrayList<>(GtfsRepository.getLineas(this));
            todas.addAll(GtfsRepository.getMexibus(this));
            for (Linea li : todas)
                for (Estacion e : li.estaciones)
                    if (Planificador.norm(e.nombre).contains("indios verdes")) ls.add(e.posicion);
        } catch (Exception ignore) {}
        ivPlataformas = ls;
        return ls;
    }

    /** Distancia a la parada. En Indios Verdes cada andén tiene una ZONA de cobertura (corredor A→B): se
     *  mide contra el segmento para cubrir toda su longitud; en CEDA Ecatepec (Central de Abastos, su
     *  propio corredor más angosto, ver {@link Planificador#distanciaCedaEcatepec}) igual; en el resto,
     *  contra el punto (p.pos). Las estaciones de "andén largo" (p. ej. Puente de Fierro L4) YA cubren
     *  la plataforma completa por el radio ampliado de {@link #ANDEN_LARGO_M}, así que no hace falta un
     *  punto de acceso peatonal adicional aquí (se quitó: cubría solo una estación y de forma puntual,
     *  en vez de resolverlo con un radio que sirva para todas). */
    private double distParada(android.location.Location l, Planificador.Parada p) {
        double dz = Planificador.distanciaZona(p, l.getLatitude(), l.getLongitude());
        if (dz >= 0) return dz;
        double dc = Planificador.distanciaCedaEcatepec(p, l.getLatitude(), l.getLongitude());
        if (dc >= 0) return dc;
        double da = Planificador.distanciaAndenMxb(p, l.getLatitude(), l.getLongitude(), rumbo(l));
        if (da >= 0) return da;
        return haversine(l.getLatitude(), l.getLongitude(), p.pos.latitude, p.pos.longitude);
    }

    /** Distancia mínima recorrida dentro del trazo (tras la correspondencia, sumando tramos entre
     *  paradas consecutivas) para dar por hecho que ya vas en él y saltar el aviso a esa línea. Antes
     *  eran "3 estaciones", pero el espaciado entre estaciones varía mucho entre sistemas (Metrobús
     *  vs. Mexibús L4), así que un umbral de distancia es más consistente. */
    private static final float SALTO_MIN_METROS = 800f;
    // Umbral de REUBICACIÓN: qué tan lejos de una parada de OTRA línea de la ruta puede estar tu GPS
    // para considerar que estás viajando en ella. Antes (RADIO_ENLACE_M=700) esto se medía CONTRA EL
    // PUNTO DE ENLACE fijo (seq.get(inicio), donde la ruta aborda ese trazo) en vez de contra la propia
    // parada candidata: con 2 líneas (A→B) alcanzaba a colar por geometría (abordar B poco después del
    // enlace A→B todavía cae, por casualidad, dentro de esos 700 m del enlace), pero con 3+ líneas
    // (A→B→C) la combinación era imposible de cumplir a la vez que SALTO_MIN_METROS: ya ≥800 m DENTRO
    // de C (tras el enlace B→C) tu posición real deja de estar a 700 m del enlace B→C, así que el
    // reanclaje nunca encontraba C (se quedaba clavado en A/B). El radio se mide ahora contra la propia
    // parada candidata (ya es, por construcción, una parada real y planificada de esa línea), lo que
    // además cubre ir sin detenerse justo sobre el nombre de una estación (unidad en movimiento).
    private static final float RADIO_REUBICACION_M = 900f;
    // Cuánto debe MEJORAR un candidato de otra línea sobre la posición actual (distBestActual) para
    // que valga la pena saltar -- sin esto, "estar a <900 m de otra línea" podía ganar aunque el
    // usuario siguiera mucho mejor ubicado en su línea actual (p. ej. L4 en la zona de Puente de
    // Fierro, a <10 m de su parada real, saltando a UPE de Mexibús L2 -- ambas líneas corren a
    // ~900 m una de otra en ese corredor -- con solo ~18 m de ruido de GPS). 25 m es consistente con
    // el margen de error de GPS que ya usa el resto de este archivo para lo mismo (ver
    // CAMBIO_LINEA_M=15, "se deja un poco más por el error típico del GPS"; COBERTURA_EXTRA_M=20).
    // NO hace que el candidato dependa del punto de enlace/correspondencia (eso era RADIO_ENLACE_M,
    // quitado a propósito en el fix de A→B→C): sigue midiendo contra la propia parada candidata.
    private static final float MARGEN_MEJORA_M = 25f;

    /**
     * Si la ubicación está a ≤{@link #RADIO_REUBICACION_M} de una parada de OTRA línea de la ruta
     * (adelante de {@code best}, respetando el orden de la ruta), Y esa parada representa una
     * mejora real sobre qué tan bien ubicado está el usuario en su línea actual (ver
     * {@link #MARGEN_MEJORA_M}), Y esa parada queda a ≥{@link #SALTO_MIN_METROS} de recorrido
     * dentro de su propio trazo (tras la correspondencia que ya construyó el planificador --
     * descarta la mera primera parada, donde una coincidencia geográfica es más probable), es una
     * candidata válida. Devuelve la MÁS CERCANA de todas las candidatas válidas (de cualquier línea
     * posterior, no solo la siguiente) -- no la más adelantada: si dos líneas distintas de la ruta
     * califican a la vez (p. ej. vas por B pero una parada de C, más adelante en la ruta, también
     * cae dentro del radio), la distancia real es la que distingue en cuál de las dos estás de
     * verdad. Si ninguna califica, devuelve {@code best}. EXCEPCIÓN: si el GPS está geográficamente
     * CERCA (≤{@link #RADIO_REUBICACION_M}) del primer punto de transbordo real (ver
     * {@code Parada#transbordo}) todavía sin anunciar, el reanclaje NO considera ninguna candidata en
     * o más allá de él -- primero debe sonar la llegada a ESE punto (p. ej. Puente de Fierro, Indios
     * Verdes). Lejos de ese punto no aplica (es el caso legítimo de "te subiste directo" más adelante
     * en esta misma ruta, sin pasar nunca por esa correspondencia).
     */
    private int reanclarOtraLinea(android.location.Location l, List<Planificador.Parada> seq, int best) {
        int mejor = best;
        double mejorDist = Double.MAX_VALUE;
        int trazoBest = seq.get(best).linea;                          // trazo = servicio (ordinario≠exprés≠ramal)
        // Qué tan bien ajustado está 'best' AHORA MISMO, con la misma función que se usa para
        // evaluar a los candidatos (consistente con el manejo de "zona" de Indios Verdes).
        double distBestActual = distParada(l, seq.get(best));
        // Defecto real confirmado en dispositivo: una lectura de GPS puntual mala podía ganar la
        // comparación de distancia contra un punto de transbordo REAL (transbordo=true -- el nodo
        // donde la ruta ABORDA la otra línea, p. ej. Puente de Fierro, Indios Verdes) todavía sin
        // anunciar, saltando de largo esa parada -y cualquier otra de su propio trazo antes del
        // salto, p. ej. "Casa de Morelos"- directo a una parada mucho más adelante (p. ej. "UPE").
        // Se ubica el PRIMER transbordo así (si lo hay): si el GPS está cerca de él (≤
        // RADIO_REUBICACION_M -- genuinamente podrías estar ahí mismo, es la zona donde el ruido de
        // GPS causa el salto falso), se descartan todas las candidatas en o más allá. Lejos de él, NO
        // se restringe: ese es el caso legítimo en que te subiste directo más adelante en la ruta sin
        // pasar nunca por esa correspondencia (reanclaje general, la razón de ser de esta función).
        //
        // Defecto real confirmado (viaje real): esta misma protección se queda atorada si el
        // recorrido arranca YA de pie en el andén de un punto de transbordo real (p. ej. iniciar la
        // app ya en Indios Verdes, con una ruta Bosques del Valle→IPN) -- nunca se va a "llegar" a
        // ese transbordo por el camino normal (el usuario jamás viajó el tramo Mexibús), así que
        // ultLlegando nunca lo alcanza y el límite se queda clavado para siempre. Esta protección
        // solo tiene sentido A MITAD DE VIAJE (vas acercándote de verdad por la línea anterior); al
        // INICIAR el recorrido (avanceMin==0, nada anunciado aún) no aplica -- el salto sigue
        // pasando por la confirmación normal de 2 ciclos de reanclarOtraLinea() (más abajo, en su
        // único llamador), así que no se vuelve menos estricto contra ruido de GPS puntual.
        boolean inicioDelRecorrido = avanceMin == 0 && ultLlegando == -99;
        int limite = seq.size();
        if (!inicioDelRecorrido) {
            for (int k = best + 1; k < seq.size(); k++) {
                if (seq.get(k).transbordo && ultLlegando < k) {
                    if (distParada(l, seq.get(k)) <= RADIO_REUBICACION_M) limite = k;
                    break;
                }
            }
        }
        for (int j = best + 1; j < limite; j++) {
            Planificador.Parada pj = seq.get(j);
            if (pj.linea == trazoBest) continue;                       // mismo trazo/servicio que el actual: no aplica
            double d = distParada(l, pj);
            if (d > RADIO_REUBICACION_M) continue;                     // no estás cerca de esa parada
            if (d >= distBestActual - MARGEN_MEJORA_M) continue;        // no es una mejora real sobre 'best'
            // 'inicio' = primer índice de la racha de ESE trazo que termina en j (el nodo donde la ruta
            // ABORDA ese trazo: el propio punto de correspondencia/conexión/transbordo que construyó el
            // planificador). Se compara el nº de servicio (no baseLinea) para que ORDINARIO↔EXPRÉS
            // también cuente como cambio de trazo.
            int inicio = j;
            for (int k = j; k >= 0 && seq.get(k).linea == pj.linea; k--) inicio = k;
            if (distanciaTrazo(seq, inicio, j) < SALTO_MIN_METROS) continue;
            // Otro servicio de la MISMA línea (ordinario↔exprés, L4 Norte↔Sur): comparten andenes, así
            // que estar cerca de una parada no prueba en cuál vas. Se exige continuidad estación a
            // estación: haber pasado también por la parada ANTERIOR de ese servicio (no la de
            // abordaje, que es la misma estación donde cambias).
            if (claveServicio(pj.linea) == claveServicio(trazoBest) || baseLinea(pj.linea) == baseLinea(trazoBest)) {
                if (j - 1 <= inicio || visitada == null || !visitada[j - 1]) continue;
            }
            if (d < mejorDist) { mejor = j; mejorDist = d; }           // la candidata válida más cercana
        }
        return mejor;
    }

    /** ¿La ubicación está sobre el trazo de la línea de {@code p}, alrededor de esa estación? true si la
     *  línea no tiene trazo cargado (no se puede verificar: se deja como antes). false si la lectura
     *  es demasiado imprecisa para decidir. */
    private boolean sobreTrazo(android.location.Location l, Planificador.Parada p) {
        if (l.hasAccuracy() && l.getAccuracy() > PRECISION_TRAZO_M) return false;
        Linea ln;
        try { ln = GtfsRepository.porNumero(this, p.linea); } catch (Exception e) { ln = null; }
        if (ln == null || ln.ruta == null || ln.ruta.size() < 2) return true;
        com.google.android.gms.maps.model.LatLng yo = new com.google.android.gms.maps.model.LatLng(l.getLatitude(), l.getLongitude());
        double d = ln.distanciaAlTrazoCerca(yo, p.pos, RADIO_TRAZO_ESTACION_M);
        if (d == Double.MAX_VALUE) return true;   // el trazo cargado no pasa por esta estación
        // Algunos andenes quedan algo fuera de su propio trazo (Indios Verdes L1 ~34 m, Calle 6 ~45 m):
        // la tolerancia se mide a partir de lo que ya se separa la estación misma.
        double dEst = ln.distanciaAlTrazoCerca(p.pos, p.pos, RADIO_TRAZO_ESTACION_M);
        double tol = dEst == Double.MAX_VALUE ? TRAZO_NUEVA_M : Math.max(TRAZO_NUEVA_M, dEst + 20.0);
        return d <= tol;
    }

    /** ¿'best' es la estación donde cambias de servicio de la misma línea (ordinario↔exprés, L4
     *  Norte↔Sur) y el cambio aún no se confirma? Si te vas antes de PERMANENCIA_CAMBIO_MS no se sabe
     *  en qué unidad vas: no se anuncia "próxima" hasta que el reanclaje confirme el servicio al pasar
     *  dos estaciones seguidas de él. */
    private boolean cambioMismaEstacionPendiente(List<Planificador.Parada> seq, int best) {
        if (best + 1 >= seq.size()) return false;
        int tc = tipoCambio(seq, best + 1);
        return cambioDeUnidad(tc) && mismaEstacion(seq.get(best), seq.get(best + 1));
    }

    /** Distancia recorrida (m) sumando los tramos entre paradas consecutivas de 'inicio' a 'j'. */
    private static double distanciaTrazo(List<Planificador.Parada> seq, int inicio, int j) {
        double d = 0;
        for (int k = inicio; k < j; k++) {
            com.google.android.gms.maps.model.LatLng a = seq.get(k).pos, b = seq.get(k + 1).pos;
            if (a != null && b != null) d += haversine(a.latitude, a.longitude, b.latitude, b.longitude);
        }
        return d;
    }

    /** Envoltura de {@link #procesarInterno}: se llama en CADA fix de GPS de un recorrido activo
     *  (navegación en primer plano), así que una excepción sin atrapar aquí mataría la app a media
     *  ruta. Cualquier falla se registra y se descarta -- el siguiente fix de GPS simplemente
     *  reintenta desde cero, en vez de tumbar el servicio. */
    private void procesar(android.location.Location l) {
        try {
            procesarInterno(l);
        } catch (Throwable t) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.procesar", String.valueOf(t));
        }
        try {
            detectarServicioEquivocado(l);
        } catch (Throwable t) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.detectarServicio", String.valueOf(t));
        }
        try {
            List<Planificador.Parada> seq = paradas;
            if (seq != null && !finalizado) {
                actualizarBitacora(seq, actualIdx);
                guardarProgreso();   // solo escribe si cambió algo (estación, avisos dados, bitácora)
            }
        } catch (Throwable t) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.guardarProgreso", String.valueOf(t));
        }
    }

    // ============================================================
    // UNIDAD EQUIVOCADA (ordinario <-> exprés de Mexibús)
    // ============================================================
    // Si el tramo actual es ordinario (101-104) y la unidad pasa DE LARGO dos estaciones seguidas
    // que el exprés no atiende, vas en un exprés; si el tramo es exprés (121-124) y la unidad SE
    // DETIENE en dos estaciones seguidas que el exprés no atiende, vas en un ordinario. En ese caso
    // se avisa por voz y se recalcula el recorrido con el servicio en el que de verdad vas, desde la
    // siguiente estación de ese servicio hasta tu destino (el planificador decide si luego hay que
    // cambiar de servicio). Solo cuentan las estaciones del tramo actual y solo si entre una y otra
    // la unidad de verdad avanzó (para no confundir caminar en un andén con ir a bordo).

    /** Radio (m) para considerar que la unidad está pasando por una estación. */
    static final float DET_RADIO_M = 60f;
    /** Al alejarse más de esto de la estación se clasifica el paso (paró / pasó de largo). */
    static final float DET_SALIDA_M = 100f;
    /** "Paró": al menos este tiempo dentro del radio a menos de DET_VEL_PARADA_MS. */
    static final long DET_PARADA_MS = 8000L;
    static final float DET_VEL_PARADA_MS = 1.5f;
    /** "Pasó de largo": nunca bajó de esta velocidad dentro del radio. */
    static final float DET_VEL_PASO_MS = 3f;
    /** Velocidad que demuestra que vas a bordo (no caminando) entre una estación y otra. */
    static final float DET_VEL_A_BORDO_MS = 6f;
    static final int DET_ESTACIONES = 2;
    // Segunda señal (líneas con pocas estaciones que el exprés se salta): TIEMPO contra DISTANCIA a
    // bordo. Con el modelo del planificador (6 m/s + lo que cuesta cada parada), cada estación que
    // el exprés se salta le ahorra ~DET_SEG_POR_PARADA. Si el tiempo real queda más cerca del modelo
    // del OTRO servicio, basta UNA estación (en vez de dos) para avisar. Por sí sola no decide: el
    // tráfico mueve el tiempo más que eso.
    static final double DET_VEL_MODELO_MS = 6.0;
    static final double DET_SEG_POR_PARADA = 35.0;   // frenar + abrir/cerrar + arrancar
    static final double DET_DIST_MIN_M = 1500.0;

    /** La ruta que el recorrido recalculó por ir en el servicio equivocado (null = la planeada). La
     *  lee el mapa para redibujarse; se limpia al iniciar un recorrido nuevo. */
    public static volatile Planificador.Ruta rutaRecalculada = null;
    /** La ruta COMPLETA que se está siguiendo (la que trazó el usuario o la última bitácora unida): la
     *  pone quien inicia el recorrido. Sirve para que el recálculo conserve de inicio a fin lo ya
     *  recorrido y con qué servicio (ver Planificador.unirConRecorrido). */
    public static volatile Planificador.Ruta rutaBase = null;

    /** Un tramo de la BITÁCORA del viaje: con qué servicio (línea interna: 102 = Mexibús L2 ordinario,
     *  122 = su exprés, 1..7 Metrobús…) se fue de qué estación a cuál. {@code hasta} es null mientras
     *  es el tramo en curso. Se guarda en disco hasta que el viaje termina o el usuario lo detiene. */
    public static final class TramoBitacora {
        public volatile int linea;
        public final String desde;
        public volatile String hasta;
        public final long inicioMs;
        public volatile long finMs;
        TramoBitacora(int linea, String desde, String hasta, long inicioMs, long finMs) {
            this.linea = linea; this.desde = desde; this.hasta = hasta; this.inicioMs = inicioMs; this.finMs = finMs;
        }
    }
    /** Bitácora del viaje en curso (servicios tomados, estación inicial y final de cada uno). */
    public static final java.util.List<TramoBitacora> bitacora = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static volatile int bitUltIdx = -1;   // último índice de la secuencia ya registrado en la bitácora

    private String detEstacion = null;          // estación por la que va pasando la unidad
    private long detDesdeMs = 0, detParadoMs = 0, detUltimoMs = 0;
    private float detVelMin = Float.MAX_VALUE;
    private float detVelMaxEntre = 0f;          // velocidad máx. desde la última estación clasificada
    private int detConteo = 0;
    private int detTramoInicio = -1;            // tramo al que pertenece el conteo
    private boolean detRecalculando = false;
    private long detAbordoMs = 0;               // primer momento visto a bordo en este tramo
    private double detAbordoDist = -1;          // posición sobre el trazo del ordinario en ese momento

    private void reiniciarDetector() {
        detEstacion = null; detDesdeMs = 0; detParadoMs = 0; detUltimoMs = 0;
        detVelMin = Float.MAX_VALUE; detVelMaxEntre = 0f; detConteo = 0; detTramoInicio = -1;
        detAbordoMs = 0; detAbordoDist = -1;
    }

    /** ¿El tiempo a bordo desde que empezó el tramo se parece más al del OTRO servicio que al del
     *  planeado? Compara contra el modelo del planificador: (distancia / 6 m/s) + 35 s por cada
     *  estación donde para el servicio. null si aún no hay recorrido suficiente para opinar. */
    private Boolean tiempoPareceDelOtro(Linea lOrd, java.util.Set<String> delExpres, boolean planOrdinario,
                                        double distAhora, long ahora) {
        if (detAbordoMs <= 0 || detAbordoDist < 0) return null;
        double d = Math.abs(distAhora - detAbordoDist);
        if (d < DET_DIST_MIN_M) return null;
        double lo = Math.min(detAbordoDist, distAhora), hi = Math.max(detAbordoDist, distAhora);
        int todas = 0, soloOrd = 0;
        for (Estacion e : lOrd.estaciones) {
            if (e.soloMapa) continue;
            double de = lOrd.distanciaEn(e.posicion);
            if (de <= lo || de >= hi) continue;
            todas++;
            if (!delExpres.contains(Planificador.norm(Planificador.sinMxb(e.nombre)))) soloOrd++;
        }
        if (soloOrd == 0) return null;   // en ese tramo ambos servicios paran igual: no distingue
        double base = d / DET_VEL_MODELO_MS;
        double tOrd = base + DET_SEG_POR_PARADA * todas, tExp = base + DET_SEG_POR_PARADA * (todas - soloOrd);
        double t = (ahora - detAbordoMs) / 1000.0;
        boolean pareceExpres = Math.abs(t - tExp) < Math.abs(t - tOrd);
        return planOrdinario == pareceExpres;
    }

    private void detectarServicioEquivocado(android.location.Location l) {
        List<Planificador.Parada> seq = paradas;
        if (l == null || seq == null || seq.isEmpty() || detRecalculando || finalizado) return;
        int best = Math.max(0, Math.min(actualIdx, seq.size() - 1));
        int ln = seq.get(best).linea;
        boolean planOrdinario = ln >= 101 && ln <= 104, planExpres = ln >= 121 && ln <= 124;
        if (!planOrdinario && !planExpres) { reiniciarDetector(); return; }
        // Tramo actual: paradas consecutivas con el mismo servicio.
        int ini = best, fin = best;
        while (ini > 0 && seq.get(ini - 1).linea == ln) ini--;
        while (fin + 1 < seq.size() && seq.get(fin + 1).linea == ln) fin++;
        if (ini != detTramoInicio) { reiniciarDetector(); detTramoInicio = ini; }
        int ord = planOrdinario ? ln : ln - 20, exp = ord + 20;
        Linea lOrd = GtfsRepository.porNumero(this, ord), lExp = GtfsRepository.porNumero(this, exp);
        if (lOrd == null || lExp == null || lOrd.estaciones.isEmpty() || lExp.estaciones.isEmpty()) return;

        float vel = l.hasSpeed() ? l.getSpeed() : -1f;
        long ahora = l.getTime() > 0 ? l.getTime() : System.currentTimeMillis();
        if (vel > detVelMaxEntre) detVelMaxEntre = vel;
        com.google.android.gms.maps.model.LatLng yo = new com.google.android.gms.maps.model.LatLng(l.getLatitude(), l.getLongitude());
        double distAhora = lOrd.distanciaEn(yo);
        if (detAbordoMs <= 0 && vel >= DET_VEL_A_BORDO_MS) { detAbordoMs = ahora; detAbordoDist = distAhora; }

        // Estaciones del ordinario que el exprés NO atiende, entre el inicio y el fin del tramo.
        int ia = Horarios.idxEnLinea(lOrd, seq.get(ini).nombre), ib = Horarios.idxEnLinea(lOrd, seq.get(fin).nombre);
        if (ia < 0 || ib < 0) return;
        java.util.Set<String> delExpres = new java.util.HashSet<>();
        for (Estacion e : lExp.estaciones) delExpres.add(Planificador.norm(Planificador.sinMxb(e.nombre)));
        Estacion cerca = null;
        double dCerca = Double.MAX_VALUE;
        for (int k = Math.min(ia, ib) + 1; k < Math.max(ia, ib); k++) {
            Estacion e = lOrd.estaciones.get(k);
            if (e.soloMapa || delExpres.contains(Planificador.norm(Planificador.sinMxb(e.nombre)))) continue;
            double d = Linea.distancia(e.posicion, yo);
            if (d < dCerca) { dCerca = d; cerca = e; }
        }

        if (detEstacion != null) {
            Estacion actual = null;
            for (Estacion e : lOrd.estaciones) if (e.nombre.equals(detEstacion)) { actual = e; break; }
            double dAct = actual != null ? Linea.distancia(actual.posicion, yo) : Double.MAX_VALUE;
            if (dAct <= DET_SALIDA_M) {   // sigue pasando por la misma estación
                if (vel >= 0 && vel < detVelMin) detVelMin = vel;
                if (vel >= 0 && vel < DET_VEL_PARADA_MS && detUltimoMs > 0) detParadoMs += ahora - detUltimoMs;
                detUltimoMs = ahora;
                return;
            }
            // Salió: clasificar el paso.
            boolean paro = detParadoMs >= DET_PARADA_MS;
            boolean deLargo = !paro && detVelMin != Float.MAX_VALUE && detVelMin >= DET_VEL_PASO_MS;
            boolean equivocado = planOrdinario ? deLargo : paro;
            boolean correcto = planOrdinario ? paro : deLargo;
            if (equivocado) detConteo++;
            else if (correcto) detConteo = 0;
            detEstacion = null;
            detVelMaxEntre = 0f;
            // Una sola estación basta si además el tiempo a bordo apunta al otro servicio.
            boolean confirmaTiempo = equivocado && detConteo == 1
                    && Boolean.TRUE.equals(tiempoPareceDelOtro(lOrd, delExpres, planOrdinario, distAhora, ahora));
            if (detConteo >= DET_ESTACIONES || confirmaTiempo) {
                detConteo = 0;
                recalcularPorServicio(planOrdinario ? exp : ord, seq, ini, fin, yo);
                return;
            }
        }
        if (cerca != null && dCerca <= DET_RADIO_M) {
            // Entra a una estación: solo cuenta si desde la anterior se vio la unidad en marcha (a bordo).
            if (detConteo > 0 && detVelMaxEntre < DET_VEL_A_BORDO_MS) detConteo = 0;
            detEstacion = cerca.nombre;
            detDesdeMs = ahora; detUltimoMs = ahora; detParadoMs = 0;
            detVelMin = vel >= 0 ? vel : Float.MAX_VALUE;
        }
    }

    /** Avisa y recalcula el recorrido con el servicio {@code real} (ordinario o exprés) desde la
     *  siguiente estación de ese servicio, en la dirección del tramo, hasta el destino final. */
    private void recalcularPorServicio(int real, List<Planificador.Parada> seq, int iniTramo, int finTramo,
                                       com.google.android.gms.maps.model.LatLng yo) {
        boolean expres = real >= 121;
        String tipo = getString(expres ? R.string.servicio_express : R.string.servicio_ordinario);
        sonarYHablar(getString(R.string.voz_servicio_equivocado, tipo), real);
        Linea l = GtfsRepository.porNumero(this, real);
        Planificador.Parada destino = seq.get(seq.size() - 1);
        if (l == null || l.estaciones.isEmpty()) return;
        // Dirección del tramo sobre el trazo del servicio real y la siguiente estación de ese servicio.
        double dYo = l.distanciaEn(yo), dFin = l.distanciaEn(seq.get(finTramo).pos);
        boolean adelante = dFin >= dYo;
        Estacion origen = null;
        double mejor = Double.MAX_VALUE;
        for (Estacion e : l.estaciones) {
            if (e.soloMapa) continue;
            double de = l.distanciaEn(e.posicion), gap = adelante ? de - dYo : dYo - de;
            if (gap > 20 && gap < mejor) { mejor = gap; origen = e; }
        }
        if (origen == null) return;
        final String origenNombre = origen.nombre;
        final android.content.Context app = getApplicationContext();
        final java.util.Map<Integer, Boolean> pref = new java.util.HashMap<>();
        pref.put(expres ? real - 20 : real, expres);
        detRecalculando = true;
        new Thread(() -> {
            Planificador.Ruta r = null;
            try {
                r = Planificador.calcularPermitiendoCambioServicio(app, origenNombre, destino.nombre, real, destino.linea, pref);
            } catch (Throwable t) {
                Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "RecorridoService.recalcularPorServicio", String.valueOf(t));
            }
            // Bitácora de inicio a fin: lo ya recorrido (con el servicio real) + lo recalculado.
            Planificador.Ruta completa = null;
            Planificador.Ruta base = rutaBase;
            if (r != null && base != null && base.secuencia == seq) {
                try { completa = Planificador.unirConRecorrido(app, base, iniTramo, real, r); }
                catch (Throwable t) {
                    Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "RecorridoService.unirConRecorrido", String.valueOf(t));
                }
            }
            final Planificador.Ruta ruta = completa != null ? completa : r;
            final int desde = completa != null ? iniTramo : 0;
            handler.post(() -> {
                detRecalculando = false;
                if (!activo || finalizado) return;
                if (ruta == null || ruta.secuencia.isEmpty()) {
                    // Sin recalcular: al menos se dice cuál es la siguiente estación del servicio real,
                    // para no dejar a la persona sin saber dónde para la unidad.
                    java.util.List<Fragmento> f = new java.util.ArrayList<>();
                    f.add(Fragmento.comun(getString(vozTxt(R.string.voz_proxima_prefijo, R.string.voz_proxima_ximena_prefijo, real))));
                    f.add(Fragmento.estacion(Locuciones.nom(origenNombre)));
                    sonarYHablarFragmentos(f, real);
                    return;
                }
                aplicarRutaRecalculada(ruta, desde, origenNombre);
            });
        }, "recalcular-servicio").start();
    }

    /** Cambia el recorrido en curso a {@code r} sin detener el servicio (mismo reinicio de estado que
     *  un recorrido nuevo, pero sin volver a anunciar el abordaje). */
    private void aplicarRutaRecalculada(Planificador.Ruta r, int desde, String origenNombre) {
        java.util.List<String> terms = new java.util.ArrayList<>();
        if (r.instrucciones != null) for (Planificador.Instruccion ins : r.instrucciones) terms.add(ins.terminal);
        terminalesTramo = terms;
        paradas = r.secuencia;
        terminal = r.secuencia.get(r.secuencia.size() - 1).nombre;
        // Con la bitácora completa, el avance arranca en el tramo actual (lo anterior ya se recorrió).
        avanceMin = Math.max(0, Math.min(desde, r.secuencia.size() - 1));
        actualIdx = avanceMin; servicioAnunciado = true;
        ultVoz = -99; ultLlegando = -99; ultProxima = -99;
        estSeguida = -99; distMin = Float.MAX_VALUE;
        corresPendienteIdx = -1; corresPendienteCiclos = 0; reanclajeCandidatoPendiente = -1;
        permanenciaIdx = -1; permanenciaRota = false; visitada = null;
        reiniciarDetector();
        // Bitácora: el tramo en curso se hizo en realidad en el servicio detectado.
        if (!bitacora.isEmpty() && r.secuencia.size() > avanceMin) {
            TramoBitacora t = bitacora.get(bitacora.size() - 1);
            if (t.hasta == null) t.linea = r.secuencia.get(avanceMin).linea;
        }
        bitUltIdx = avanceMin;
        persistir(this);
        rutaRecalculada = r;
        rutaBase = r;
        CitiActivity.trayecto = r;
        guardarBase(this);
        progGuardado = null;
        guardarProgreso();   // el mapa del estilo CITI dibuja este trayecto
        anunciarProximaTrasCambio(r.secuencia, origenNombre);
    }

    /** Tras el aviso de servicio equivocado ("vas en servicio exprés…") vuelve a decir la PRÓXIMA
     *  estación del servicio real: sin esto, la siguiente estación solo se anunciaba al salir de la
     *  próxima parada y la persona quedaba sin saber dónde se detiene la unidad (el exprés se salta
     *  estaciones). Se marca como ya anunciada para que el flujo normal no la repita y la llegada a
     *  esa estación sí suene. */
    private void anunciarProximaTrasCambio(List<Planificador.Parada> seq, String origenNombre) {
        int proxIdx = -1;
        for (int i = avanceMin; i < seq.size(); i++)
            if (seq.get(i).nombre.equals(origenNombre)) { proxIdx = i; break; }
        if (proxIdx < 0) proxIdx = Math.min(seq.size() - 1, avanceMin + 1);
        int last = seq.size() - 1;
        boolean prepararse = proxIdx + 1 <= last && seq.get(proxIdx + 1).transbordo;
        ultProxima = proxIdx;
        ultLlegando = proxIdx - 1;
        distAvisoIdx = proxIdx;
        distAvisoHecho = 0;
        if (ultimaPos != null) {
            android.location.Location aqui = new android.location.Location("recalculo");
            aqui.setLatitude(ultimaPos.latitude);
            aqui.setLongitude(ultimaPos.longitude);
            distAlAnunciarProx = distParada(aqui, seq.get(proxIdx));
        } else distAlAnunciarProx = 0;
        sonarYHablarFragmentos(conConsejo(vozProxima(seq, proxIdx, prepararse), seq, proxIdx), seq.get(proxIdx).linea);
    }

    private void procesarInterno(android.location.Location l) {
        // ========================================================
        // "QUÉ AVISO TOCA": se llama en CADA fix de GPS. Mapa del método:
        // ========================================================
        //   1) Busca la estación más cercana ('best'), pero SOLO hacia adelante
        //      (avanceMin nunca retrocede) para no saltar atrás ni pegarse a un
        //      andén co-ubicado de otra línea antes de la correspondencia.
        //   2) Reglas finas de CAMBIO DE LÍNEA: no brinca a la otra línea hasta
        //      estar físicamente en su andén y haber anunciado la parada previa
        //      (ver los comentarios detallados abajo; casos Indios Verdes / zonas).
        //   3) Anuncia UNA vez la dirección + total de estaciones al iniciar.
        //   4) Detecta "ya pasaste" la estación (te alejaste más de radioCerca()+
        //      COBERTURA_EXTRA_M de tu punto más cercano) y calcula la PRÓXIMA
        //      estación distinta (salta co-ubicadas).
        //   5) Con eso arma y encola los avisos de voz (próxima, llegada, transbordo).
        // Los comentarios largos de cada bloque explican los casos borde REALES
        // (Puente de Fierro, Indios Verdes) que motivaron cada resguardo.
        ciclando = false;
        List<Planificador.Parada> seq = paradas;
        if (l == null || seq == null || seq.isEmpty()) return;
        ultimaPos = new com.google.android.gms.maps.model.LatLng(l.getLatitude(), l.getLongitude());
        revisarVelocidad(l);
        // Búsqueda MONÓTONA hacia adelante: la estación más cercana se busca desde el avance mínimo ya
        // alcanzado, no desde el inicio. Así el recorrido no salta hacia atrás ni se "pega" a una estación
        // co-ubicada de otra línea antes del transbordo (se queda en su línea hasta hacer la correspondencia).
        int best = avanceMin;
        double bd = distParada(l, seq.get(avanceMin));
        if (visitada == null || visitada.length != seq.size()) visitada = new boolean[seq.size()];
        long ahoraMs = l.getTime() > 0 ? l.getTime() : System.currentTimeMillis();
        for (int i = avanceMin; i < seq.size(); i++)
            if (!visitada[i] && distParada(l, seq.get(i)) <= radioCerca(seq.get(i))) visitada[i] = true;
        for (int i = avanceMin + 1; i < seq.size(); i++) {
            Planificador.Parada pi = seq.get(i);
            double d = distParada(l, pi);   // Haversine (Indios Verdes: la más cercana de sus 4 plataformas)
            if (pi.linea != seq.get(best).linea) {
                // Cambio de servicio en la MISMA estación: solo tras PERMANENCIA_CAMBIO_MS seguidos en
                // ella desde el aviso de llegada (ver su declaración). Mientras tanto te quedas en 'best'.
                int tcEst = tipoCambio(seq, i);
                if (cambioDeUnidad(tcEst) && mismaEstacion(seq.get(best), pi)) {
                    boolean dentro = bd <= radioCerca(seq.get(best)) + COBERTURA_EXTRA_M;
                    if (ultLlegando < best) {
                        permanenciaIdx = -1; permanenciaRota = false;
                    } else if (permanenciaIdx != best) {
                        permanenciaIdx = best; permanenciaDesdeMs = ahoraMs; permanenciaRota = !dentro;
                    } else if (!dentro) {
                        permanenciaRota = true;
                    }
                    boolean cumplida = permanenciaIdx == best && !permanenciaRota
                            && ahoraMs - permanenciaDesdeMs >= PERMANENCIA_CAMBIO_MS;
                    if (!cumplida) break;
                }
                // Correspondencia (cambio de línea): el aviso NO cambia a la nueva línea hasta que estás
                // físicamente en su andén. Te aferras a la línea actual mientras caminas la correspondencia.
                // Si es la MISMA estación física (mismo nombre exacto —p. ej. Puente de Fierro L2↔L4, u
                // ordinario↔exprés de la misma base—, O mismo NÚCLEO de nombre a corta distancia —p. ej.
                // "Indios Verdes" Metrobús vs "Indios Verdes (conexión Metrobús L1 y L7)" de Mexibús, que
                // NO son idénticas letra por letra por el paréntesis—), el cambio se permite dentro del
                // radio de LLEGADA (~50 m o más), porque estar en ese andén ya cuenta como haber hecho la
                // correspondencia. Para andenes co-ubicados de nombre REALMENTE distinto se mantiene el
                // umbral estricto (CAMBIO_LINEA_M) para no saltar antes. Se usa coUbicada() (no solo
                // mismaEstacion()) para que el núcleo del nombre también cuente: si solo se exigiera
                // igualdad exacta, Indios Verdes nunca cumplía este radio amplio y el salto dependía del
                // mecanismo más tosco (reanclarOtraLinea, sin la verificación de "ya llegaste antes").
                // No brincar a la otra línea antes de ANUNCIAR la llegada a la parada ACTUAL ('best'): si el
                // andén de la otra línea queda en el camino antes de tu terminal (Indios Verdes sur: el
                // andén de Metrobús L1 está al norte, antes del terminal L4 al sur), el aviso saltaba antes
                // de tiempo. Se exige que la llegada a 'best' YA se haya anunciado (ultLlegando ≥ best); así
                // no basta con que 'best' la roce por cercanía: hay que haber llegado físicamente a ella.
                // Esta verificación por POSICIÓN/ESTADO (no por tiempo) es a propósito: un temporizador fijo
                // no distingue caminar despacio de estar simplemente detenido en otro punto de la ruta.
                // Defecto real confirmado (Indios Verdes): antes se comparaba contra 'i - 1' (la parada
                // ANTERIOR en la secuencia combinada, no 'best' mismo) -- en el caso típico ambas coinciden,
                // pero el aviso de Metrobús seguía sonando sin haber anunciado nunca la llegada a Indios
                // Verdes por Mexibús. El usuario pidió expresamente esperar la llegada de la estación
                // indicada (Mexibús) antes de continuar con la otra línea (Metrobús); 'best' es siempre esa
                // estación indicada, así que comparar contra 'best' es la condición correcta y más estricta.
                boolean alcanzasteAnterior = ultLlegando >= best;
                boolean coloc = coUbicada(pi, seq.get(best));
                // radioCruce() (no radioCerca()): el umbral del CRUCE a 'pi' sí debe cubrir Puente de
                // Fierro L2 con el radio amplio (ver su comentario) -- el aviso normal de "llegando" ahí
                // (más abajo, fuera de este bloque de cambio de línea) usa radioCerca() normal.
                float umbral = coloc ? radioCruce(pi) : CAMBIO_LINEA_M;
                // CORRESPONDENCIA CORTA (excepción controlada, solo para un par ya validado por coUbicada):
                // si la separación FÍSICA real entre ambas plataformas ya excede el radioCerca() de la
                // anterior, 'alcanzasteAnterior' nunca puede volverse cierto por el camino normal -- no es
                // un problema de GPS, es geométricamente imposible. Ahí se acepta la llegada a la plataforma
                // NUEVA en su lugar, confirmada en CORRESP_CORTA_CICLOS_MIN ciclos consecutivos (nunca un
                // solo fix, ver su declaración). Esto NO es
                // un reanclaje general: solo aplica al nodo inmediato siguiente de la propia secuencia de la
                // ruta, y solo si coUbicada() ya certificó que es una correspondencia real.
                boolean imposibleLlegarAnterior = coloc
                        && Linea.distancia(pi.pos, seq.get(best).pos) > radioCerca(seq.get(best));
                // Indios Verdes (4 plataformas) ya NO exige además haber pasado por la zona central que
                // las conecta (eliminado, reporte real del usuario: ese gate retrasaba tanto el cruce que
                // el aviso de "próxima" (Metrobús) y el de "llegando" (Mexibús, cierre del lado viejo)
                // terminaban disparando juntos, en vez de espaciados -- ver el comentario donde vivía
                // esa zona en Planificador.java para el defecto original que intentaba resolver).
                // Defecto real (simulación Bosques del Valle → IPN): sin la zona central, en Indios Verdes la
                // unidad L4 hacia el sur pasa a ~50 m de IV_L1_SALE ANTES de llegar a su propio andén
                // (IV_L4_LLEGA), y esta correspondencia corta disparaba a bordo "Llegando… camina hasta la
                // conexión" ~340 m antes. Solo vale si ya rozaste el andén VIEJO y ahora te ALEJAS de él
                // (caminando el cruce): distMin = lo más cerca que llegaste a 'best'; bd = distancia actual.
                boolean anteriorRozada = estSeguida == best
                        && distMin <= radioCerca(seq.get(best)) + COBERTURA_EXTRA_M
                        && bd > distMin + 15f;
                boolean enNuevaAhora = imposibleLlegarAnterior && anteriorRozada && d <= umbral;
                // Defecto real confirmado (viaje real, Indios Verdes): 2 ciclos seguidos no bastaban --
                // consistente con ruido/multipath del GPS cerca de estructuras elevadas, que puede
                // durar más de 1 ciclo. Se sube a CORRESP_CORTA_CICLOS_MIN=3 ciclos seguidos.
                if (enNuevaAhora && corresPendienteIdx == i) corresPendienteCiclos++;
                else if (enNuevaAhora) corresPendienteCiclos = 1;
                else corresPendienteCiclos = 0;
                boolean alcanzasteNueva = corresPendienteCiclos >= CORRESP_CORTA_CICLOS_MIN;
                corresPendienteIdx = enNuevaAhora ? i : -1;
                // En plataformas con ZONA (p. ej. Indios Verdes): dos andenes co-ubicados por núcleo de
                // nombre pueden ser paralelos y estar a muy poca distancia entre sí (el de ascenso de
                // Metrobús L1 y el de Mexibús L4 quedan a ~30-40 m uno del otro) — bastante MENOS que el
                // radio ancho de zona (ZONA_CERCA_M=70 m). Ese radio por sí solo no alcanza a distinguirlos:
                // estando cómodo en el andén de Metrobús ya caías también dentro del radio de "llegada" de
                // Mexibús, y el aviso de la otra línea sonaba de más, sin haber caminado a su andén. Para
                // este caso se exige ADEMÁS estar más cerca de la zona NUEVA que de la actual.
                boolean zonaAmbigua = coloc && (Planificador.tieneZona(pi) || Planificador.tieneZona(seq.get(best)));
                boolean cruzaZona = !zonaAmbigua || d < distParada(l, seq.get(best));
                // IMPORTANTE: se corta aquí (break) aunque SÍ se cruce la correspondencia. Si se dejara
                // seguir el bucle, la siguiente iteración compararía la parada de ADELANTE (misma línea
                // nueva, p. ej. Nuevo Laredo tras Puente de Fierro en L4) por simple cercanía —sin ningún
                // resguardo de "ya se anunció"— y podía ganar la comparación y quedarse como 'best' EN EL
                // MISMO ciclo. Eso saltaba de largo el propio nodo de correspondencia (Puente de Fierro)
                // sin que su aviso de llegada/transbordo llegara a dispararse nunca: el próximo ciclo ya
                // hablaba de la estación siguiente. Al cortar aquí, este ciclo se queda EN el nodo de
                // correspondencia y el de llegada podrá anunciarlo; recién el siguiente ciclo avanza más.
                // Y además: estás sobre el trazo de la línea nueva (ver TRAZO_NUEVA_M). No aplica a un
                // cambio de servicio de la MISMA línea (mismo corredor: el trazo no distingue nada).
                boolean otraLinea = baseLinea(pi.linea) != baseLinea(seq.get(best).linea);
                boolean enTrazo = !otraLinea || sobreTrazo(l, pi);
                if ((alcanzasteAnterior || alcanzasteNueva) && d <= umbral && cruzaZona && enTrazo) {
                    // Defecto real confirmado (Indios Verdes): el bloque de cruce corta (break) y salta
                    // a la línea nueva ANTES de que el bloque normal de "próxima estación" (más abajo, con
                    // "favor de irte preparando") llegue a ejecutarse para 'best' -- se perdía por
                    // completo, sin importar por cuál de los 2 caminos (alcanzasteAnterior/alcanzasteNueva)
                    // se habilitó el salto. 'i' ES el propio nodo de correspondencia (pi), así que
                    // "próxima: i" con preparación es siempre el aviso correcto antes de saltar; se
                    // anuncia aquí, PRIMERO (antes que la llegada a la línea vieja, si aplica abajo) por
                    // orden lógico: "prepárate" antes de "ya llegaste".
                    // Defecto real confirmado (viaje real, Mexibús L4 Periférico→Indios Verdes): Indios
                    // Verdes es la parada INMEDIATA siguiente a Periférico en la secuencia -- el bloque
                    // NORMAL de "próxima estación" (más abajo) ya la anuncia correctamente apenas sales
                    // de Periférico (con "favor de irte preparando" incluido, porque Indios Verdes YA
                    // tiene correspondencia real con Metrobús). Ese aviso usa el índice del nodo
                    // MEXIBÚS; este bloque usa el índice del nodo METROBÚS -- son DOS nodos de secuencia
                    // distintos para la MISMA estación física (coUbicada), así que "ultProxima != i" por
                    // sí solo no detectaba que ya se había avisado. Se evita repetir si el candidato
                    // anterior YA estaba co-ubicado con este.
                    boolean yaAvisado = ultProxima == i
                            || (ultProxima >= 0 && ultProxima < seq.size() && coUbicada(seq.get(ultProxima), pi));
                    // Cambio de servicio/ruta en la MISMA estación (ordinario↔exprés, L4 Norte↔Sur): ya
                    // estás ahí y la llegada a 'best' ya dijo qué tomar. Antes sonaban además "Próxima
                    // estación: Ecatepec… preparando" y "Llegando a estación: Ecatepec" (3 avisos seguidos).
                    int tcAqui = tipoCambio(seq, i);
                    if (cambioDeUnidad(tcAqui) && mismaEstacion(seq.get(best), pi) && ultLlegando >= best) {
                        yaAvisado = true;
                        ultLlegando = i;
                    }
                    if (!yaAvisado) {
                        // Sin "favor de irte preparando" si ya llegaste al andén anterior: ese aviso ya
                        // dijo qué hacer y aquí vas caminando el cruce (sonaba fuera de lugar).
                        sonarYHablarFragmentos(conConsejo(vozProxima(seq, i, ultLlegando < best), seq, i), seq.get(best).linea);
                    }
                    ultProxima = i;
                    // Caso real confirmado (Indios Verdes, Mexibús→Metrobús): cuando es el camino de
                    // "correspondencia corta" (alcanzasteNueva, NO alcanzasteAnterior) el que habilita el
                    // salto -- p. ej. aquí mismo, IV_L1_SALE queda a ~340 m de IV_L4_LLEGA, más que
                    // radioCerca() (70 m): geométricamente imposible cumplir el camino normal -- la
                    // llegada al andén VIEJO (Mexibús) nunca pasó por la rama normal de abajo (líneas
                    // ~825 en adelante) -- ultLlegando seguía apuntando a una parada anterior, así que su
                    // propio aviso de "llegando a X" + instrucción de bajada (que ya incluye la
                    // correspondencia/conexión con la línea nueva, ver vozLlegada()) nunca sonaba: el
                    // usuario solo escuchaba el aviso del andén NUEVO (Metrobús), nunca el de Mexibús. Se
                    // anuncia aquí explícitamente, antes de saltar, tratando el andén viejo como alcanzado.
                    if (alcanzasteNueva && !alcanzasteAnterior && ultLlegando < best) {
                        ultLlegando = best;
                        Telemetria.registrarEventoEstacion(this, seq.get(best).nombre, seq.get(best).linea, true);
                        // Defecto real confirmado (viaje real, Indios Verdes): se probó omitir este aviso
                        // cuando ya se estaba DENTRO del radio angosto (10 m, radioLlegada()) del andén
                        // NUEVO (Metrobús), asumiendo que sería obvio/redundante -- en la práctica dejaba
                        // la correspondencia SIN NINGÚN cierre audible del lado Mexibús: lo único que se
                        // alcanzaba a oír era el aviso normal de Metrobús (más abajo), nunca el tono/voz de
                        // Mexibús. Se revierte esa condición: el aviso de llegada de Mexibús SIEMPRE suena
                        // aquí, sin importar qué tan cerca ya estés del andén nuevo.
                        hablarLlegadaConSufijo(seq, best);
                    }
                    bd = d; best = i;
                    corresPendienteIdx = -1;   // correspondencia resuelta: limpiar candidato pendiente
                    corresPendienteCiclos = 0;
                }
                break;
            } else if (d < bd) {
                // Solo se avanza a la SIGUIENTE parada por cercanía. Una más adelante solo si ya estás
                // en ella (dentro de su radio). En tramos largos (L1A, circuito L2A, L4 Hidalgo–Alameda
                // Oriente) el camino pasa cerca de estaciones de más adelante o del regreso del circuito:
                // el avance saltaba hasta allá, sin anunciar llegada ni próxima, y los avisos callaban.
                if (i > best + 1 && d > radioCerca(pi)) continue;
                bd = d; best = i;
            }
        }
        // Reanclaje a OTRA línea: si la ubicación ya está claramente sobre una parada de CUALQUIER línea
        // posterior de la ruta (no solo la siguiente -- recorre TODAS las que falten, en orden, y evita
        // retroceder a una ya pasada) a ≥SALTO_MIN_METROS de recorrido dentro de su propio trazo, el
        // aviso salta ahí. Así, si te subiste directo, te saltaste una correspondencia intermedia sin
        // pasar por ella, o la línea previa cerró, el recorrido no queda clavado en una línea anterior.
        int salto = reanclarOtraLinea(l, seq, best);
        if (salto > best) {
            // Nunca se salta con un solo fix: se exige ver la MISMA candidata en dos ciclos
            // consecutivos (ver reanclajeCandidatoPendiente) -- filtra una lectura de GPS puntual
            // mala (defecto real confirmado: rebote/multipath cerca de una correspondencia, p. ej.
            // Puente de Fierro, podía ganar la comparación de distancia una sola vez).
            if (reanclajeCandidatoPendiente == salto) {
                Telemetria.registrarError(this, Telemetria.ERR_REANCLAJE, "RecorridoService.reanclarOtraLinea",
                        "de " + seq.get(best).nombre + " a " + seq.get(salto).nombre);
                best = salto;
                reanclajeCandidatoPendiente = -1;
            } else {
                reanclajeCandidatoPendiente = salto;
            }
        } else {
            reanclajeCandidatoPendiente = -1;
        }

        avanceMin = best;   // nunca retrocede
        actualIdx = best;

        // Aviso ÚNICO al iniciar el recorrido: DIRECCIÓN (terminal del sentido de viaje) + TOTAL de
        // estaciones del viaje; y el servicio elegido (Ordinario/Express, unidad Rosa) si aplica.
        if (!servicioAnunciado) {
            servicioAnunciado = true;
            sonarYHablarFragmentos(avisoAbordajeFragmentos(seq, best), seq.get(best).linea);
        }

        // Mide el acercamiento a la estación más cercana: cuando ya te alejaste más de
        // radioCerca()+COBERTURA_EXTRA_M de tu punto más cercano, se considera que "ya la pasaste"
        // y se anuncia la próxima.
        if (best != estSeguida) { estSeguida = best; distMin = (float) bd; }
        else if (bd < distMin) distMin = (float) bd;

        int last = seq.size() - 1;
        // Fin sobre el punto (≤5 m); Mexibús L4 conserva el radio normal (2 andenes, la unidad rebasa el punto).
        boolean finL4 = seq.get(last).linea == 104 || seq.get(last).linea == 124;
        boolean fin = best >= last && (Planificador.tieneAndenMxb(seq.get(last))
                ? llegaste(l, seq.get(last), bd)
                : bd <= (finL4 ? radioCerca(seq.get(last)) : FIN_M));
        // Próxima estación DISTINTA: salta los andenes CO-UBICADOS del mismo nombre (p. ej. Indios Verdes
        // L4 ↔ Metrobús L1/L7), para no anunciar "próxima Indios Verdes" ni "vas de Indios Verdes a Indios
        // Verdes" ni pisar el aviso de conexión con un "próxima" espurio. PERO no se salta un andén
        // co-ubicado que además esté marcado transbordo=true: ese SÍ es el punto real donde se aborda la
        // correspondencia (p. ej. Puente de Fierro L4, a 284 m real de su copia en L2) y trae su propio
        // texto de "correspondencia con línea X" -saltárselo dejaba el aviso mudo justo en la parada que
        // más importa, anunciando de una vez la SIGUIENTE estación real (San Cristóbal, Nuevo Laredo…).
        int proxIdx = best + 1;
        while (proxIdx < last && coUbicada(seq.get(best), seq.get(proxIdx)) && !seq.get(proxIdx).transbordo)
            proxIdx++;
        if (proxIdx > last) proxIdx = last;
        int antIdx = Math.max(0, proxIdx - 1);     // estación anterior a la próxima
        int postIdx = Math.min(last, proxIdx + 1); // estación posterior a la próxima
        Planificador.Parada prox = seq.get(proxIdx), ant = seq.get(antIdx), post = seq.get(postIdx);

        // Cadencia adaptativa de GPS: cerca de la próxima parada se necesita precisión al segundo para no
        // perder el aviso "casi instantáneo"; lejos (a varias cuadras) se relaja el muestreo para ahorrar
        // batería y no calentar el equipo en tramos largos entre estaciones.
        aplicarCadencia(fin || distParada(l, prox) <= CADENCIA_LEJOS_M);

        String estado;
        if (fin) {
            estado = getString(R.string.recorrido_llegaste, vis(seq.get(best)));
        } else if (prox.transbordo) {
            estado = getString(R.string.recorrido_transborda, vis(prox), Planificador.etiquetaLineaCortaPub(prox.linea));
        } else {
            estado = getString(R.string.recorrido_vas, vis(seq.get(best)), vis(prox));
        }

        // notificación (diseño propio): anterior · PRÓXIMA · posterior (sin MXB, con nº si el nombre se repite)
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) nm.notify(ID, construir(vis(prox), estado, pico(prox),
                vis(ant), pico(ant), vis(post), pico(post),
                vis(seq.get(0)), vis(seq.get(last)), seq.get(best).color, prox.linea,
                ant.linea, post.linea));

        // VOZ (precedida del "tururu"): al ARRIBAR a la estación dice "Llegando a estación: X"; si es
        // transbordo añade "Transbordo con Línea #"; si es terminal, "nadie debe permanecer a bordo"; y
        // de forma aleatoria un consejo. Al pasar la estación (ya te alejaste radioCerca()+
        // COBERTURA_EXTRA_M), anuncia la próxima.
        if (fin) {
            // Ruta terminada: aviso "última estación de tu recorrido" y, al TERMINAR ese audio, se
            // finaliza el servicio automáticamente (con un tope de respaldo por si la voz fallara).
            if (!finalizado) {
                finalizado = true;
                ultVoz = best;
                ultLlegando = best;
                corresPendienteIdx = -1;   // recorrido terminado: sin candidato pendiente
                corresPendienteCiclos = 0;
                limpiarPersistencia();   // llegaste: no debe resumir tras muerte de proceso
                handler.removeCallbacks(tick);
                detenerUbicacion();      // ya llegaste: corta el GPS para ahorrar batería
                Telemetria.registrarEventoEstacion(this, seq.get(best).nombre, seq.get(best).linea, true);
                Telemetria.finalizarRecorrido(this);
                alFinVoz = this::stopSelf;   // finaliza cuando acabe la voz del aviso final
                // Mismo aviso combinado de llegada (incluye "última estación de tu recorrido").
                sonarYHablarFragmentos(vozLlegada(seq, best), seq.get(best).linea);
                armarRespaldoFin();   // respaldo si el callback de fin de voz no llega
            }
            return;   // no se anuncian más estaciones tras el final
        } else if ((ultLlegando == best || origenSinLlegada(seq, best)) && ultProxima != proxIdx
                && bd > radioCerca(seq.get(best)) + COBERTURA_EXTRA_M
                && !cambioMismaEstacionPendiente(seq, best)) {
            ultProxima = proxIdx;
            distAvisoIdx = proxIdx;                 // avisos de "faltan N metros" hacia esta parada
            distAvisoHecho = 0;
            distAlAnunciarProx = distParada(l, prox);
            Telemetria.registrarEventoEstacion(this, seq.get(best).nombre, seq.get(best).linea, false);   // sales hacia "prox"
            // Te acercas a la estación de BAJADA si la parada siguiente a "prox" es un transbordo.
            boolean prepararse = proxIdx + 1 <= last && seq.get(proxIdx + 1).transbordo;
            // El jingle usa la línea que VAS VIAJANDO (la actual), no la de la próxima parada: así en
            // correspondencias co-ubicadas (p. ej. Indios Verdes) no suena el tururu de Metrobús mientras
            // sigues en Mexibús.
            sonarYHablarFragmentos(conConsejo(vozProxima(seq, proxIdx, prepararse), seq, proxIdx), seq.get(best).linea);   // "Próxima estación X" (+ correspondencia / prep)
        // REVERTIDO: llegandoPorSalidaDeZona() (respaldo "entró a la zona ancha y ya se aleja del
        // mínimo") se quitó -- confirmado con video real que seguía disparando PREMATURO en el mismo
        // punto de siempre (el mínimo local se alcanza mucho antes de llegar al andén real), y ese
        // disparo temprano encadenaba: marca ultLlegando de golpe, lo que satisface alcanzasteAnterior
        // en el bloque de cruce de línea de arriba y salta YA a la línea nueva -- saltándose el aviso
        // de "próxima: Indios Verdes" (y su "favor de irte preparando") del lado Metrobús por completo.
        // Mejor que el aviso a veces no dispare por imprecisión de GPS (silencioso) a que dispare mal y
        // arrastre este efecto dominó. Vuelve a ser solo el radio angosto.
        } else if (llegaste(l, seq.get(best), bd) && ultLlegando != best) {
            ultLlegando = best;
            ultProxima = -99;
            Telemetria.registrarEventoEstacion(this, seq.get(best).nombre, seq.get(best).linea, true);
            if (best >= last && !finalizado) {
                // Última estación: el propio aviso de llegada ya incluye "última estación de tu
                // recorrido"; al terminar ese audio se finaliza el servicio automáticamente.
                finalizado = true;
                ultVoz = best;
                corresPendienteIdx = -1;   // recorrido terminado: sin candidato pendiente
                corresPendienteCiclos = 0;
                limpiarPersistencia();
                handler.removeCallbacks(tick);
                detenerUbicacion();
                Telemetria.finalizarRecorrido(this);
                alFinVoz = this::stopSelf;
                sonarYHablarFragmentos(vozLlegada(seq, best), seq.get(best).linea);
                armarRespaldoFin();   // respaldo si el callback de fin de voz no llega
                return;
            }
            hablarLlegadaConSufijo(seq, best);   // "Llegando a X" (+ cambio de dirección/unidad/ruta)
        }
        // Distancia que falta a la estación donde BAJAS (destino o cambio de línea/servicio): "Faltan unos
        // 500 / 200 metros para llegar a X". Orientación para personas con discapacidad visual: solo
        // suena si al anunciarse la próxima estación aún faltaba bastante más que ese umbral, para no
        // encimarse con el aviso de "próxima".
        if (!finalizado && distAvisoIdx == proxIdx && ultLlegando != proxIdx && esBajada(seq, proxIdx)) {
            double dp = distParada(l, prox);
            for (int k = 0; k < DIST_AVISO_M.length; k++) {
                int t = DIST_AVISO_M[k], bit = 1 << k;
                if ((distAvisoHecho & bit) != 0 || dp > t || distAlAnunciarProx <= t + 100) continue;
                for (int j = 0; j <= k; j++) distAvisoHecho |= 1 << j;   // los umbrales mayores ya no aplican
                java.util.List<Fragmento> fr = new java.util.ArrayList<>();
                fr.add(Fragmento.comun(getString(R.string.voz_distancia_prefijo, t)));
                fr.add(Fragmento.estacion(nom(prox)));
                fr.add(Fragmento.comun(getString(R.string.voz_distancia_prepara, getString(palabraBajada(seq, proxIdx)))));
                sonarYHablarFragmentos(fr, seq.get(best).linea);
                break;
            }
        }
        // voz de afectación (una vez, si aparece durante el recorrido), con voz Mia.
        if (Manifestaciones.hay() && !afectacionAvisada) {
            afectacionAvisada = true;
            sonarYHablar(getString(R.string.voz_afectacion), seq.get(best).linea);
        } else if (!Manifestaciones.hay()) {
            afectacionAvisada = false;
        }
    }

    /** 'alTerminarVoz' (campo) es a quién llama el listener GLOBAL de tts (ver onCreate) cuando el
     *  motor de Android termina de hablar -- se apunta aquí, antes de pedirle hablar, a la acción de
     *  este fragmento (normalmente el siguiente fragmento del aviso, o vozTerminada() si era el
     *  último). Se llama desde el hilo PRINCIPAL en varios puntos del recorrido (aviso normal,
     *  respaldo por timeout de la voz Mia, etc.); una falla del motor TTS (algunos fabricantes fallan
     *  al recibir un Bundle o un idioma no instalado) no debe tumbar el recorrido activo. */
    private void hablar(String t, Runnable alTerminar) {
        alTerminarVoz = alTerminar;
        try {
            if (ttsListo && tts != null && t != null) {
                // La voz de Android se GRABA a un archivo y se reproduce con el mismo reproductor que el
                // jingle y Mia/Ximena: así le aplica el "Volumen de los avisos". Hablarla directo con
                // speak() dependía de que el motor respetara KEY_PARAM_VOLUME, y varios (el de Xiaomi
                // entre ellos) lo ignoran y la dejaban siempre fuerte.
                java.io.File f = new java.io.File(getCacheDir(), "tts_aviso_" + (++ttsArchivoN) + ".wav");
                ttsArchivo = f;
                ttsTexto = t;
                android.os.Bundle p = new android.os.Bundle();
                if (tts.synthesizeToFile(t, p, f, TTS_ARCHIVO_ID + f.getName()) == TextToSpeech.SUCCESS) return;
                ttsArchivo = null;
                // No se pudo grabar: se habla directo (el volumen depende del motor).
                p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volumenMedios());
                tts.speak(t, TextToSpeech.QUEUE_FLUSH, p, "geomb");
            }
        } catch (Throwable ex) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "RecorridoService.hablar", String.valueOf(ex));
        }
    }

    private static final String TTS_ARCHIVO_ID = "geomb_f:";
    private int ttsArchivoN = 0;
    private java.io.File ttsArchivo;   // grabación en curso de la voz de Android (ver hablar())
    private String ttsTexto;

    /** Terminó de grabarse (o falló) la voz de Android: se reproduce y se borra al acabar. */
    private void ttsGrabado(String id, boolean ok) {
        java.io.File f = ttsArchivo;
        Runnable fin = alTerminarVoz;
        if (f == null || id == null || !id.equals(TTS_ARCHIVO_ID + f.getName())) return;   // otra grabación ya la reemplazó
        ttsArchivo = null;
        if (destruido || !ok || !f.exists() || f.length() == 0) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (!destruido && ttsTexto != null && tts != null) {
                // No se pudo grabar: se habla directo (el volumen depende del motor) en vez de callar.
                try {
                    android.os.Bundle p = new android.os.Bundle();
                    p.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, volumenMedios());
                    tts.speak(ttsTexto, TextToSpeech.QUEUE_FLUSH, p, "geomb");
                    return;
                } catch (Throwable ignore) {}
            }
            try { if (fin != null) fin.run(); } catch (Exception ignore) {}
            return;
        }
        reproducirDescargado(f, () -> {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (fin != null) fin.run();
        });
    }

    /**
     * Encola el aviso (PRIMERO el "tururu" y, cuando TERMINA, la voz). Los avisos se reproducen uno
     * tras otro EN ORDEN, sin cancelar los pendientes: si dos eventos se disparan seguidos (p. ej.
     * "llegando, baja y realiza tu transbordo" y, unos segundos después, "próxima estación" del nuevo
     * tramo), antes el segundo invalidaba al primero mientras este todavía esperaba la voz (la descarga
     * de Mia puede tardar hasta el timeout de {@link #VOZ_TIMEOUT_MS}), y el aviso importante del
     * transbordo se perdía en silencio. Ahora simplemente espera su turno.
     */
    private void sonarYHablar(String texto) { sonarYHablar(texto, 0, null); }

    /** Sin estación específica (avisos generales: abordaje, afectaciones) -- cae en la carpeta
     *  "_general" (ver Locuciones.carpetaEstacion()). Para avisos DE una estación, usar el overload
     *  de abajo con su nombre. */
    private void sonarYHablar(String texto, int linea) { sonarYHablar(texto, linea, null); }

    /** Jingle según el sistema de la estación (Mexibús = tururu_mxb; Mexicable = tururu_mxc; Metrobús = tururu_mb) + voz.
     *  'estacion' es el nombre de LA estación a la que pertenece este aviso (ver Locuciones.nom()/
     *  carpetaEstacion()) -- organiza el caché de voz en voz/<voz>/<sistema>/L<línea>/<estación>/, o
     *  null para avisos que no son de una estación específica. Esquema de SIEMPRE: un solo fragmento
     *  LEGACY con el texto completo (ver {@link #sonarYHablarFragmentos} para el esquema fino). */
    private void sonarYHablar(String texto, int linea, String estacion) {
        encolarAviso(new Aviso(java.util.Collections.singletonList(Fragmento.legacy(texto, linea, estacion)), linea));
    }

    /** Igual que sonarYHablar(), pero el aviso es una SECUENCIA de fragmentos reusables (nombre de
     *  estación, conector, número) en vez de un solo texto completo -- para avisos cuyo contenido
     *  tiene partes que se repiten mucho entre avisos/líneas, o que varían sin tope real por viaje
     *  (ver avisoAbordajeFragmentos()). Se reproducen en orden, uno tras otro, antes de pasar al
     *  siguiente aviso de la cola -- misma garantía de "no se pierden/no se traslapan" de siempre. */
    private void sonarYHablarFragmentos(java.util.List<Fragmento> fragmentos, int linea) {
        encolarAviso(new Aviso(fragmentos, linea));
    }

    /** Subtítulo del aviso de voz en curso: su texto completo, visible en la notificación del recorrido
     *  durante {@link #SUBTITULO_MS} (accesibilidad para personas sordas o con el audio apagado). */
    private volatile String ultimoAvisoTexto;
    private volatile long ultimoAvisoMs;
    private static final long SUBTITULO_MS = 60_000L;

    private void registrarSubtitulo(Aviso aviso) {
        StringBuilder t = new StringBuilder();
        for (Fragmento f : aviso.fragmentos) {
            if (f == null || f.texto == null || f.texto.trim().isEmpty()) continue;
            if (t.length() > 0) t.append(' ');
            t.append(f.texto.trim());
        }
        if (t.length() == 0) return;
        ultimoAvisoTexto = Locuciones.paraMostrar(t.toString());
        ultimoAvisoMs = System.currentTimeMillis();
    }

    /** Texto del último aviso de voz si sonó hace menos de {@link #SUBTITULO_MS}; null si no. */
    private String avisoReciente() {
        String t = ultimoAvisoTexto;
        return t != null && System.currentTimeMillis() - ultimoAvisoMs < SUBTITULO_MS ? t : null;
    }

    private void encolarAviso(Aviso aviso) {
        if (destruido) return;
        colaVoz.add(aviso);
        if (!vozOcupada) {
            pedirFocoAudio();   // "duckea" lo que esté sonando (música, podcast) mientras avisamos
            procesarSiguienteVoz();
        }
    }

    /** Toma el siguiente AVISO de la cola y reproduce su primer fragmento (tururu, luego voz). Al
     *  terminar TODOS sus fragmentos (ver {@link #decirFragmentos}/{@link #vozTerminada()}), se vuelve
     *  a llamar para seguir con el aviso que sigue. */
    private void procesarSiguienteVoz() {
        Aviso aviso = colaVoz.poll();
        if (aviso == null || destruido) {
            vozOcupada = false;
            soltarFocoAudio();   // ya no hay más avisos: que lo demás recupere su volumen normal
            return;
        }
        vozOcupada = true;
        registrarSubtitulo(aviso);
        int linea = aviso.linea;
        soltarActual();                       // corta cualquier audio en curso (evita el "agudo" por traslape)
        // Mexibús: el aviso real de sus unidades; Mexicable conserva el jingle anterior.
        String raw = linea >= 200 ? "tururu_mxc" : linea >= 100 ? "tururu_mxb" : "tururu_mb";
        int id = getResources().getIdentifier(raw, "raw", getPackageName());
        if (id == 0) id = getResources().getIdentifier("tururu", "raw", getPackageName());   // respaldo
        if (id != 0) {
            try {
                android.media.MediaPlayer mp = android.media.MediaPlayer.create(this, id);
                if (mp != null) {
                    mpActual = mp;
                    subirSuave(mp, VOLUMEN_REPRODUCTOR);
                    mp.setOnCompletionListener(m -> handler.postDelayed(() -> {
                        // Liberar tras vaciar el búfer de salida (ver reproducir()) y respirar antes de la voz.
                        try { m.release(); } catch (IllegalStateException ignore) {}
                        if (mpActual == m) mpActual = null;
                        decirFragmentos(aviso, 0);
                    }, Math.max(250, colaSalidaMs())));
                    mp.setOnErrorListener((m, a, b) -> {
                        try { m.release(); } catch (IllegalStateException ignore) {}
                        if (mpActual == m) mpActual = null;
                        decirFragmentos(aviso, 0);
                        return true;
                    });
                    mp.start();
                    return;
                }
            } catch (Exception ignore) {}
        }
        decirFragmentos(aviso, 0);
    }

    /** Reproduce el fragmento `idx` del aviso y, al terminar, sigue con el {@code idx+1} -- misma
     *  cadena de MediaPlayer.setOnCompletionListener de siempre, solo que ahora un aviso puede tener
     *  más de un audio. Cuando ya no quedan fragmentos, {@link #vozTerminada()} pasa al siguiente
     *  AVISO de la cola (exactamente el mismo punto donde antes terminaba un aviso de un solo texto). */
    private void decirFragmentos(Aviso aviso, int idx) {
        if (destruido) { vozOcupada = false; return; }
        if (idx >= aviso.fragmentos.size()) { vozTerminada(); return; }
        decirConVoz(aviso.fragmentos.get(idx), aviso.linea, () -> decirFragmentos(aviso, idx + 1));
    }

    /** Detiene y libera el reproductor en curso (tururu o voz) para que no se encimen. */
    private void soltarActual() {
        if (mpActual != null) {
            try { mpActual.stop(); } catch (IllegalStateException ignore) {}
            try { mpActual.release(); } catch (IllegalStateException ignore) {}
            mpActual = null;
        }
    }

    /**
     * Pide foco de audio de tipo "transitorio, puede bajar el volumen de lo demás" (ducking): mientras
     * dura el aviso, Android le baja el volumen a lo que ya estuviera sonando (música, podcast, etc.)
     * en vez de dejarlo mezclado a todo volumen encima del aviso. El FOCO se pide como guía de navegación
     * (USAGE_ASSISTANCE_NAVIGATION_GUIDANCE, como Maps/Waze): pedido como multimedia (dic 2026) Spotify y
     * el sistema dejaron de bajar la música y el aviso no se oía encima. Esto solo describe el foco: el
     * reproductor de la voz sigue en el canal multimedia sin atributos propios (ver reproducir()) y su
     * volumen ya va metido en las muestras (VozPcm), así que no cambia el control de volumen.
     */
    private void pedirFocoAudio() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                android.media.AudioAttributes attrs = new android.media.AudioAttributes.Builder()
                        // Guía de navegación: el tipo que las apps de música saben "agachar" (duck).
                        // NO tocar a USAGE_MEDIA: con ese, Spotify y el sistema ya no bajaban la música.
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build();
                focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener(focusListener)
                        .build();
                audioManager.requestAudioFocus(focusRequest);
            } else {
                //noinspection deprecation
                audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK);
            }
        } catch (Exception ignore) {}
    }

    /** Suelta el foco de audio: lo que estaba sonando antes (música, podcast) recupera su volumen normal. */
    private void soltarFocoAudio() {
        if (audioManager == null) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                audioManager.abandonAudioFocusRequest(focusRequest);
            } else {
                //noinspection deprecation
                audioManager.abandonAudioFocus(focusListener);
            }
        } catch (Exception ignore) {}
    }

    // ---- voz Mia (AWS Polly) con caché local; respaldo al TTS de Android ----

    /** Reproduce el FRAGMENTO con la voz del backend (Mia o Ximena, según el sistema de `linea` -- ver
     *  Modos.vozActual()), cacheado. Si falla/offline, usa TTS. Llama a {@code alTerminar} (no a
     *  vozTerminada() directo) para poder encadenar el siguiente fragmento del mismo aviso -- ver
     *  {@link #decirFragmentos}. */
    private void decirConVoz(Fragmento frag, int linea, Runnable alTerminar) {
        if (destruido) { vozOcupada = false; return; }
        String texto = frag.texto;
        // Ya en el teléfono (también si quedó en otra carpeta o en otra línea, ver CacheVoz): no gasta datos.
        java.io.File cache = CacheVoz.existente(this, Modos.vozActual(this, linea), frag, linea);
        if (cache != null) { reproducirDescargado(cache, alTerminar); return; }
        // Modo ahorro de datos (activo por defecto en datos móviles, desactivable en "Acerca de"):
        // si esta frase no está ya cacheada, no se descarga la voz del backend -se habla directo con
        // la voz local del teléfono (TTS, sin conexión, cero datos).
        // Wi-Fi "conectada" pero sin internet real (router sin servicio, portal cautivo) con datos
        // móviles también encendidos: Android puede seguir marcando la Wi-Fi muerta como red activa,
        // así que sin este chequeo se intentaba la descarga sobre una red que nunca va a responder
        // -tardando mucho más en fallar (o colgándose) que "sin red" de plano, y dejando el aviso
        // varado sin avanzar a los siguientes de la cola.
        if (Red.ahorrarAhora(this) || !Red.hayInternetReal(this)) { hablar(texto, alTerminar); return; }
        // Descarga la voz del backend PERO con un límite (VOZ_TIMEOUT_MS): si no llega a tiempo, se
        // habla ya con el TTS de Google para no dejar esperando; la descarga sigue y queda cacheada
        // para la próxima. Este aviso YA está "en curso" (vozOcupada=true): el siguiente de la cola espera.
        final boolean[] resuelto = {false};
        handler.postDelayed(() -> {
            if (destruido || resuelto[0]) return;
            resuelto[0] = true;
            hablar(texto, alTerminar);   // se pasó del timeout: TTS inmediato
        }, VOZ_TIMEOUT_MS);
        new Thread(() -> {
            try {
                java.io.File out = descargarVoz(frag, linea);
                handler.post(() -> {
                    if (destruido || resuelto[0]) return;   // ya habló el TTS por timeout
                    resuelto[0] = true;
                    if (out != null && out.exists() && out.length() > 0) reproducirDescargado(out, alTerminar);
                    else hablar(texto, alTerminar);   // respaldo: TTS de Android (offline o error)
                });
            } catch (Throwable t) {   // un error en este hilo cerraría la app
                android.util.Log.w("GeoMB", "RecorridoService: fallo en segundo plano", t);
            }
        }, "voz-mia").start();
    }

    /** Dónde guardar el audio del fragmento (voz/<voz>/..., ver Fragmento.rutaRelativa()/CacheVoz). */
    private java.io.File archivoVoz(Fragmento frag, int linea) {
        return CacheVoz.archivo(this, Modos.vozActual(this, linea), frag, linea);
    }

    private java.io.File descargarVoz(Fragmento frag, int linea) {
        java.io.File out = archivoVoz(frag, linea);
        if (out == null) return null;
        java.net.HttpURLConnection c = null;
        java.io.File tmp = null;
        try {
            String u = "https://geomb.duckdns.org/api/tts?voz=" + Modos.vozActual(this, linea)
                    + "&texto=" + android.net.Uri.encode(frag.texto);
            c = (java.net.HttpURLConnection) new java.net.URL(u).openConnection();
            c.setConnectTimeout(3000);
            c.setReadTimeout(8000);
            if (c.getResponseCode() / 100 != 2) return null;
            // A un temporal y solo al final se renombra: antes se escribía directo en el archivo final,
            // y si la red se cortaba a la mitad quedaba un mp3 TRUNCADO que se reusaba para siempre (y
            // otro aviso podía reproducirlo mientras aún se escribía).
            long esperado = c.getContentLength();
            tmp = new java.io.File(out.getPath() + ".parcial" + Thread.currentThread().getId());
            try (java.io.InputStream in = c.getInputStream();
                 java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[8192]; int n;
                while ((n = in.read(buf)) > 0) fo.write(buf, 0, n);
            }
            if (tmp.length() == 0 || (esperado > 0 && tmp.length() != esperado) || !tmp.renameTo(out)) return null;
            tmp = null;
            return out;
        } catch (java.io.IOException e) {
            return null;
        } finally {
            if (tmp != null) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            if (c != null) c.disconnect();
        }
    }

    private static final java.util.concurrent.ExecutorService DECODIFICADOR =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    /** Voz (mp3 descargado o WAV de la voz del teléfono): se convierte a WAV estéreo 44.1 kHz con el
     *  volumen YA APLICADO en las muestras (ver {@link VozPcm}) y se reproduce al 100 %: en Xiaomi el
     *  reproductor ignoraba la ganancia con la voz (mono) y solo la respetaba con el jingle. Si la
     *  conversión falla, se reproduce el archivo original con la ganancia en el reproductor. */
    private void reproducirDescargado(java.io.File fuente, Runnable alTerminar) {
        final float g = VOLUMEN_REPRODUCTOR * (fuente.getPath().contains("/Ximena/") ? RECORTE_XIMENA : 1f);
        // La voz del teléfono es un archivo temporal: su WAV tampoco se guarda.
        final boolean temporal = fuente.getPath().startsWith(getCacheDir().getPath());
        DECODIFICADOR.execute(() -> {
            java.io.File wav = null;
            try { wav = VozPcm.wav(this, fuente, g); } catch (Throwable ignore) {}
            final java.io.File w = wav;
            handler.post(() -> {
                if (destruido) { alTerminar.run(); return; }
                if (w == null) { reproducir(fuente, g, alTerminar); return; }
                reproducir(w, 1f, () -> {
                    //noinspection ResultOfMethodCallIgnored
                    if (temporal) w.delete();
                    alTerminar.run();
                });
            });
        });
    }

    private void reproducir(java.io.File f, float v, Runnable alTerminar) {
        try {
            soltarActual();   // no encimar con audio previo
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mpActual = mp;
            // SIN atributos propios: exactamente como el jingle (MediaPlayer.create, canal multimedia por
            // defecto), que es el que sí sigue el volumen multimedia en Xiaomi. Marcarla como "voz"
            // (CONTENT_TYPE_SPEECH) la dejaba fuera de ese control en esos teléfonos.
            mp.setDataSource(f.getAbsolutePath());
            mp.setOnCompletionListener(m -> {
                // "Terminó" llega cuando el DECODIFICADOR acaba, pero lo último sigue en el búfer de
                // salida (≈100 ms en altavoz, más por Bluetooth). Los mp3 de la voz terminan justo en
                // la última sílaba, así que liberar ya mismo la cortaba: se espera a que se vacíe.
                handler.postDelayed(() -> {
                    try { m.release(); } catch (IllegalStateException ignore) {}
                    if (mpActual == m) mpActual = null;
                    alTerminar.run();   // siguiente fragmento del aviso, o vozTerminada() si era el último
                }, colaSalidaMs());
            });
            mp.setOnErrorListener((m, a, b) -> {
                // mp3 dañado (p. ej. descarga a medias de una versión anterior): se borra para que la
                // próxima vez se vuelva a pedir, y el aviso sigue con el TTS.
                try { m.release(); } catch (IllegalStateException ignore) {}
                if (mpActual == m) mpActual = null;
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                alTerminar.run();
                return true;
            });
            mp.prepare();
            subirSuave(mp, v);
            mp.start();
        } catch (Exception e) {
            alTerminar.run();   // si el mp3 falla, no dejar colgada la acción de fin ni la cola
        }
    }

    /** Nombre para HABLAR (ver Locuciones.nom(): sin "MXB ", sin el paréntesis de conexión y con la
     *  ortografía corregida para la voz). La MISMA función que usa la predescarga, así los hashes coinciden. */
    private static String nom(Planificador.Parada p) {
        return p == null ? null : Locuciones.nom(p.nombre);
    }

    /** Nombre para MOSTRAR (notificación): sin MXB y con nº de línea si el nombre se repite. */
    private String vis(Planificador.Parada p) {
        return p != null ? Planificador.nombreMostrar(this, p.nombre, p.linea) : null;
    }

    /** Elige entre el string normal y su variante "_ximena" (redacción + pausas largas calcadas del
     *  anuncio real del Metrobús) según si ESTA línea tiene la voz Ximena activa (Modos.vozActual,
     *  por sistema: Metrobús/Mexibús/Mexicable son independientes). Mia/TTS del sistema nunca ven
     *  la variante Ximena. */
    private int vozTxt(int normal, int ximena, int linea) {
        return Locuciones.vozTxt(this, normal, ximena, linea);
    }

    /** Aviso de PRÓXIMA estación. Si tiene correspondencia (líneas cercanas) la nombra; y si el usuario
     *  transbordará ahí, añade la preparación ("atención… favor de irte preparando"). */
    /** Encola "Llegando a X" + el sufijo de cambio de dirección/unidad/ruta (si aplica) como UN solo
     *  aviso -- antes se concatenaban con "+ " en un solo texto; ahora el sufijo (si no viene vacío)
     *  se agrega como un fragmento más a la lista de vozLlegada(), sin el ". " inicial que traía (ya
     *  no hace falta: cada fragmento es su propio audio, la pausa entre ellos cumple ese papel). */
    private void hablarLlegadaConSufijo(List<Planificador.Parada> seq, int best) {
        java.util.List<Fragmento> frags = new java.util.ArrayList<>(vozLlegada(seq, best));
        String sufijo = sufijoCambio(seq, best);
        if (!sufijo.isEmpty()) frags.add(Fragmento.comun(sufijo.substring(2)));
        String guia = guiaCaminar(seq, best);
        if (guia != null) frags.add(Fragmento.legacy(guia, seq.get(best).linea, nom(seq.get(best))));
        // Bajas para transbordar / conexión / correspondencia: un consejo de seguridad al final.
        if (best + 1 < seq.size() && tipoCambio(seq, best + 1) == 1) {
            frags.add(Fragmento.comun(getString(R.string.voz_recarga_transbordo, getString(palabraBajada(seq, best)))));
            frags.add(Fragmento.comun(consejo(seq.get(best).linea)));
        }
        sonarYHablarFragmentos(frags, seq.get(best).linea);
    }

    /** Consejos generales de seguridad, en rotación. Cada frase se sintetiza una sola vez (caché). */
    private static final int[] CONSEJOS = {R.string.voz_consejo_pertenencias, R.string.voz_consejo_acoso,
            R.string.voz_consejo_alerta, R.string.voz_consejo_mochila, R.string.voz_consejo_bajar,
            R.string.voz_consejo_cruzar};
    private int acosoN = 0;
    private int consejoIdx = 0;
    private boolean consejoInicioDado = false;
    private final java.util.Set<Integer> consejoTramoDado = new java.util.HashSet<>();
    /** Un tramo entre estaciones de más de esto (m) recibe un consejo tras su "próxima estación". */
    private static final double TRAMO_LARGO_M = 1500;

    /** Siguiente consejo de la rotación. El de violencia/acoso alterna: con número (Metrobús, en la
     *  CDMX: 911 y *765 Línea SOS Mujeres; Mexibús/Mexicable, en el Edomex: 911) y sin número. */
    private String consejo(int linea) {
        int id = CONSEJOS[consejoIdx % CONSEJOS.length];
        consejoIdx++;
        if (id == R.string.voz_consejo_acoso && acosoN++ % 2 == 0)
            id = linea >= 1 && linea < 100 ? R.string.voz_consejo_acoso_cdmx : R.string.voz_consejo_acoso_911;
        return getString(id);
    }

    /** Palabra para "vaya preparándose para realizar su ___" y "durante su ___": descenso si ahí
     *  terminas o cambias de unidad en la misma línea; transbordo/correspondencia/conexión si cambias
     *  de línea (misma regla que prepTransferencia). */
    private int palabraBajada(List<Planificador.Parada> seq, int idx) {
        if (idx + 1 >= seq.size() || tipoCambio(seq, idx + 1) != 1) return R.string.voz_palabra_descenso;
        Planificador.Parada p = seq.get(idx);
        int base = baseLinea(p.linea);
        for (int k = idx + 1; k < seq.size(); k++)
            if (baseLinea(seq.get(k).linea) != base) return palabraTransferencia(p.linea, seq.get(k).linea);
        return R.string.voz_palabra_correspondencia;
    }

    /** Agrega un consejo al aviso de "próxima estación" si es el PRIMER aviso del recorrido o si el
     *  tramo hacia esa estación es largo (L1A, L2A, Hidalgo–Alameda Oriente...), una vez por tramo. */
    private java.util.List<Fragmento> conConsejo(java.util.List<Fragmento> frags, List<Planificador.Parada> seq, int idx) {
        boolean dar = false;
        if (!consejoInicioDado) { consejoInicioDado = true; dar = true; }
        else if (idx > 0 && idx < seq.size() && !consejoTramoDado.contains(idx)) {
            Planificador.Parada a = seq.get(idx - 1), b = seq.get(idx);
            if (a.pos != null && b.pos != null && baseLinea(a.linea) == baseLinea(b.linea)
                    && haversine(a.pos.latitude, a.pos.longitude, b.pos.latitude, b.pos.longitude) > TRAMO_LARGO_M) {
                consejoTramoDado.add(idx);
                dar = true;
            }
        }
        if (!dar) return frags;
        java.util.List<Fragmento> out = new java.util.ArrayList<>(frags);
        out.add(Fragmento.comun(consejo(seq.get(idx).linea)));
        return out;
    }

    /** Envuelve un texto completo (armado como SIEMPRE) en un aviso de un solo fragmento LEGACY --
     *  mismo comportamiento/caché de antes de fragmentar nada. Lo usan las ramas de vozProxima()/
     *  vozLlegada() que todavía no se migraron al esquema fino (terminal, correspondencia): fragmentar
     *  esas queda para una siguiente pasada (quedó documentado en el informe final). */
    private static java.util.List<Fragmento> legacyUnico(String texto, int linea, String estacion) {
        return java.util.Collections.singletonList(Fragmento.legacy(texto, linea, estacion));
    }

    /** Aviso de PRÓXIMA estación. Si tiene correspondencia (líneas cercanas) la nombra; y si el usuario
     *  transbordará ahí, añade la preparación ("atención… favor de irte preparando"). MISMAS palabras
     *  de siempre; el caso SIMPLE (sin terminal/correspondencia) sale fragmentado (conector + nombre de
     *  estación) para que el nombre se reuse sin importar en qué otro aviso/línea vuelva a aparecer. */
    private java.util.List<Fragmento> vozProxima(List<Planificador.Parada> seq, int idx, boolean prepararse) {
        Planificador.Parada prox = seq.get(idx);
        if (Locuciones.avisosEnFragmentos(this, prox.linea)
                && (esTerminal(prox) && !esAbordaje(seq, idx) || !transferenciaTexto(prox.linea, basesCorresp(prox)).isEmpty())) {
            // Conector + nombre + transferencia (+ preparación) en pedazos reutilizables (Mia y Ximena).
            boolean term = esTerminal(prox) && !esAbordaje(seq, idx);
            java.util.List<Fragmento> frags = new java.util.ArrayList<>();
            frags.add(Fragmento.comun(getString(Locuciones.prefijoProxima(this, term, prox.linea))));
            frags.add(Fragmento.estacion(nom(prox)));
            agregarTf(frags, prox);
            if (prepararse) frags.add(Fragmento.comun(prepTransferencia(seq, idx)));
            return frags;
        }
        if (esTerminal(prox) && !esAbordaje(seq, idx)) {   // terminal de línea (al llegar)
            // Antes se devolvía solo el aviso de terminal y se perdía la preparación (p. ej. Metrobús L1
            // al norte llegando a Indios Verdes para la conexión con Mexibús L4).
            String vt = vozTerminal(prox, false);
            String texto = prepararse ? vt + ". " + prepTransferencia(seq, idx) : vt;
            return legacyUnico(texto, prox.linea, nom(prox));
        }
        String tf = transferenciaTexto(prox.linea, basesCorresp(prox));
        if (!tf.isEmpty()) {
            StringBuilder v = new StringBuilder(getString(vozTxt(R.string.voz_prox_base, R.string.voz_prox_base_ximena, prox.linea), nom(prox))).append(tf);
            // "Favor de irte preparando" cuando te ACERCAS a la estación donde bajarás a hacer la
            // correspondencia (no cuando ya llegaste al andén de la otra línea).
            if (prepararse) v.append(". ").append(prepTransferencia(seq, idx));
            return legacyUnico(v.toString(), prox.linea, nom(prox));
        }
        // Caso simple: conector fijo + nombre de estación como fragmentos aparte (en vez de un texto
        // completo "Próxima estación: X" cacheado por cada estación distinta donde salga).
        java.util.List<Fragmento> frags = new java.util.ArrayList<>();
        frags.add(Fragmento.comun(getString(vozTxt(R.string.voz_proxima_prefijo, R.string.voz_proxima_ximena_prefijo, prox.linea))));
        frags.add(Fragmento.estacion(nom(prox)));
        if (prepararse) frags.add(Fragmento.comun(prepTransferencia(seq, idx)));
        return frags;
    }

    /** "Atención: estás llegando a la estación donde vas a realizar tu {transbordo|correspondencia|
     *  conexión}. Favor de irte preparando." La palabra sale de los sistemas del cambio (ver
     *  {@link #palabraTransferencia}); antes siempre decía "correspondencia". El cambio es con la línea
     *  ANTERIOR si idx ya es el nodo de la línea nueva (bloque de cruce), o con la SIGUIENTE si no. */
    private String prepTransferencia(List<Planificador.Parada> seq, int idx) {
        Planificador.Parada p = seq.get(idx);
        int base = baseLinea(p.linea), otra = -1;
        if (idx > 0 && baseLinea(seq.get(idx - 1).linea) != base) otra = seq.get(idx - 1).linea;
        for (int k = idx + 1; otra < 0 && k < seq.size(); k++)
            if (baseLinea(seq.get(k).linea) != base) otra = seq.get(k).linea;
        int palabra = otra >= 0 ? palabraTransferencia(p.linea, otra) : R.string.voz_palabra_correspondencia;
        return getString(R.string.voz_prep_transferencia, getString(palabra));
    }

    /** ¿La parada es de ABORDAJE (subes a esta línea aquí y sigues)? Es decir, cambiaste de línea en ella
     *  y continúas. En ese caso NO debe sonar el aviso de terminal ("no permanezca a bordo"): tú apenas
     *  abordas. El aviso de terminal solo aplica cuando LLEGAS/bajas en la terminal. */
    private boolean esAbordaje(List<Planificador.Parada> seq, int idx) {
        int base = baseLinea(seq.get(idx).linea);
        boolean previaDistinta = idx == 0 || baseLinea(seq.get(idx - 1).linea) != base;
        boolean sigueMisma = idx + 1 < seq.size() && baseLinea(seq.get(idx + 1).linea) == base;
        return previaDistinta && sigueMisma;
    }

    /** Aviso de LLEGADA a la estación best. Terminal → mensaje de terminal; con correspondencia → nombra
     *  las líneas con su palabra (transbordo/correspondencia/conexión); si no, aviso simple + consejo. */
    /** Aviso de LLEGADA a la estación best. Terminal → mensaje de terminal; con correspondencia → nombra
     *  las líneas con su palabra (transbordo/correspondencia/conexión); si no, aviso simple + consejo.
     *  MISMAS palabras de siempre; el caso SIMPLE (sin terminal/correspondencia/bajada) sale
     *  fragmentado (conector + nombre de estación [+ tip o última estación]) por la misma razón que
     *  vozProxima(). */
    private java.util.List<Fragmento> vozLlegada(List<Planificador.Parada> seq, int best) {
        Planificador.Parada p = seq.get(best);
        boolean esFinal = best == seq.size() - 1;   // última estación del recorrido
        // ¿Bajas aquí a cambiar? La parada siguiente arranca otro tramo (línea/conexión, unidad o ruta).
        int tcSig = best + 1 < seq.size() ? tipoCambio(seq, best + 1) : 0;
        boolean bajasF = tcSig != 0 || (best + 1 < seq.size() && seq.get(best + 1).transbordo);
        boolean termF = esTerminal(p) && !esAbordaje(seq, best);
        if (Locuciones.avisosEnFragmentos(this, p.linea)
                && (termF || bajasF || !transferenciaTexto(p.linea, basesCorresp(p)).isEmpty())) {
            // Conector + nombre + transferencia + instrucción + última estación, en pedazos (Mia y Ximena).
            java.util.List<Fragmento> frags = new java.util.ArrayList<>();
            frags.add(Fragmento.comun(getString(Locuciones.prefijoLlegada(this, termF, p.linea))));
            frags.add(Fragmento.estacion(nom(p)));
            agregarTf(frags, p);
            if (bajasF) frags.addAll(instruccionBajadaFragmentos(seq, best, tcSig != 0 ? tcSig : 1));
            if (esFinal) frags.add(Fragmento.comun(getString(ultimaEst(p.linea))));
            return frags;
        }
        if (esTerminal(p) && !esAbordaje(seq, best)) {
            String vt = vozTerminal(p, true);
            // Terminal donde bajas a cambiar (exprés → ordinario en Ecatepec, o Metrobús L1 al norte en
            // Indios Verdes → conexión con Mexibús L4): antes solo decía "estación terminal" y nunca qué
            // hacer ("Baja y toma el servicio…" / "Camina hasta llegar a la conexión con…").
            boolean bajaAqui = tcSig != 0 || (best + 1 < seq.size() && seq.get(best + 1).transbordo);
            if (bajaAqui) vt += ". " + instruccionBajada(seq, best, tcSig != 0 ? tcSig : 1);
            if (esFinal) vt += ". " + getString(ultimaEst(p.linea));
            return legacyUnico(vt, p.linea, nom(p));
        }
        boolean bajas = tcSig != 0 || (best + 1 < seq.size() && seq.get(best + 1).transbordo);
        String tf = transferenciaTexto(p.linea, basesCorresp(p));
        if (tf.isEmpty() && !bajas) {
            // Caso simple: conector fijo + nombre de estación, + tip/última estación (YA fijos, sin
            // parámetros -- se cachean solos igual que antes, nomás como fragmento aparte).
            java.util.List<Fragmento> frags = new java.util.ArrayList<>();
            frags.add(Fragmento.comun(getString(vozTxt(R.string.voz_llegando_est_prefijo, R.string.voz_llegando_est_ximena_prefijo, p.linea))));
            frags.add(Fragmento.estacion(nom(p)));
            if (esFinal) {
                frags.add(Fragmento.comun(getString(ultimaEst(p.linea))));   // "última estación de tu recorrido"
            } else {
                String tip = tipAleatorio(p.linea);
                if (tip != null) frags.add(Fragmento.comun(tip));
            }
            return frags;
        }
        StringBuilder v = new StringBuilder(getString(vozTxt(R.string.voz_lleg_base, R.string.voz_lleg_base_ximena, p.linea), nom(p))).append(tf);
        if (bajas) {
            // Instrucción de bajada según el cambio: transbordo/correspondencia, conexión (camina) o
            // cambio de servicio/ruta (baja y toma el servicio con dirección).
            v.append(". ").append(instruccionBajada(seq, best, tcSig != 0 ? tcSig : 1));
        }
        if (esFinal) v.append(". ").append(getString(ultimaEst(p.linea)));
        return legacyUnico(v.toString(), p.linea, nom(p));
    }

    /** Total de estaciones del viaje: saltos reales entre paradas físicas DISTINTAS (los transbordos
     *  co-ubicados no se cuentan dos veces). */
    private int contarEstaciones(List<Planificador.Parada> seq) {
        int n = 0;
        for (int i = 1; i < seq.size(); i++)
            if (!mismaEstacion(seq.get(i - 1), seq.get(i))) n++;
        return Math.max(n, 1);
    }

    /** Tipo de cambio de trazo al ENTRAR a la parada i (respecto de la anterior):
     *  1 = cambio de línea (dirección), 2 = cambio de unidad (ordinario↔exprés), 3 = cambio de ruta
     *  (L4 Norte↔Sur), 0 = sin cambio. */
    /** Ramal Mexibús (L1A, L2A, L3A): comparte línea base con su troncal pero es otra unidad. */
    static boolean esRamal(int linea) { return linea >= 111 && linea <= 119; }

    /** ¿Misma unidad de viaje para agrupar un tramo? Misma línea base y ambas troncal o ambas ramal. */
    private static boolean mismoTramo(int a, int b) {
        return baseLinea(a) == baseLinea(b) && esRamal(a) == esRamal(b);
    }

    /** Cambios de unidad SIN cambiar de línea (se bajan y suben en la misma estación). */
    private static boolean cambioDeUnidad(int tc) { return tc == 2 || tc == 3 || tc == 4; }

    static int tipoCambio(List<Planificador.Parada> seq, int i) {
        if (i <= 0 || i >= seq.size()) return 0;
        Planificador.Parada a = seq.get(i - 1), b = seq.get(i);
        // Otra línea → dirección. SALVO un recorrido MIXTO (A31 de L1 a L3, H72, C2…): la MISMA unidad sigue
        // a la otra línea y el planificador no lo marca como transbordo (misma ruta). Antes aquí se
        // anunciaba "Baje y realice su transbordo" en San Simón aunque A31 sigue sin bajarte.
        if (baseLinea(a.linea) != baseLinea(b.linea)) return b.transbordo ? 1 : 0;
        boolean exprA = a.linea >= 121 && a.linea <= 124, exprB = b.linea >= 121 && b.linea <= 124;
        if (exprA != exprB) return 2;                                            // ordinario↔exprés → unidad
        if (esRamal(a.linea) != esRamal(b.linea)) return 4;                      // troncal↔ramal (L1↔L1A…) → unidad
        if (baseLinea(b.linea) == 4) {
            int ra = RutasMixtas.rutaL4(a.nombre), rb = RutasMixtas.rutaL4(b.nombre);
            if (ra != 0 && rb != 0 && ra != rb) return 3;                        // Norte↔Sur → ruta
        }
        return 0;
    }

    /** Mexicable (línea >= 200) se viaja en CABINA (teleférico), no "unidad": elige el string correcto. */
    private static int ultimaEst(int linea) {
        return linea >= 200 ? R.string.voz_ultima_est_cabina : R.string.voz_ultima_est;
    }

    /** Sufijo al ABORDAR el nuevo tramo (primera parada de la línea nueva): "Toma la unidad/el autobús/
     *  la cabina con dirección {terminal}". Solo para cambio de LÍNEA (transbordo/correspondencia/
     *  conexión); los cambios de unidad/ruta ya se anuncian en la bajada. "" si aquí no empieza otra línea. */
    private String sufijoCambio(List<Planificador.Parada> seq, int i) {
        if (tipoCambio(seq, i) != 1) return "";
        int lineaNueva = seq.get(i).linea;
        boolean conexion = palabraTransferencia(seq.get(i - 1).linea, lineaNueva)
                == R.string.voz_palabra_conexion;
        String terminal = vozDireccion(seq, i);
        int str = lineaNueva >= 200 ? R.string.voz_toma_cabina        // Mexicable: cabina, no unidad
                : conexion ? R.string.voz_toma_autobus : R.string.voz_toma_unidad;
        StringBuilder v = new StringBuilder(getString(str, terminal));
        // Defecto real confirmado (L1/L2/L3 Mexibús abordados por TRANSBORDO): este sufijo nunca
        // mencionaba el tipo de servicio (Ordinario/Exprés), a diferencia de avisoAbordaje() (primer
        // abordaje del viaje), que sí lo hace -- mismo patrón aquí, igual para las 4 líneas de Mexibús.
        String svc = servicioNombre(seq, i, esRosa());
        if (!svc.isEmpty()) v.append(getString(R.string.voz_aborda_servicio, svc));
        v.append(lineaDuenaTexto(seq.get(i)));
        return ". " + v;
    }

    /** Aviso inicial de abordaje: "Aborda una unidad/cabina con destino a {terminal}[, servicio {X}]
     *  [, en unidad rosa…]. {N} estaciones." -- MISMAS palabras de siempre, pero armado como
     *  SECUENCIA de fragmentos (conector, nombre de terminal, resto, número) en vez de un solo texto:
     *  antes, cada combinación de (terminal × servicio × rosa × N estaciones) generaba una entrada de
     *  caché NUEVA, sin tope real por lo variable que es N (cambia en cada viaje). Fragmentado, el
     *  nombre de la terminal se cachea una sola vez (se reusa con cualquier otro aviso que nombre esa
     *  misma estación) y "N estaciones" sale de un catálogo acotado (1 hasta el máximo de paradas de
     *  cualquier línea, ~51 hoy) en vez de sintetizarse de nuevo en cada viaje. */
    private java.util.List<Fragmento> avisoAbordajeFragmentos(List<Planificador.Parada> seq, int i) {
        boolean cabina = seq.get(i).linea >= 200;   // Mexicable: cabina, no unidad
        java.util.List<Fragmento> frags = new java.util.ArrayList<>();
        frags.add(Fragmento.comun(getString(cabina ? R.string.voz_aborda_cabina_prefijo : R.string.voz_aborda_prefijo)));
        frags.add(Fragmento.estacion(vozDireccion(seq, i)));
        StringBuilder resto = new StringBuilder();
        String svc = servicioNombre(seq, i, esRosa());
        if (!svc.isEmpty()) resto.append(getString(R.string.voz_aborda_servicio, svc));
        resto.append(lineaDuenaTexto(seq.get(i)));
        if (esRosa()) resto.append(getString(R.string.voz_unidad_rosa));
        if (resto.length() > 0) frags.add(Fragmento.comun(resto.toString()));
        frags.add(Fragmento.comun(getString(R.string.voz_n_estaciones, contarEstaciones(seq))));
        return frags;
    }

    /** ", unidad de Línea N" cuando abordas un recorrido mixto que pertenece a OTRA línea que la de la
     *  estación (C3 en Colonia del Valle es de L2; Parada.lineaServicio); "" en cualquier otro caso. */
    private String lineaDuenaTexto(Planificador.Parada p) {
        if (p.lineaServicio <= 0 || p.lineaServicio == p.linea) return "";
        return getString(R.string.voz_unidad_de_linea, Planificador.etiquetaLineaCortaPub(p.lineaServicio));
    }

    /** ¿El viaje va en unidad Rosa? (se decidió al elegir el servicio; el texto lo incluye). */
    private boolean esRosa() {
        return servicioTexto != null && Planificador.norm(servicioTexto).contains("rosa");
    }

    /** Nombre de servicio Mexibús para la voz: tipo (Ordinario/Express) anteponiendo el CÓDIGO del
     *  servicio (p. ej. "TR1 Ordinario", "Express 3") cuando el tramo recorrido identifica uno solo.
     *  "" para Metrobús/Mexicable. */
    private String servicioNombre(List<Planificador.Parada> seq, int i, boolean rosa) {
        int linea = seq.get(i).linea;
        if (linea == 4) return rutaL4Tramo(seq, i);
        boolean express = linea >= 121 && linea <= 124;
        boolean ordinario = linea >= 101 && linea <= 104;
        if (!express && !ordinario) return "";
        String tipo = getString(express ? R.string.servicio_express : R.string.servicio_ordinario);
        int base = Servicios.base(linea);
        String cod = null;
        if (express) {   // identifica la variante por las paradas del tramo actual (misma base)
            int fin = i;
            while (fin + 1 < seq.size() && Servicios.base(seq.get(fin + 1).linea) == base) fin++;
            java.util.List<String> tramo = new java.util.ArrayList<>();
            for (int k = i; k <= fin; k++) tramo.add(seq.get(k).nombre);
            cod = ServiciosMexibus.codigoPorTramo(this, base, true, rosa, tramo);
        }
        if (cod == null) cod = ServiciosMexibus.codigoUnico(this, base, express, rosa);
        return cod != null ? cod + " " + tipo : tipo;
    }

    /** Instrucción de bajada al terminar el tramo (best), según el cambio hacia best+1:
     *  conexión → "Camina hasta la conexión con {estación} {línea}"; unidad → "Baja y toma el servicio
     *  {X} con dirección a {terminal}"; ruta → "Baja y toma la unidad con dirección a {terminal}";
     *  transbordo/correspondencia → "Baja y realiza tu {palabra}". */
    private String instruccionBajada(List<Planificador.Parada> seq, int best, int tc) {
        int i = best + 1;
        if (i >= seq.size()) return "";
        String terminal = vozDireccion(seq, i);
        if (tc == 2) return getString(R.string.voz_baja_servicio, servicioNombre(seq, i, esRosa()), terminal);
        if (tc == 4) return getString(R.string.voz_baja_ramal, etiquetaLinea(seq.get(i).linea, seq.get(i).nombre), terminal);
        if (tc == 3) return getString(seq.get(i).linea >= 200   // Mexicable: cabina, no unidad
                ? R.string.voz_baja_cabina_dir : R.string.voz_baja_unidad_dir, terminal);
        int palabra = palabraTransferencia(seq.get(best).linea, seq.get(i).linea);
        if (palabra == R.string.voz_palabra_conexion)
            return getString(R.string.voz_camina_conexion, nombreConexion(seq, i));
        return getString(R.string.voz_baja_realiza, getString(palabra));   // transbordo / correspondencia
    }

    /** Fragmento de transferencia de la estación (si tiene), compartido entre estaciones (voz Mia). */
    private void agregarTf(java.util.List<Fragmento> frags, Planificador.Parada p) {
        String tf = Locuciones.tfFragmento(transferenciaTexto(p.linea, basesCorresp(p)));
        if (!tf.isEmpty()) frags.add(Fragmento.comun(tf));
    }

    /** {@link #instruccionBajada} en pedazos (voz Mia): la conexión va como "Camina hasta llegar a la
     *  conexión con" + nombre de la estación + "Meksibús Línea dos"; lo demás, un fragmento general. */
    private java.util.List<Fragmento> instruccionBajadaFragmentos(List<Planificador.Parada> seq, int best, int tc) {
        java.util.List<Fragmento> f = new java.util.ArrayList<>();
        int i = best + 1;
        if (i >= seq.size()) return f;
        if (tc == 1 && palabraTransferencia(seq.get(best).linea, seq.get(i).linea) == R.string.voz_palabra_conexion) {
            Planificador.Parada c = seq.get(i);
            f.add(Fragmento.comun(getString(R.string.voz_camina_conexion_prefijo)));
            f.add(Fragmento.estacion(nom(c)));
            f.add(Fragmento.comun(etiquetaLinea(baseLinea(c.linea), c.nombre)));
            return f;
        }
        String t = instruccionBajada(seq, best, tc);
        if (!t.isEmpty()) f.add(Fragmento.comun(t));
        return f;
    }

    /** "{estación} {etiqueta de línea}" de la parada de conexión (para "camina hasta la conexión con …"). */
    private String nombreConexion(List<Planificador.Parada> seq, int i) {
        Planificador.Parada p = seq.get(i);
        return nom(p) + " " + etiquetaLinea(baseLinea(p.linea), p.nombre);
    }

    /** Metrobús L4: "Ruta Norte"/"Ruta Sur" del tramo que empieza en i, por la primera de sus paradas que
     *  sirve UNA sola de las dos rutas (van por calles distintas: pedido del usuario, anunciarla al abordar
     *  o transbordar a L4). "" si todo el tramo va por estaciones que comparten ambas (cualquiera sirve). */
    private String rutaL4Tramo(List<Planificador.Parada> seq, int i) {
        for (int k = i; k < seq.size() && seq.get(k).linea == 4; k++) {
            int r = RutasMixtas.rutaL4(seq.get(k).nombre);
            if (r == 1) return getString(R.string.voz_ruta_norte);
            if (r == 2) return getString(R.string.voz_ruta_sur);
        }
        return "";
    }

    /** {@link #direccionTerminal} lista para HABLAR (Locuciones.nom: "UMB Tecámac", "Primero de Mayo"…).
     *  Antes se hablaba el nombre crudo: "Aborda una unidad con destino a Universidad Mexiquense del
     *  Bicentenario" y sin las demás correcciones de pronunciación. */
    private String vozDireccion(List<Planificador.Parada> seq, int i) {
        String t = Locuciones.nom(direccionTerminal(seq, i));
        return t != null ? t : "";
    }

    /** Terminal de DIRECCIÓN del tramo que inicia en i. Metrobús (salvo L4): la terminal del SERVICIO
     *  que te lleva sin bajarte y termina más cerca de donde bajas (pedido del usuario, dic 2026: "las
     *  terminales de la ruta que se está tomando y no de la línea general"; antes se decía el extremo de
     *  la línea). Mixtas y L2/L4/L7 sin servicio que cubra: la terminal que calculó el planificador o el
     *  extremo de la línea; Mexibús/Mexicable, la terminal oficial del sentido. */
    private String direccionTerminal(List<Planificador.Parada> seq, int i) {
        Planificador.Parada p = seq.get(i);
        int base = baseLinea(p.linea);
        int fin = i;
        while (fin + 1 < seq.size() && mismoTramo(seq.get(fin + 1).linea, p.linea)) fin++;
        String t = null;
        // Metrobús de ORDEN LINEAL (1,3,5,6): el extremo de la línea en tu sentido, por el orden del
        // catálogo (no por Planificador.terminales(), cuyo orden en Metrobús es solo cosmético: en L3 y
        // L5 está al revés del catálogo).
        boolean lineal = base == 1 || base == 3 || base == 5 || base == 6;
        // Recorrido MIXTO (la misma unidad sigue a otra línea sin transbordo, p. ej. A31 de L1 a L3): su
        // dirección es la terminal de ESA ruta, que ya calculó el planificador.
        boolean mixta = base < 100 && fin + 1 < seq.size() && !seq.get(fin + 1).transbordo
                && baseLinea(seq.get(fin + 1).linea) != base && baseLinea(seq.get(fin + 1).linea) < 100;
        if (mixta) t = terminalPlanificador(seq, i);
        // Metrobús (salvo L4): terminal del SERVICIO que te lleva sin bajarte y termina más cerca de donde
        // bajas (Horarios.terminalServicio), igual que la pantalla del planificador.
        if (t == null && !mixta && base < 100 && base != 4)
            t = Horarios.terminalServicio(this, base, seq.get(i).nombre, seq.get(fin).nombre, java.util.Calendar.getInstance());
        if (t != null) {
            // ya resuelta (servicio o mixta)
        } else if (lineal) {
            Linea l = GtfsRepository.porNumero(this, base);
            if (l != null && l.estaciones != null && !l.estaciones.isEmpty()) {
                int ia = Horarios.idxEnLinea(l, seq.get(i).nombre);
                int ib = Horarios.idxEnLinea(l, seq.get(fin).nombre);
                if (ia >= 0 && ib >= 0 && ia != ib)
                    t = Horarios.nomNombre(l.estaciones.get(ib > ia ? l.ultimaReal() : 0).nombre);
            }
        }
        // Couplets de Metrobús (L2/L4/L7): su línea base no es lineal, así que se usa la terminal que ya
        // calculó el planificador para este tramo (el conteo por transbordos casa con sus tramos).
        else if (base == 2 || base == 4 || base == 7) t = terminalPlanificador(seq, i);
        // Circuitos L2A/L3A: hacia su estación de retorno a la ida, hacia la de salida a la vuelta.
        if (t == null) t = Planificador.terminalCircuito(this, p.linea, seq.get(i).nombre);
        if (t == null) t = terminalSentido(seq, i);
        // Salvaguarda: la dirección nunca debe ser la MISMA estación donde vas/abordas; si lo fuera
        // (datos raros), usa el final del tramo (tu destino en esta línea).
        String aqui = Horarios.nomNombre(seq.get(i).nombre);
        if (t == null || Planificador.norm(t).equals(Planificador.norm(aqui))) t = Horarios.nomNombre(seq.get(fin).nombre);
        return t;
    }

    /** Terminal del SENTIDO de viaje del tramo que empieza en i: la estación extrema de la línea hacia la
     *  que avanza la secuencia. Respaldo: la última parada del tramo (donde bajas/terminas). */
    private String terminalSentido(List<Planificador.Parada> seq, int i) {
        Planificador.Parada p = seq.get(i);
        int base = baseLinea(p.linea);
        int fin = i;
        while (fin + 1 < seq.size() && mismoTramo(seq.get(fin + 1).linea, p.linea)) fin++;
        Linea l = GtfsRepository.porNumero(this, p.linea);
        // ia/ib se resuelven contra el ORDINARIO del mismo claveTerminal (Planificador.claveTerminal,
        // que a diferencia de baseLinea() de ARRIBA NO colapsa ramales -- solo ordinario↔exprés), no
        // contra el catálogo de p.linea: el tramo puede extenderse por un cambio exprés→ordinario SIN
        // transbordo real (mismo baseLinea, ver el bucle de 'fin'), y el catálogo del exprés suele ser
        // un subconjunto reducido que puede NO incluir el nombre donde cae 'fin'. Defecto real
        // confirmado (reporte del usuario): Bosques del Valle→IPN en Mexibús L2 Exprés (122) anunciaba
        // "Puente de Fierro" (donde el A* sigue en ordinario) en vez de la terminal real -- idxEnLinea
        // fallaba contra la lista reducida de 122 y caía al respaldo crudo de abajo. El ordinario
        // SIEMPRE contiene cada parada del exprés (mismo corredor/orden), así que no falla por esto.
        int claveDir = Planificador.claveTerminal(p.linea);
        Linea lDir = claveDir != p.linea ? GtfsRepository.porNumero(this, claveDir) : l;
        if (lDir != null && lDir.estaciones != null && !lDir.estaciones.isEmpty()) {
            int ia = Horarios.idxEnLinea(lDir, seq.get(i).nombre);
            int ib = Horarios.idxEnLinea(lDir, seq.get(fin).nombre);
            if (ia >= 0 && ib >= 0 && ia != ib) {
                // Preferir el nombre CANÓNICO de terminal (Planificador.terminales, curado a mano)
                // sobre el nombre crudo de la primera/última estación registrada en los datos de la
                // línea DEL SERVICIO ABORDADO (p.linea, no lDir): en un exprés ese extremo puede ser
                // un andén intermedio compartido con otra línea (p. ej. "Puente de Fierro" en Mexibús
                // L2 Exprés) en vez de la terminal real ("Ecatepec"). Si la línea no está en la tabla
                // canónica, cae al respaldo de siempre (extremos crudos del catálogo de p.linea).
                String[] canon = Planificador.terminales(p.linea);
                if (canon != null) return Horarios.nomNombre(ib > ia ? canon[1] : canon[0]);
                if (l != null && l.estaciones != null && !l.estaciones.isEmpty()) {
                    Estacion term = ib > ia ? l.estaciones.get(l.ultimaReal()) : l.estaciones.get(0);
                    return Horarios.nomNombre(term.nombre);
                }
            }
        }
        return Horarios.nomNombre(seq.get(fin).nombre);   // respaldo: última parada del tramo
    }

    /** Terminal (dirección) que el planificador calculó para el tramo que contiene la parada i. El índice
     *  de tramo = nº de transbordos hasta i (así se alinea con {@link #terminalesTramo}). null si no hay. */
    private static String terminalPlanificador(List<Planificador.Parada> seq, int i) {
        java.util.List<String> ts = terminalesTramo;
        if (ts == null || ts.isEmpty()) return null;
        int leg = 0;
        for (int k = 1; k <= i && k < seq.size(); k++) if (seq.get(k).transbordo) leg++;
        return (leg >= 0 && leg < ts.size()) ? ts.get(leg) : null;
    }

    // ---- Textos de voz de estación: lógica ÚNICA en Locuciones (la comparte la predescarga) ----

    private String vozTerminal(Planificador.Parada p, boolean llegada) {
        return Locuciones.vozTerminal(this, p.linea, p.nombre, p.pos, llegada);
    }

    private java.util.TreeSet<Integer> basesCorresp(Planificador.Parada p) {
        return Locuciones.basesCorresp(this, p.linea, p.nombre, p.pos);
    }

    private java.util.TreeSet<Integer> lineasEnEstacion(Planificador.Parada p) {
        return p == null ? new java.util.TreeSet<>() : Locuciones.lineasEnEstacion(this, p.linea, p.nombre, p.pos);
    }

    private String transferenciaTexto(int lineaActual, java.util.TreeSet<Integer> bases) {
        return Locuciones.transferenciaTexto(this, lineaActual, bases);
    }

    private String etiquetaLinea(int n, String estacion) {
        return Locuciones.etiquetaLinea(this, n, estacion);
    }

    private static int palabraTransferencia(int lineaActual, int lineaOtra) {
        return Locuciones.palabraTransferencia(lineaActual, lineaOtra);
    }

    private static boolean esTerminal(Planificador.Parada p) {
        return Locuciones.esTerminal(p.linea, p.nombre);
    }

    private static int baseLinea(int n) {
        return Locuciones.baseLinea(n);
    }

    /** Clave de servicio: une ordinario↔exprés de la misma línea (104↔124), pero NO los ramales. */
    private static int claveServicio(int n) { return (n >= 121 && n <= 124) ? (100 + n % 10) : n; }

    /** ¿Dos paradas son ANDENES CO-UBICADOS del mismo lugar (para no repetir avisos)? Igual que
     *  {@link #mismaEstacion} pero además acepta el MISMO NÚCLEO de nombre a corta distancia, para casar
     *  andenes de distinto sistema cuyo nombre difiere por el paréntesis de conexión (p. ej. Indios Verdes
     *  "…" ↔ "Indios Verdes (conexión Metrobús L1 y L7)"). El límite de distancia evita casar estaciones
     *  homónimas lejanas. */
    static boolean coUbicada(Planificador.Parada a, Planificador.Parada b) {
        if (mismaEstacion(a, b)) return true;
        if (a == null || b == null || a.pos == null || b.pos == null) return false;
        return Locuciones.nucleoCoincide(a.nombre, b.nombre) && Linea.distancia(a.pos, b.pos) < 350.0;
    }

    /** ¿Dos paradas son la MISMA estación física? Ordinario↔exprés de la misma línea, o mismo nombre
     *  normalizado (correspondencia con el mismo nombre, p. ej. Puente de Fierro L2↔L4). */
    private static boolean mismaEstacion(Planificador.Parada a, Planificador.Parada b) {
        if (a == null || b == null) return false;
        // OJO: claveServicio(n) devuelve n para cualquier línea no exprés, así que comparar solo la
        // clave sin exigir líneas DISTINTAS haría "misma estación" a cualquier par de la misma línea
        // (a.linea == b.linea siempre cumple), rompiendo el cálculo de la próxima parada a anunciar.
        if (a.linea != b.linea && claveServicio(a.linea) == claveServicio(b.linea)) return true;
        return Planificador.norm(Planificador.sinMxb(a.nombre))
                .equals(Planificador.norm(Planificador.sinMxb(b.nombre)));
    }

    /** Consejo de seguridad aleatorio (o null, para que no salga siempre). */
    private String tipAleatorio(int linea) {
        if (Math.random() < 0.5) return null;
        java.util.List<Integer> tips = new java.util.ArrayList<>();
        tips.add(R.string.voz_tip_espacios);
        tips.add(R.string.voz_tip_objetos);
        tips.add(R.string.voz_tip_correr);
        if (linea >= 100 && linea < 200) tips.add(R.string.voz_tip_rosa);   // unidades rosas: exclusivas de Mexibús
        return getString(tips.get((int) (Math.random() * tips.size())));
    }

    /**
     * Elige la mejor voz femenina en español (México &gt; EE.UU. &gt; España) entre las que
     * ofrezca el motor TTS instalado. Es la aproximación más cercana a la voz "Ximena"
     * (el modelo clonado real vive en Fish Audio/el backend, no puede empaquetarse en la app).
     */
    private void seleccionarVozFemenina() {
        try {
            java.util.Set<Voice> voces = tts.getVoices();
            if (voces == null || voces.isEmpty()) return;
            Voice mejor = null;
            int mejorPuntaje = -1;
            for (Voice v : voces) {
                if (v == null || v.getLocale() == null) continue;
                String lang = v.getLocale().getLanguage();
                if (!"es".equalsIgnoreCase(lang)) continue;
                int p = 0;
                String pais = v.getLocale().getCountry();
                if ("MX".equalsIgnoreCase(pais)) p += 40;
                else if ("US".equalsIgnoreCase(pais)) p += 25;
                else if ("ES".equalsIgnoreCase(pais)) p += 15;
                String n = v.getName() != null ? v.getName().toLowerCase(Locale.ROOT) : "";
                if (n.contains("fem") || n.contains("female") || n.contains("-f-")
                        || n.matches(".*-x-\\w*f\\w*")) p += 30;   // pistas de voz femenina
                if (!v.isNetworkConnectionRequired()) p += 5;      // prioriza voz local
                if (v.getQuality() >= Voice.QUALITY_HIGH) p += 5;
                if (p > mejorPuntaje) { mejorPuntaje = p; mejor = v; }
            }
            if (mejor != null) tts.setVoice(mejor);
        } catch (Throwable ignore) {}
    }

    private Bitmap pictograma(String icono) {
        // El pictograma se muestra a ~44dp; se decodifica reducido (helper compartido).
        int destPx = Math.round(48 * getResources().getDisplayMetrics().density);
        return Iconos.pictograma(this, icono, destPx);
    }

    /** Icono de estación para la notificación: pictograma (nuevos) o PUNTO del color (antiguos). */
    private Bitmap pico(Planificador.Parada p) {
        if (p == null) return null;
        Bitmap b = pictograma(p.icono);
        if (b != null) return b;
        int px = Math.round(48 * getResources().getDisplayMetrics().density);
        Bitmap dot = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(dot);
        android.graphics.Paint pa = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pa.setColor(0xFFFFFFFF); c.drawCircle(px / 2f, px / 2f, px * 0.30f, pa);
        pa.setColor(p.color);    c.drawCircle(px / 2f, px / 2f, px * 0.22f, pa);
        return dot;
    }

    /** Detecta exceso de velocidad (umbral {@link #UMBRAL_VELOCIDAD_KMH}) con histéresis: no repite el
     *  aviso en cada fix mientras sigues arriba del umbral, solo se reactiva al bajar lo suficiente
     *  ({@link #UMBRAL_VELOCIDAD_RESET_KMH}). Requiere que el proveedor de ubicación reporte velocidad
     *  (Location.hasSpeed()); si no, no hay forma de saberlo y simplemente no avisa. */
    private void revisarVelocidad(android.location.Location l) {
        ultimaVelocidadKmh = l.hasSpeed() ? l.getSpeed() * 3.6f : -1f;
        if (ultimaVelocidadKmh < 0) return;
        long ahora = System.currentTimeMillis();
        if (episodioVelocidad != null) episodioVelocidad.agregar(ahora, l.getLatitude(), l.getLongitude(), ultimaVelocidadKmh);
        if (ultimaVelocidadKmh >= UMBRAL_VELOCIDAD_KMH) {
            // Empieza un episodio: se registra cada lectura hasta que baje del umbral de reinicio.
            if (episodioVelocidad == null)
                episodioVelocidad = new EpisodioVelocidad(UMBRAL_VELOCIDAD_KMH, ahora,
                        l.getLatitude(), l.getLongitude(), ultimaVelocidadKmh);
            // Solo avisa cuando ya es exceso: pasó el límite + 6 % o lleva más de 1 min arriba del límite.
            if (!avisoVelocidad && episodioVelocidad.esExceso()) {
                avisoVelocidad = true;
                avisarExcesoVelocidad(episodioVelocidad.maxKmh());
            }
        } else if (ultimaVelocidadKmh < UMBRAL_VELOCIDAD_RESET_KMH) {
            avisoVelocidad = false;
            cerrarEpisodioVelocidad();
        }
    }

    /** Episodio de exceso de velocidad en curso (null = ninguno). */
    private EpisodioVelocidad episodioVelocidad;

    /** Cierra el episodio (bajó la velocidad, o terminó el recorrido): guarda su reporte PDF en
     *  Documentos/reportesGeoMB y actualiza la notificación con los datos completos. */
    private void cerrarEpisodioVelocidad() {
        final EpisodioVelocidad ep = episodioVelocidad;
        episodioVelocidad = null;
        if (ep == null || !ep.esExceso()) return;   // dentro de la tolerancia (≤6 % y ≤1 min): sin reporte
        List<Planificador.Parada> seq = paradas;
        int idx = Math.max(0, Math.min(actualIdx, seq == null || seq.isEmpty() ? 0 : seq.size() - 1));
        final int linea = (seq != null && !seq.isEmpty()) ? seq.get(idx).linea : 0;
        final String sentido = direccionDeLineaActual();
        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            try {
                android.net.Uri guardado = ReportesGeoMB.guardarExcesoVelocidad(app, ep, linea, sentido);
                handler.post(() -> avisarEpisodioGuardado(ep, linea, sentido, guardado != null));
            } catch (Throwable t) {
                android.util.Log.w("GeoMB", "RecorridoService: no se guardó el reporte de velocidad", t);
            }
        }, "reporte-velocidad").start();
    }

    /** Reemplaza el aviso de exceso con el resumen del episodio; al tocarlo arma el reporte con todo. */
    private void avisarEpisodioGuardado(EpisodioVelocidad ep, int linea, String sentido, boolean guardado) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(CANAL_VELOCIDAD,
                    getString(R.string.canal_velocidad), NotificationManager.IMPORTANCE_DEFAULT));
        }
        double[] ini = ep.inicio();
        Intent i = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_REPORTAR_VELOCIDAD, true)
                .putExtra(MainActivity.EXTRA_VEL_LINEA, linea)
                .putExtra(MainActivity.EXTRA_VEL_TERMINAL, sentido)
                .putExtra(MainActivity.EXTRA_VEL_KMH, ep.maxKmh())
                .putExtra(MainActivity.EXTRA_VEL_MOMENTO, ep.inicioMs())
                .putExtra(MainActivity.EXTRA_VEL_LAT, ini[0])
                .putExtra(MainActivity.EXTRA_VEL_LON, ini[1])
                .putExtra(MainActivity.EXTRA_VEL_LAT_FIN, ep.fin()[0])
                .putExtra(MainActivity.EXTRA_VEL_LON_FIN, ep.fin()[1])
                .putExtra(MainActivity.EXTRA_VEL_DESC, ep.descripcion());
        PendingIntent pi = PendingIntent.getActivity(this, 2, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        String texto = getString(R.string.velocidad_episodio_texto, Math.round(ep.maxKmh()),
                EpisodioVelocidad.duracion(ep.msArribaDelUmbral()))
                + (guardado ? " " + getString(R.string.velocidad_guardado_en) : "");
        // Mexibús/Mexicable: el reporte necesita el económico -- se pide aquí mismo, diciendo dónde
        // encontrarlo en la unidad (al tocar se abre la ventana para escribirlo y luego el correo).
        boolean pideEco = linea >= 100;
        if (pideEco) texto += "\n\n" + getString(R.string.reporte_eco_donde);
        Notification n = new NotificationCompat.Builder(this, CANAL_VELOCIDAD)
                .setSmallIcon(R.drawable.ic_route)
                .setContentTitle(getString(pideEco ? R.string.velocidad_eco_titulo : R.string.velocidad_exceso_titulo))
                .setContentText(texto)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(texto))
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi)
                .addAction(R.drawable.ic_route, getString(pideEco ? R.string.velocidad_eco_accion : R.string.velocidad_reportar), pi)
                .build();
        nm.notify(ID_VELOCIDAD, n);
    }

    /** Notificación (canal aparte, APARTE de la del recorrido en curso: esa es de baja prioridad y
     *  fija; esta es puntual y sí debe sonar/asomarse) preguntando si se quiere reportar el exceso de
     *  velocidad. Al tocarla (o su acción) abre MainActivity, que arma el correo prellenado vía
     *  ReporteIrregularidad -- el usuario revisa y decide si lo manda, igual que cualquier otro
     *  reporte de la app. */
    private void avisarExcesoVelocidad(float kmh) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(new NotificationChannel(CANAL_VELOCIDAD,
                    getString(R.string.canal_velocidad), NotificationManager.IMPORTANCE_DEFAULT));
        }
        List<Planificador.Parada> seq = paradas;
        int idx = Math.max(0, Math.min(actualIdx, seq == null || seq.isEmpty() ? 0 : seq.size() - 1));
        int linea = (seq != null && !seq.isEmpty()) ? seq.get(idx).linea : 0;
        PendingIntent pi = piReportarVelocidad(linea, ultimaPos, kmh);
        Notification n = new NotificationCompat.Builder(this, CANAL_VELOCIDAD)
                .setSmallIcon(R.drawable.ic_route)
                .setContentTitle(getString(R.string.velocidad_exceso_titulo))
                .setContentText(getString(R.string.velocidad_exceso_texto, Math.round(kmh)))
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(pi)
                .addAction(R.drawable.ic_route, getString(R.string.velocidad_reportar), pi)
                .build();
        nm.notify(ID_VELOCIDAD, n);
    }

    /** Sentido para el reporte de velocidad: la terminal de la LÍNEA en la que vas, hacia donde vas
     *  (antes iba el destino final del viaje: "Hacia Instituto Politécnico Nacional" viajando en
     *  Mexibús L4 hacia La Raza). */
    private String direccionDeLineaActual() {
        List<Planificador.Parada> seq = paradas;
        if (seq == null || seq.isEmpty()) return null;
        int idx = Math.max(0, Math.min(actualIdx, seq.size() - 1));
        int base = baseLinea(seq.get(idx).linea), ini = idx;
        while (ini > 0 && baseLinea(seq.get(ini - 1).linea) == base) ini--;
        try { return direccionTerminal(seq, ini); } catch (Exception e) { return null; }
    }

    private PendingIntent piReportarVelocidad(int linea, com.google.android.gms.maps.model.LatLng pos, float kmh) {
        Intent i = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_REPORTAR_VELOCIDAD, true)
                .putExtra(MainActivity.EXTRA_VEL_LINEA, linea)
                .putExtra(MainActivity.EXTRA_VEL_TERMINAL, direccionDeLineaActual())
                .putExtra(MainActivity.EXTRA_VEL_KMH, kmh)
                .putExtra(MainActivity.EXTRA_VEL_MOMENTO, System.currentTimeMillis());   // hora del hecho, no del envío
        if (pos != null) {
            i.putExtra(MainActivity.EXTRA_VEL_LAT, pos.latitude);
            i.putExtra(MainActivity.EXTRA_VEL_LON, pos.longitude);
        }
        return PendingIntent.getActivity(this, 2, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private void crearCanal() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel(CANAL,
                    getString(R.string.canal_recorrido), NotificationManager.IMPORTANCE_LOW));
        }
    }

    private PendingIntent piAbrir() {
        Intent i = new Intent(this, MainActivity.class)
                .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_ABRIR_RUTA, true);
        return PendingIntent.getActivity(this, 0, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private PendingIntent piDetener() {
        Intent i = new Intent(this, RecorridoService.class).setAction(ACCION_DETENER);
        return PendingIntent.getService(this, 1, i,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification construir(String proxima, String estado, Bitmap picProx,
                                  String anterior, Bitmap picAnt, String posterior, Bitmap picPost,
                                  String origenViaje, String destinoViaje, int colorLinea, int lineaProxima,
                                  int lineaAnterior, int lineaPosterior) {
        RemoteViews rv = new RemoteViews(getPackageName(), R.layout.notif_recorrido);
        // Nombres de estación (bitmap, no TextView de RemoteViews): Tipo Metro para Metrobús/
        // Mexicable; Mexibús imita su señalética real según línea y modo de iconografía (ver
        // Tipografia.fuenteEstacion()), igual en el nombre grande de arriba y en las 3 etiquetas
        // anterior/próxima/posterior bajo cada pictograma -- así el nombre siempre combina con
        // el icono que tiene encima. SIN negrita: Montserrat Black ya es un peso muy grueso de por
        // sí, y pedirle además la negrita SINTÉTICA de Android (Typeface.create(tf, BOLD) sobre
        // una fuente que no trae una variante "bold" propia) hace que algunos fabricantes
        // (Xiaomi/MIUI en particular) descarten la tipografía personalizada y caigan de vuelta a
        // su propia fuente del sistema -- de ahí que se viera "MI" en vez de Montserrat/Rounded Elegance.
        Bitmap nombreBmp = Tipografia.render(this, proxima, 20f, 0xFFC8103E, false, lineaProxima);
        if (nombreBmp != null) {
            rv.setImageViewBitmap(R.id.nr_estacion, nombreBmp);
            rv.setContentDescription(R.id.nr_estacion, proxima);
        }
        Bitmap nomProxBmp = Tipografia.render(this, proxima, 9f, 0xFFC8103E, false, lineaProxima);
        Bitmap nomAntBmp = Tipografia.render(this, anterior, 9f, 0xFF8A8A8A, false, lineaAnterior);
        Bitmap nomPostBmp = Tipografia.render(this, posterior, 9f, 0xFF8A8A8A, false, lineaPosterior);
        if (nomProxBmp != null) { rv.setImageViewBitmap(R.id.nr_nom_prox, nomProxBmp); rv.setContentDescription(R.id.nr_nom_prox, proxima); }
        if (nomAntBmp != null) { rv.setImageViewBitmap(R.id.nr_nom_ant, nomAntBmp); rv.setContentDescription(R.id.nr_nom_ant, anterior); }
        if (nomPostBmp != null) { rv.setImageViewBitmap(R.id.nr_nom_post, nomPostBmp); rv.setContentDescription(R.id.nr_nom_post, posterior); }
        rv.setTextViewText(R.id.nr_estado, estado);
        String aviso = avisoReciente();
        if (aviso != null) {
            rv.setTextViewText(R.id.nr_aviso, getString(R.string.notif_aviso_fmt, aviso));
            rv.setViewVisibility(R.id.nr_aviso, android.view.View.VISIBLE);
        }
        rv.setTextViewText(R.id.nr_origen, getString(R.string.notif_origen_fmt, origenViaje));
        rv.setTextViewText(R.id.nr_destino, getString(R.string.notif_destino_fmt, destinoViaje));
        if (picProx != null) rv.setImageViewBitmap(R.id.nr_ic_prox, picProx);
        if (picAnt != null) rv.setImageViewBitmap(R.id.nr_ic_ant, picAnt);
        if (picPost != null) rv.setImageViewBitmap(R.id.nr_ic_post, picPost);

        // Vista COLAPSADA / pantalla de bloqueo: contenido ESTÁNDAR (título + texto + barra de progreso
        // nativa). Así se ve siempre, aunque la pantalla esté bloqueada o el sistema no renderice el
        // layout propio. El RemoteViews bonito queda SOLO para la vista expandida (setCustomBigContentView).
        String titulo = getString(R.string.notif_proxima) + ": " + proxima;
        int color = colorLinea != 0 ? colorLinea : 0xFFC8103E;   // cambia con la línea actual del tramo
        List<Planificador.Parada> seq = paradas;
        int total = (seq != null && seq.size() > 1) ? seq.size() - 1 : 1;
        int avance = Math.max(0, Math.min(total, actualIdx));
        return new NotificationCompat.Builder(this, CANAL)
                .setSmallIcon(R.drawable.ic_route)
                .setContentTitle(titulo)
                // Con un aviso de voz reciente, el texto de la notificación es ese aviso (subtítulo para
                // quien no lo escucha); si no, el estado del viaje de siempre.
                .setContentText(aviso != null ? aviso : estado)
                .setProgress(total, avance, false)   // barra de progreso estándar (visible bloqueada)
                .setStyle(new NotificationCompat.DecoratedCustomViewStyle())
                .setCustomBigContentView(rv)          // solo la vista EXPANDIDA usa el layout propio
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(piAbrir())
                .addAction(R.drawable.ic_route, getString(R.string.recorrido_detener), piDetener())
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setColorized(true)
                .setColor(color)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private boolean tienePermiso() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** Corta el stream continuo de ubicación (batería). */
    private void detenerUbicacion() {
        if (!recibiendo) return;
        recibiendo = false;
        cadenciaIniciada = false;   // el próximo pedirUbicacion() debe arrancar de nuevo en modo rápido
        cadenciaRapida = true;
        if (loc != null) loc.removeLocationUpdates(locCb);
    }

    @Override public void onDestroy() {
        cerrarEpisodioVelocidad();   // termina el recorrido a media alta velocidad: igual se guarda
        activo = false; actualIdx = -1; ultimaPos = null;
        ultimaVelocidadKmh = -1f; avisoVelocidad = false;
        corresPendienteIdx = -1;
        detenerUbicacion();
        handler.removeCallbacksAndMessages(null);   // cancela tick y el stopSelf diferido
        destruido = true;                            // invalida cualquier voz pendiente/en cola
        colaVoz.clear();
        soltarActual();
        soltarFocoAudio();   // por si se detiene el recorrido a media reproducción
        if (tts != null) { tts.stop(); tts.shutdown(); tts = null; }
        // Quita la notificación al terminar/detener la ruta (finalizar ruta o llegada al destino).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm != null) { nm.cancel(ID); nm.cancel(ID_VELOCIDAD); }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
