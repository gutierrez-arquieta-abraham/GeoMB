package com.memegrados.GeoMB;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Modos ocultos de la app, activables desde "Acerca de" (5 toques al logo).
 * Se guardan en SharedPreferences. Los sub-modos (cachondo / PBS) solo cuentan
 * si el modo personalizado está activo, y se desactivan si éste se apaga.
 */
// ============================================================
// CLASE    : Modos
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Guarda las PREFERENCIAS y "modos" de la app en SharedPreferences
// (un almacén clave-valor que persiste aunque se cierre la app).
//
// QUÉ GUARDA:
//   - Modos ocultos (personalizado, cachondo, PBS) activables desde
//     "Acerca de" con 5 toques al logo. Los sub-modos solo cuentan si
//     'personalizado' está activo, y se apagan con él.
//   - Sincronización en segundo plano.
//   - Tiempo de refresco del mapa (15–120 s, def. 30).
//   - Suscripciones de notificaciones (afectaciones, actualizaciones y
//     por línea 1..7).
//   - Mostrar Mexibús (capa + ruteo), estilo de iconos, ahorro de datos.
//   - Función "unidades en patio" (ver las guardadas en encierro; frase
//     secreta mientras no haya suscripción, ver Patios).
//
// PATRÓN: para cada preferencia hay un GET (leer) y un SET (guardar).
// Clase de UTILIDAD (final + constructor privado + métodos static);
// los valores viven en SharedPreferences "geomb_modos".
// ============================================================
public final class Modos {

    private static final String PREFS = "geomb_modos";
    private static final String K_PERSON = "personalizado";
    private static final String K_CACHONDO = "cachondo";
    private static final String K_PBS = "pbs";
    private static final String K_VOZ_XIMENA_DISP = "voz_ximena";   // gate maestro (frase secreta)
    private static final String K_VOZ_XIMENA_METROBUS = "voz_ximena_metrobus";
    private static final String K_VOZ_XIMENA_MEXIBUS = "voz_ximena_mexibus";
    private static final String K_VOZ_XIMENA_MEXICABLE = "voz_ximena_mexicable";
    private static final String K_SINCRO = "sincro_fondo";
    private static final String K_CITI_DISP = "estilo_citi_disp";   // gate (frase secreta)
    private static final String K_CITI = "estilo_citi";
    private static final String K_UNIDADES_PATIO = "ver_unidades_patio";   // función "unidades en patio"
    private static final String K_INTERP_LOCAL = "interpretacion_local";    // función "interpretación local"
    // "Desbloqueado" por frase: el switch sigue en el panel aunque la función se apague (no se pierde).
    private static final String K_CACHONDO_DESB = "cachondo_desb";
    private static final String K_PBS_DESB = "pbs_desb";
    private static final String K_PATIO_DESB = "ver_unidades_patio_desb";
    private static final String K_INTERP_DESB = "interpretacion_local_desb";

