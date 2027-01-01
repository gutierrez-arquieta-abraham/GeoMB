package com.memegrados.GeoMB;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

/**
 * Bloqueo de acceso por DISPOSITIVO o por RED que fija el backend en {@code /admin/bloqueos}
 * (admin_bloqueos.py) cuando se incumplen los Términos y condiciones -- p. ej. usar la información
 * de GeoMB para fines propios sin autorización.
 *
 * Mismo patrón que {@link ActualizacionObligatoria}: al arrancar se consulta
 * {@link Config#PATH_ACCESO} (con el header X-Device-ID que pone {@link Backend}); el último estado
 * se guarda en SharedPreferences para respetarlo sin internet. Además {@link Backend} lo marca al
 * instante ({@link #forzarEnMemoria}) si CUALQUIER llamada recibe 403 "acceso_bloqueado". Ante
 * cualquier duda (nunca se ha leído, JSON inválido, sin conexión) NO se bloquea; y si el servidor
 * responde que ya no hay bloqueo, se levanta.
 */
public final class AccesoBloqueado {

    private static final String PREFS = "acceso_bloqueado";
    private static final String K_BLOQ = "bloqueado";
    private static final String K_MOTIVO = "motivo";

    private static final java.util.concurrent.ExecutorService EXEC =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    private static volatile boolean bloqueado = false;
    private static volatile String motivo = "";
    private static volatile boolean cargado = false;

    private AccesoBloqueado() {}

    public static boolean bloqueado() { return bloqueado; }

    /** Motivo que escribió el administrador ("" si no dio uno). */
    public static String motivo() { return motivo == null ? "" : motivo; }

    /** Texto del aviso: explicación + motivo (si lo hay) + cómo aclararlo o eliminar la cuenta. */
    public static String mensaje(Context ctx) {
        String m = motivo();
        return ctx.getString(R.string.acceso_bloqueado_mensaje)
                + (m.isEmpty() ? "" : "\n\n" + ctx.getString(R.string.acceso_bloqueado_motivo, m))
                + "\n\n" + ctx.getString(R.string.acceso_bloqueado_contacto);
    }

    /** Abre los Términos y condiciones en el navegador (sin cerrar el aviso). */
    public static void abrirTerminos(Context ctx) {
        try {
            ctx.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse(Config.BASE_URL + "/terms")));
        } catch (Exception ignore) {}   // sin navegador
    }

    static void resetParaPruebas() {
        bloqueado = false;
        motivo = "";
        cargado = false;
    }

    /** Carga el último estado guardado (síncrono, sin red). Idempotente. */
    public static void cargar(Context ctx) {
        if (cargado) return;
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        bloqueado = p.getBoolean(K_BLOQ, false);
        motivo = p.getString(K_MOTIVO, "");
        cargado = true;
    }

    /** Consulta el estado en segundo plano. {@code alCambiar} corre en el hilo principal solo si
     *  pasó de NO bloqueado a bloqueado. */
    public static void refrescar(Context ctx, Runnable alCambiar) {
        final Context app = ctx.getApplicationContext();
        cargar(app);
        EXEC.execute(() -> {
            try {
                JSONObject o;
                try {
                    o = new JSONObject(Backend.descargarConSesion(Config.PATH_ACCESO));
                } catch (Exception e) {
                    return;   // sin internet o backend caído: se queda el último estado conocido
                }
                aplicar(app, o.optBoolean("bloqueado", false), o.optString("motivo", ""), alCambiar);
            } catch (Throwable t) {   // un error en este hilo cerraría la app
                android.util.Log.w("GeoMB", "AccesoBloqueado: fallo en segundo plano", t);
            }
        });
    }

    /** Lo llama {@link Backend} al recibir 403 "acceso_bloqueado" (sin Context: solo memoria; el
     *  próximo {@link #refrescar} lo persiste). true si este cambio activó el bloqueo. */
    static boolean forzarEnMemoria(String motivoRecibido) {
        boolean antes = bloqueado;
        bloqueado = true;
        if (motivoRecibido != null && !motivoRecibido.isEmpty()) motivo = motivoRecibido;
        return !antes;
    }

    private static void aplicar(Context app, boolean nuevo, String nuevoMotivo, Runnable alCambiar) {
        boolean antes = bloqueado;
        bloqueado = nuevo;
        motivo = nuevoMotivo == null ? "" : nuevoMotivo;
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(K_BLOQ, nuevo).putString(K_MOTIVO, motivo).apply();
        if (!antes && nuevo && alCambiar != null) {
            new Handler(Looper.getMainLooper()).post(() -> {
                try { alCambiar.run(); } catch (Exception e) {
                    Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "AccesoBloqueado.aplicar", String.valueOf(e.getMessage()));
                }
            });
        }
    }
}
