package com.memegrados.GeoMB;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Descarga el estado actual de afectaciones de Mexibús que publica el backend
 * ({@code /data/afectaciones_mexibus.json}, generado por mexibus_afectaciones.py) y lo
 * inyecta en {@link Manifestaciones} para que el panel de estado del servicio lo muestre.
 *
 * Formato:  {"actualizado":<epoch>, "afectaciones":[{"linea":102,"estado":"Sin servicio",
 *                                                    "lugar":"Tultitlán","info":"..."}]}
 */
// ============================================================
// CLASE    : AfectacionesMexibus
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Descarga del backend el estado actual de afectaciones que sirve el panel
// (/data/afectaciones_mexibus.json — que en realidad ya trae Mexibús Y
// Metrobús Y avisos manuales fusionados) y lo INYECTA en Manifestaciones
// para que el panel de estado del servicio lo muestre.
//
// Además calcula qué estaciones BLOQUEAR para el ruteo según el aviso:
//   - circuito → habilita solo los tramos que operan;
//   - "sin servicio" → bloquea toda la línea;
//   - "paso de largo" → bloquea solo la estación afectada.
// Salvaguarda: si un circuito no mapea a estaciones reales, no bloquea nada.
//
// Corre en segundo plano (executor) y avisa al terminar en el hilo principal.
// ============================================================
public final class AfectacionesMexibus {

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AfectacionesMexibus() {}