    /** Frases secretas EXACTAS (se comparan tal cual, con mayúsculas y acentos). */
    public static final String FRASE_CACHONDO = "CUMsultando a la patrona";
    public static final String FRASE_PBS = "Metrobús & Mexibús PBS";
    // Voz Ximena (Fish Audio, clon del anuncio real del Metrobús/CITI Indra) es de PAGO por uso
    // en el backend -- a
    // diferencia de cachondo/pbs (gratis, solo cosméticos), esta SÍ le cuesta dinero al EC2
    // cada vez que se habla con ella. Por eso vive tras su propia frase secreta (no basta con
    // desbloquear "personalizado"), para que nadie la active sin querer ni la descubra por
    // accidente -- solo quien ya sabe esta frase específica.
    public static final String FRASE_VOZ_XIMENA = "Voz CITI Indra";
    // Estilo CITI: el mapa con el aspecto de la app oficial de Indra (2018, ver
    // docs/MODO_CITI_referencia.md). La frase es la leyenda de su pantalla "Acerca de".
    // Pensado como función de suscripción; mientras no haya cobros vive tras esta frase.
    public static final String FRASE_ESTILO_CITI = "App Android Metrobús v1.0";
    // Unidades en patio: ver también las unidades GUARDADAS en patios/encierros (Patios.java), que
    // a los usuarios normales se les ocultan (solo ven las que están en servicio). Es una función
    // de SUSCRIPCIÓN; mientras no haya cobros vive tras esta frase.
    public static final String FRASE_UNIDADES_PATIO = "Encierro de madrugada";
    // Interpretación local del tiempo real: bajar y decodificar el feed GTFS-rt EN EL TELÉFONO
    // (UnidadRtEdge, y UnidadRtDirecto si el servidor no responde). Por defecto la app solo usa lo
    // que ya interpretó el servidor; esta función oculta la reactiva.
    public static final String FRASE_INTERPRETACION_LOCAL = "Feed en el teléfono";
    // Lectura local de la página de Metrobús (ManifestacionesService): ENCENDIDA por defecto para
    // todos; esta frase solo muestra su interruptor en el panel, para apagarla en un teléfono donde
    // falla o gasta de más (y volver a encenderla). Ver ManifestacionesService.setLecturaLocalActiva.
    public static final String FRASE_LECTURA_METROBUS = "Estado del servicio en el teléfono";
    private static final String K_LECTURA_MB_DESB = "lectura_metrobus_desb";

    private Modos() {}

