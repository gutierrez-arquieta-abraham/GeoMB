package com.memegrados.GeoMB;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Red de seguridad contra cierres inesperados.
 * <ul>
 *   <li><b>Hilo principal</b>: corre el {@code Looper} dentro de un try/catch. Una excepción en un
 *       clic, un {@code Handler.post}, un callback de red o un cuadro de dibujo se registra en
 *       {@link Telemetria} y la app sigue viva en vez de cerrarse.</li>
 *   <li><b>Hilos de fondo</b>: una excepción no atrapada termina solo ese hilo (queda registrada);
 *       el proceso sigue.</li>
 * </ul>
 * Excepciones que NO se tragan (se deja que la app se cierre como siempre, para no dejar una
 * pantalla negra o a medias): las que ocurren mientras Android crea/reanuda una Activity, un
 * Service, un Receiver o la Application, y las ráfagas (más de {@link #MAX_RAFAGA} en
 * {@link #VENTANA_MS}: algo falla en cada cuadro y seguir solo congelaría la app).
 */
public final class Blindaje {

    private static final String TAG = "GeoMB-Blindaje";
    private static final int MAX_RAFAGA = 8;
    private static final long VENTANA_MS = 10_000;

    private static final long[] recientes = new long[MAX_RAFAGA];
    private static int pos = 0;
    private static volatile boolean instalado = false;

    private Blindaje() {}

    /** Llamar una vez desde {@code Application.onCreate()}, DESPUÉS de Telemetria.instalarCapturaErrores. */
    public static void instalar(Context c) {
        if (instalado) return;
        instalado = true;
        final Context app = c.getApplicationContext();

        // Hilos de fondo: registrar y dejar morir solo ese hilo.
        final Thread.UncaughtExceptionHandler previo = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((hilo, error) -> {
            if (hilo != Looper.getMainLooper().getThread() && !esFatal(error)) {
                registrar(app, "hilo:" + hilo.getName(), error);
                return;
            }
            if (previo != null) previo.uncaughtException(hilo, error);
        });

        // Hilo principal: el siguiente mensaje de la cola toma el control del Looper.
        new Handler(Looper.getMainLooper()).post(() -> {
            while (true) {
                try {
                    Looper.loop();
                    return;   // quit() del Looper principal: no ocurre en una app normal
                } catch (Throwable t) {
                    if (esFatal(t) || enCicloDeVida(t) || rafaga()) {
                        // Se cierra como siempre: se relanza al Looper original, de ahí al manejador
                        // global (Telemetria guarda el crash) y Android termina el proceso.
                        if (t instanceof RuntimeException) throw (RuntimeException) t;
                        if (t instanceof Error) throw (Error) t;
                        throw new RuntimeException(t);
                    }
                    registrar(app, "main", t);
                }
            }
        });
    }

    /** Errores de la VM (memoria agotada, etc.): no hay forma sana de seguir. */
    private static boolean esFatal(Throwable t) {
        return t instanceof VirtualMachineError || t instanceof ThreadDeath || t instanceof LinkageError;
    }

    /** ¿La excepción ocurrió mientras Android levantaba/reanudaba un componente? */
    static boolean enCicloDeVida(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            for (StackTraceElement e : c.getStackTrace()) {
                if (!"android.app.ActivityThread".equals(e.getClassName())) continue;
                String m = e.getMethodName();
                if (m.startsWith("performLaunch") || m.startsWith("handleLaunch")
                        || m.startsWith("performResume") || m.startsWith("handleResume")
                        || m.startsWith("performStart") || m.startsWith("handleStart")
                        || m.startsWith("handleBindApplication") || m.startsWith("handleCreateService")
                        || m.startsWith("handleServiceArgs") || m.startsWith("handleReceiver")
                        || m.startsWith("handleRelaunch") || m.startsWith("performRestart")) return true;
            }
            if (c.getCause() == c) break;
        }
        return false;
    }

    private static synchronized boolean rafaga() {
        long ahora = System.currentTimeMillis();
        long masVieja = recientes[pos];
        recientes[pos] = ahora;
        pos = (pos + 1) % MAX_RAFAGA;
        return masVieja > 0 && ahora - masVieja < VENTANA_MS;
    }

    private static void registrar(Context app, String donde, Throwable t) {
        Log.e(TAG, "Excepción atrapada (" + donde + ")", t);
        try {
            Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "blindaje:" + donde, resumen(t));
        } catch (Throwable ignore) {}
        // Crashlytics ve solos los cierres; estos errores los atrapa Blindaje y la app sigue,
        // así que se mandan como "no fatales" para verlos también en la consola de Firebase.
        try {
            com.google.firebase.crashlytics.FirebaseCrashlytics cr = com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance();
            cr.setCustomKey("donde", donde);
            cr.recordException(t);
        } catch (Throwable ignore) {}
    }

    /** "Clase: mensaje @ primeras líneas de la pila" (corto, para Telemetria). */
    static String resumen(Throwable t) {
        StringBuilder b = new StringBuilder(String.valueOf(t));
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; i < Math.min(6, st.length); i++) b.append(" @ ").append(st[i]);
        return b.length() > 1500 ? b.substring(0, 1500) : b.toString();
    }
}