    /** Descarga en segundo plano, actualiza el panel y bloquea el ruteo de líneas "sin servicio".
     *  {@code alTerminar} corre en el hilo principal. */
    public static void refrescar(Context ctx, Runnable alTerminar) {
        final Context app = ctx.getApplicationContext();
        HorariosTemporales.refrescar(app);   // horarios especiales aprobados en el panel (cada 10 min)
        EXEC.execute(() -> {
            try {
                List<Manifestaciones.Afectacion> lista = new ArrayList<>();
                Set<String> bloq = new HashSet<>();   // estaciones a bloquear (líneas suspendidas)
                java.util.Map<String, Set<String>> mbSentido = new java.util.HashMap<>();   // Metrobús, un sentido
                try {
                    String json = Backend.descargar(Config.PATH_AFECT_MXB);   // con failover
                    JSONObject o = new JSONObject(json);
                    JSONArray arr = o.optJSONArray("afectaciones");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject a = arr.getJSONObject(i);
                            int linea = a.optInt("linea", 0);
                            if (linea <= 0) continue;
                            String estado = a.isNull("estado") ? "" : a.optString("estado", "");
                            String lugar  = TextoAfectacion.limpiarLugar(a.isNull("lugar") ? "" : a.optString("lugar", ""));
                            String info   = TextoAfectacion.limpiarInfo(a.isNull("info") ? "" : a.optString("info", ""));
                            // categoría ESTADO → aparece en la tabla de estado por línea (no en el panel de elevadores).
                            // Si el servidor combinó varias afectaciones de la línea, trae "partes": una
                            // tarjeta por cada una (la fila combinada solo se usa para el bloqueo de ruteo).
                            JSONArray partes = a.optJSONArray("partes");
                            if (partes != null && partes.length() > 0) {
                                for (int k = 0; k < partes.length(); k++) {
                                    JSONObject p = partes.optJSONObject(k);
                                    if (p == null) continue;
                                    if (linea >= 1 && linea <= 7)
                                        sentidoMetrobus(app, linea, p.optString("estado", ""),
                                                TextoAfectacion.limpiarLugar(p.optString("lugar", "")),
                                                p.optString("info", ""), mbSentido);
                                    lista.add(new Manifestaciones.Afectacion("", linea,
                                            TextoAfectacion.limpiarLugar(p.isNull("lugar") ? "" : p.optString("lugar", "")),
                                            p.isNull("estado") ? "" : p.optString("estado", ""), "",
                                            TextoAfectacion.limpiarInfo(p.isNull("info") ? "" : p.optString("info", "")),
                                            false, Manifestaciones.C_ESTADO, p.optString("imagen", "")));
                                }
                            } else {
                                lista.add(new Manifestaciones.Afectacion("", linea, lugar, estado, "", info,
                                        false, Manifestaciones.C_ESTADO, a.optString("imagen", "")));
                                if (linea >= 1 && linea <= 7)
                                    sentidoMetrobus(app, linea, estado, lugar, a.optString("info", ""), mbSentido);
                            }
                            // Bloqueo de ruteo según el caso (suspensión total / circuito / paso de largo).
                            Linea l = GtfsRepository.porNumero(app, linea);
                            // Solo Mexibús/Mexicable: las filas de Metrobús que también trae el panel ya las
                            // interpreta (por estación, sentido y tramo) ManifestacionesService; aquí su
                            // estado genérico ("Sin servicio") cerraría la línea ENTERA por error.
                            if (l != null && linea >= 100) bloqueoLinea(l, estado, a.optJSONArray("circuito"), lugar, bloq);
                        }
                    }
                } catch (Exception e) {
                    // Sin conexión o sin archivo aún: no es error fatal, solo no hay datos Mexibús.
                    return;
                }
                boolean cambio = Manifestaciones.setMexibus(lista);
                Manifestaciones.setMexibusBloqueadas(bloq);
                cambio |= Manifestaciones.setMetrobusPorSentidoPanel(mbSentido);
                if (cambio && alTerminar != null) {
                    MAIN.post(() -> {
                        try { alTerminar.run(); } catch (Exception e) {
                            Telemetria.registrarError(app, Telemetria.ERR_EXCEPCION, "AfectacionesMexibus.refrescar", String.valueOf(e.getMessage()));
                        }
                    });
                }
            } catch (Throwable t) {   // un error en este hilo cerraría la app
                android.util.Log.w("GeoMB", "AfectacionesMexibus: fallo en segundo plano", t);
            }
        });
    }

    /** Agrega a {@code out} el cierre de un sentido de Metrobús que describe una fila del panel
     *  (ver {@link ManifestacionesService#estacionesSentidoMetrobus}), con las estaciones reales de esa línea. */
    private static void sentidoMetrobus(Context app, int linea, String estado, String lugar, String info,
                                        java.util.Map<String, Set<String>> out) {
        Linea l = GtfsRepository.porNumero(app, linea);
        if (l == null) return;
        List<String> nombres = new ArrayList<>();
        for (Estacion e : l.estaciones) nombres.add(e.nombre);
        String[] r = ManifestacionesService.estacionesSentidoMetrobus(linea, estado, lugar, info, nombres);
        if (r == null) return;
        for (int i = 1; i < r.length; i++)
            out.computeIfAbsent(Planificador.claveTerminal(linea) + "|" + r[i], z -> new HashSet<>()).add(r[0]);
    }

    /**
     * Igual que {@link #bloqueoLinea} pero recibe los tramos de circuito ya parseados
     * (List de pares [terminal, estación]) en vez de un JSONArray. Lo usa el respaldo LOCAL
     * ({@link AfectMexibusFeed}) para bloquear el ruteo con la misma lógica que el panel del EC2.
     */
    static void bloqueoLineaLocal(Linea l, String estado, java.util.List<String[]> circ,
                                  String lugar, Set<String> bloq) {
        JSONArray arr = null;
        if (circ != null && !circ.isEmpty()) {
            arr = new JSONArray();
            for (String[] par : circ) {
                JSONArray p = new JSONArray();
                p.put(par.length > 0 ? par[0] : "");
                p.put(par.length > 1 ? par[1] : "");
                arr.put(p);
            }
        }
        bloqueoLinea(l, estado, arr, lugar, bloq);
    }

    /**
     * Calcula las estaciones a bloquear de una línea según el aviso:
     *  · con {@code circuito} (tramos "A-B") → habilita solo esos tramos y bloquea el resto;
     *  · "sin servicio" (sin circuito) → bloquea TODA la línea;
     *  · "paso de largo" → bloquea solo la estación afectada (la línea sigue).
     * Salvaguarda: si viene circuito pero NINGÚN tramo mapea a estaciones reales, no bloquea nada
     * (evita tumbar la línea por un texto no reconocido).
     */
    private static void bloqueoLinea(Linea l, String estado, JSONArray circuito, String lugar, Set<String> bloq) {
        String e = estado == null ? "" : estado.toLowerCase();
        java.util.List<Estacion> est = l.estaciones;
        // Clave SIEMPRE "linea|estacion", nunca solo el nombre: evita que una estación de esta línea
        // bloquee por error otra línea/sistema con el mismo nombre (ver Manifestaciones.clave()).
        // claveTerminal() normaliza exprés a su troncal (124→104): ordinario y exprés corren por la
        // MISMA vía/estaciones, así que un aviso reportado contra cualquiera de los dos bloquea ambos.
        String pref = Planificador.claveTerminal(l.numero) + "|";
        if (circuito != null && circuito.length() > 0) {
            boolean[] hab = new boolean[est.size()];
            for (int i = 0; i < circuito.length(); i++) {
                JSONArray par = circuito.optJSONArray(i);
                if (par == null || par.length() < 2) return;   // tramo malformado → no arriesgar
                int ia = indiceEstacion(est, par.optString(0));
                int ib = indiceEstacion(est, par.optString(1));
                if (ia < 0 || ib < 0) return;   // si ALGÚN tramo no mapea, no bloquear nada (solo info)
                for (int k = Math.min(ia, ib); k <= Math.max(ia, ib); k++) hab[k] = true;
            }
            for (int i = 0; i < est.size(); i++)   // los andenes "soloMapa" del final no son tramo de la línea
                if (!hab[i] && !est.get(i).soloMapa) bloq.add(pref + Planificador.norm(est.get(i).nombre));
        } else if (e.contains("sin servicio")) {
            for (Estacion x : est) bloq.add(pref + Planificador.norm(x.nombre));   // toda la línea
        } else if (e.contains("paso de largo") || e.contains("estación cerrada") || e.contains("estacion cerrada")) {
            // 'lugar' puede traer UNA estación ("paso de largo") o VARIAS juntas por "y"/coma
            // ("estación cerrada": p. ej. "Adolfo López Mateos y Palacio Municipal") — se bloquea
            // cada una que sí mapee a una estación real de la línea; el resto de la línea sigue.
            for (String nombre : lugar.split("(?i)\\s*,\\s*|\\s+y\\s+")) {
                String n = nombre.trim();
                if (n.isEmpty()) continue;
                int i = indiceEstacion(est, n);
                if (i >= 0) bloq.add(pref + Planificador.norm(est.get(i).nombre));
            }
        }
    }

    /** Índice de una estación en la línea por nombre (sin 'MXB ', normalizado, ordinales colapsados). */
    private static int indiceEstacion(java.util.List<Estacion> est, String nombre) {
        String q = normEst(nombre);
        if (q.length() < 3) return -1;
        for (int i = 0; i < est.size(); i++)
            if (normEst(est.get(i).nombre).equals(q)) return i;
        for (int i = 0; i < est.size(); i++) {
            String nn = normEst(est.get(i).nombre);
            if (nn.contains(q) || q.contains(nn)) return i;
        }
        return -1;
    }

    /** Normaliza nombre de estación: sin 'MXB ', sin acentos/mayúsculas, y ordinales "1ro/1°/1o"→"1". */
    private static String normEst(String nombre) {
        String s = Planificador.norm(Planificador.sinMxb(nombre == null ? "" : nombre));
        s = s.replaceAll("\\b(\\d+)(ro|do|er|to|vo|mo|no|ra|da|a|o)\\b", "$1");   // 1ro/1°(→1 )/1o → 1
        return s;
    }
}