    private static SharedPreferences p(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean personalizado(Context c) {
        return p(c).getBoolean(K_PERSON, false);
    }

    public static boolean cachondo(Context c) {
        return personalizado(c) && p(c).getBoolean(K_CACHONDO, false);
    }

    public static boolean pbs(Context c) {
        return personalizado(c) && p(c).getBoolean(K_PBS, false);
    }

    /** Gate maestro de la voz Ximena (desbloqueado con su frase secreta): si está apagado, NINGÚN
     *  sistema puede usar Ximena sin importar lo que tengan guardado sus 3 switches individuales. */
    public static boolean vozXimenaDisponible(Context c) {
        return personalizado(c) && p(c).getBoolean(K_VOZ_XIMENA_DISP, false);
    }

    /** Switch de Ximena POR SISTEMA (Metrobús/Mexibús/Mexicable, independientes entre sí) --
     *  solo cuentan si {@link #vozXimenaDisponible} ya está activo. */
    public static boolean vozXimenaMetrobus(Context c) {
        return vozXimenaDisponible(c) && p(c).getBoolean(K_VOZ_XIMENA_METROBUS, false);
    }

    public static boolean vozXimenaMexibus(Context c) {
        return vozXimenaDisponible(c) && p(c).getBoolean(K_VOZ_XIMENA_MEXIBUS, false);
    }

    public static boolean vozXimenaMexicable(Context c) {
        return vozXimenaDisponible(c) && p(c).getBoolean(K_VOZ_XIMENA_MEXICABLE, false);
    }

    /** ¿El sistema de esta línea tiene su propio switch de Ximena activo? Único punto de verdad
     *  compartido por {@link #vozActual} (avisos en vivo) y la pre-descarga masiva (DescargaVoz vía
     *  ConfiguracionFragment), para que ambos resuelvan "puede esta línea usar Ximena" igual. */
    public static boolean vozXimenaPermitida(Context c, int linea) {
        // Estilo CITI: Ximena (clon del anuncio real del CITI) es la voz por defecto en todos los sistemas.
        if (estiloCiti(c)) return true;
        switch (Sistemas.sistemaDe(linea)) {
            case Sistemas.MEXIBUS:   return vozXimenaMexibus(c);
            case Sistemas.MEXICABLE: return vozXimenaMexicable(c);
            default:                 return vozXimenaMetrobus(c);
        }
    }

    /** Nombre de voz a pedirle al backend (/api/tts?voz=...) para una parada de esta línea: "Ximena"
     *  solo si el sistema de esa línea tiene su propio switch activo; "Mia" (AWS Polly, de siempre)
     *  en cualquier otro caso -- cada sistema elige su voz por separado. */
    public static String vozActual(Context c, int linea) {
        return vozXimenaPermitida(c, linea) ? "Ximena" : "Mia";
    }

    public static void setPersonalizado(Context c, boolean v) {
        p(c).edit().putBoolean(K_PERSON, v).apply();
        // Apaga todas las funciones con él, pero NO borra las frases ya desbloqueadas: al volver a
        // entrar al modo personalizado sus switches siguen en el panel (apagados).
        if (!v) {
            desbloquearActivos(c);
            setCachondo(c, false); setPbs(c, false); setEstiloCiti(c, false);
            setVozXimenaMetrobus(c, false); setVozXimenaMexibus(c, false); setVozXimenaMexicable(c, false);
            setVerUnidadesPatio(c, false); setInterpretacionLocal(c, false);
            // La lectura local vuelve a su valor normal (encendida) al salir del modo personalizado.
            if (!ManifestacionesService.lecturaLocalActiva(c)) ManifestacionesService.setLecturaLocalActiva(c, true);
        }
    }

    /** Las funciones activadas antes de existir el registro de desbloqueo cuentan como desbloqueadas. */
    private static void desbloquearActivos(Context c) {
        android.content.SharedPreferences sp = p(c);
        android.content.SharedPreferences.Editor e = sp.edit();
        if (sp.getBoolean(K_CACHONDO, false)) e.putBoolean(K_CACHONDO_DESB, true);
        if (sp.getBoolean(K_PBS, false)) e.putBoolean(K_PBS_DESB, true);
        if (sp.getBoolean(K_UNIDADES_PATIO, false)) e.putBoolean(K_PATIO_DESB, true);
        if (sp.getBoolean(K_INTERP_LOCAL, false)) e.putBoolean(K_INTERP_DESB, true);
        e.apply();
    }

    // --- Frases ya desbloqueadas: su switch se queda en el panel aunque la función esté apagada. ---

    public static boolean cachondoDesbloqueado(Context c) {
        return personalizado(c) && (p(c).getBoolean(K_CACHONDO_DESB, false) || p(c).getBoolean(K_CACHONDO, false));
    }

    public static boolean pbsDesbloqueado(Context c) {
        return personalizado(c) && (p(c).getBoolean(K_PBS_DESB, false) || p(c).getBoolean(K_PBS, false));
    }

    public static boolean patioDesbloqueado(Context c) {
        return personalizado(c) && (p(c).getBoolean(K_PATIO_DESB, false) || p(c).getBoolean(K_UNIDADES_PATIO, false));
    }

    public static boolean lecturaMetrobusDesbloqueada(Context c) {
        return personalizado(c) && p(c).getBoolean(K_LECTURA_MB_DESB, false);
    }

    public static void desbloquearLecturaMetrobus(Context c) {
        p(c).edit().putBoolean(K_LECTURA_MB_DESB, true).apply();
    }

    public static boolean interpretacionLocalDesbloqueada(Context c) {
        return personalizado(c) && (p(c).getBoolean(K_INTERP_DESB, false) || p(c).getBoolean(K_INTERP_LOCAL, false));
    }

    public static void setCachondo(Context c, boolean v) {
        android.content.SharedPreferences.Editor e = p(c).edit().putBoolean(K_CACHONDO, v);
        if (v) e.putBoolean(K_CACHONDO_DESB, true);   // al activarla queda desbloqueada para siempre
        e.apply();
    }

    public static void setPbs(Context c, boolean v) {
        android.content.SharedPreferences.Editor e = p(c).edit().putBoolean(K_PBS, v);
        if (v) e.putBoolean(K_PBS_DESB, true);   // al activarla queda desbloqueada para siempre
        e.apply();
    }

    public static void setVozXimenaDisponible(Context c, boolean v) {
        p(c).edit().putBoolean(K_VOZ_XIMENA_DISP, v).apply();
        if (!v) {   // apaga los 3 switches individuales con el gate maestro
            setVozXimenaMetrobus(c, false);
            setVozXimenaMexibus(c, false);
            setVozXimenaMexicable(c, false);
        }
    }

    // --- Estilo CITI (app Metrobús/Indra 2018): gate por frase + switch propio. ---

    public static boolean estiloCitiDisponible(Context c) {
        return personalizado(c) && p(c).getBoolean(K_CITI_DISP, false);
    }

    /** ¿El mapa se dibuja con el estilo CITI? Solo si el gate sigue activo. */
    public static boolean estiloCiti(Context c) {
        return estiloCitiDisponible(c) && p(c).getBoolean(K_CITI, false);
    }

    public static void setEstiloCitiDisponible(Context c, boolean v) {
        p(c).edit().putBoolean(K_CITI_DISP, v).apply();
        if (!v) setEstiloCiti(c, false);
    }

    public static void setEstiloCiti(Context c, boolean v) {
        p(c).edit().putBoolean(K_CITI, v).apply();
    }

    // --- Unidades en patio (función de suscripción): ver las unidades guardadas en patio. ---

    /** ¿El usuario ve también las unidades GUARDADAS en patio/encierro ({@link Patios#guardada})?
     *  Sin la función, el mapa y las listas/conteos de unidades solo muestran las que están en
     *  servicio. AQUÍ se conectará la suscripción (p. ej. {@code || Suscripcion.activa(c, ...)})
     *  cuando haya cobros; por ahora se activa con {@link #FRASE_UNIDADES_PATIO}. */
    public static boolean interpretacionLocal(Context c) {
        return personalizado(c) && p(c).getBoolean(K_INTERP_LOCAL, false);
    }

    public static void setInterpretacionLocal(Context c, boolean v) {
        android.content.SharedPreferences.Editor e = p(c).edit().putBoolean(K_INTERP_LOCAL, v);
        if (v) e.putBoolean(K_INTERP_DESB, true);   // al activarla queda desbloqueada para siempre
        e.apply();
    }

    public static boolean verUnidadesPatio(Context c) {
        return personalizado(c) && p(c).getBoolean(K_UNIDADES_PATIO, false);
    }

    public static void setVerUnidadesPatio(Context c, boolean v) {
        android.content.SharedPreferences.Editor e = p(c).edit().putBoolean(K_UNIDADES_PATIO, v);
        if (v) e.putBoolean(K_PATIO_DESB, true);   // al activarla queda desbloqueada para siempre
        e.apply();
    }

    public static void setVozXimenaMetrobus(Context c, boolean v) {
        p(c).edit().putBoolean(K_VOZ_XIMENA_METROBUS, v).apply();
    }

    public static void setVozXimenaMexibus(Context c, boolean v) {
        p(c).edit().putBoolean(K_VOZ_XIMENA_MEXIBUS, v).apply();
    }

    public static void setVozXimenaMexicable(Context c, boolean v) {
        p(c).edit().putBoolean(K_VOZ_XIMENA_MEXICABLE, v).apply();
    }

    // --- Sincronización en segundo plano (independiente del modo personalizado) ---

    public static boolean sincronizacionFondo(Context c) {
        return p(c).getBoolean(K_SINCRO, false);
    }

    public static void setSincronizacionFondo(Context c, boolean v) {
        p(c).edit().putBoolean(K_SINCRO, v).apply();
    }

    // --- Tiempo de actualización del mapa (segundos), configurable por el usuario en "Acerca de".
    //     El endpoint SONDA refresca cada ~30–60 s, así que por defecto son 30 s. Sin piso artificial
    //     más allá de 1 s -- queda a consideración del usuario qué tan seguido quiere refrescar. ---

    private static final String K_MAPA_SEG = "mapa_refresco_seg";
    public static final int MAPA_SEG_MIN = 1, MAPA_SEG_MAX = 120, MAPA_SEG_DEF = 30;

    public static int mapaRefrescoSeg(Context c) {
        int s = p(c).getInt(K_MAPA_SEG, MAPA_SEG_DEF);
        return Math.max(MAPA_SEG_MIN, Math.min(MAPA_SEG_MAX, s));
    }

    public static void setMapaRefrescoSeg(Context c, int seg) {
        p(c).edit().putInt(K_MAPA_SEG, Math.max(MAPA_SEG_MIN, Math.min(MAPA_SEG_MAX, seg))).apply();
    }

    /** Intervalo del sondeo del mapa en milisegundos (según el ajuste del usuario). */
    public static long mapaRefrescoMs(Context c) {
        return mapaRefrescoSeg(c) * 1000L;
    }

    // --- Notificaciones de suscripción (push por temas FCM). Por defecto activas. ---

    public static boolean notifAfectaciones(Context c) {
        return p(c).getBoolean("notif_afect", true);
    }

    public static void setNotifAfectaciones(Context c, boolean v) {
        p(c).edit().putBoolean("notif_afect", v).apply();
    }

    public static boolean notifActualizaciones(Context c) {
        return p(c).getBoolean("notif_act", true);
    }

    public static void setNotifActualizaciones(Context c, boolean v) {
        p(c).edit().putBoolean("notif_act", v).apply();
    }

    // --- Control maestro: avisos de afectación por LÍNEA (1..7). Por defecto todas activas.
    //     Filtra las notificaciones locales (ServicioMB): si una línea está apagada, no avisa de ella. ---

    public static boolean notifLinea(Context c, int linea) {
        return p(c).getBoolean("notif_linea_" + linea, true);
    }

    public static void setNotifLinea(Context c, int linea, boolean v) {
        p(c).edit().putBoolean("notif_linea_" + linea, v).apply();
    }

    // --- Mostrar Mexibús / Mexicable: activan su capa en el mapa y su ruteo en el planificador,
    // cada sistema por separado (antes de este split, una sola bandera "mostrarMexibus" controlaba
    // ambos a la vez, porque mexibus.json los trae juntos). ---

    /** Mexibús siempre activo: ya no hay interruptor en Configuración (la preferencia vieja se ignora). */
    public static boolean mostrarMexibus(Context c) {
        return true;
    }

    /** Mexicable siempre activo: ya no hay interruptor en Configuración (la preferencia vieja se ignora). */
    public static boolean mostrarMexicable(Context c) {
        return true;
    }


    // --- Estilo de iconos de estación: true = pictogramas nuevos; false = puntos simples (antiguos). ---

    public static boolean iconosNuevos(Context c) {
        return p(c).getBoolean("iconos_nuevos", true);
    }

    public static void setIconosNuevos(Context c, boolean v) {
        p(c).edit().putBoolean("iconos_nuevos", v).apply();
    }

    // --- Ahorro de datos: en datos móviles, espacia el refresco de unidades en vivo y usa solo la
    // voz local (TTS) en vez de descargar la voz Mia. Activo por defecto (hay usuarios con muy poco
    // saldo/datos para el día); se puede desactivar desde "Acerca de". ---

    public static boolean ahorroDatos(Context c) {
        return p(c).getBoolean("ahorro_datos", true);
    }

    public static void setAhorroDatos(Context c, boolean v) {
        p(c).edit().putBoolean("ahorro_datos", v).apply();
    }

    // --- Certificado cliente (.p12) del panel admin de afectaciones (mTLS), modo personalizado.
    // Solo se guarda el URI del archivo (un simple puntero al almacenamiento del propio teléfono,
    // no un secreto): la CONTRASEÑA del .p12 nunca se persiste, se pide cada vez que se abre el
    // panel (PanelAdminActivity), igual que exige CLAUDE.md ("nunca tokens/llaves en claro"). ---

    public static String certAdminUri(Context c) {
        return p(c).getString("cert_admin_uri", null);
    }

    public static void setCertAdminUri(Context c, String uri) {
        p(c).edit().putString("cert_admin_uri", uri).apply();
    }
}
