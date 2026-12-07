package com.memegrados.GeoMB;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Ilustraciones FRONTALES de cada modelo de unidad (res/drawable-nodpi/frontal_*.webp) con el
 * número económico pintado en el cuadro blanco del parabrisas, en tipografía Tipo Metro.
 *
 * {@link #clave(String, String)} compara la marca/modelo del catálogo (modelos.csv, que se
 * captura a mano y trae variantes y erratas: "CIAO" por "CAIO", "Zhongthong", "BYB", "7367
 * UpGrade"...) contra los modelos que tienen ilustración. Si no hay ilustración para ese modelo
 * devuelve null y la tarjeta se queda como antes (solo la foto, si la hay).
 *
 * Las cajas están en FRACCIONES del tamaño de la imagen (medidas sobre los originales), así que no
 * dependen de la resolución del webp. {@code sintetica}: la ilustración no trae cuadro blanco y se
 * dibuja uno en el lugar habitual, o uno más grande encima del original cuando este es muy chico
 * (Scania San Marino).
 */
// ============================================================
// CLASE    : Frontales
// PROYECTO : GeoMB
// ============================================================
public final class Frontales {

    private Frontales() {}

    static final class Frontal {
        final int res;
        final float x0, y0, x1, y1;
        final boolean sintetica;
        Frontal(int res, float x0, float y0, float x1, float y1, boolean sintetica) {
            this.res = res; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1; this.sintetica = sintetica;
        }
    }

    private static final Map<String, Frontal> TABLA = new HashMap<>();

    private static void put(String k, int res, float x0, float y0, float x1, float y1, boolean sint) {
        TABLA.put(k, new Frontal(res, x0, y0, x1, y1, sint));
    }

    /** Letrero de ruta (apagado en la ilustración), en fracciones de la imagen: ahí se pinta el destino. */
    private static final Map<String, RectF> LETRERO = new HashMap<>();

    private static void letrero(String k, float x0, float y0, float x1, float y1) {
        LETRERO.put(k, new RectF(x0, y0, x1, y1));
    }

    static {
        put("busscar_optimuss_epluss", R.drawable.frontal_busscar_optimuss_epluss, 0.6942f, 0.1933f, 0.8616f, 0.2731f, false);
        put("iusa_balam", R.drawable.frontal_iusa_balam, 0.6966f, 0.5041f, 0.8741f, 0.5716f, false);
        put("scania_citywide", R.drawable.frontal_scania_citywide, 0.7360f, 0.2018f, 0.9015f, 0.2918f, false);
        put("sunwin_swb6808", R.drawable.frontal_sunwin_swb6808, 0.6909f, 0.4510f, 0.8890f, 0.5405f, false);
        put("yutong_zk6120", R.drawable.frontal_yutong_zk6120, 0.6402f, 0.2873f, 0.7860f, 0.3427f, false);
        put("byd_b87s01", R.drawable.frontal_byd_b87s01, 0.6911f, 0.2165f, 0.8666f, 0.2967f, false);
        put("kinglong_xmq6601", R.drawable.frontal_kinglong_xmq6601, 0.6741f, 0.1695f, 0.8329f, 0.2309f, false);
        put("zhongtong_n12", R.drawable.frontal_zhongtong_n12, 0.6461f, 0.2446f, 0.8326f, 0.3220f, false);
        put("busscar_urbanuss", R.drawable.frontal_busscar_urbanuss, 0.6181f, 0.4869f, 0.7721f, 0.5595f, false);
        put("byd_b12s01", R.drawable.frontal_byd_b12s01, 0.7139f, 0.1862f, 0.8775f, 0.2677f, false);
        put("byd_b15e01", R.drawable.frontal_byd_b15e01, 0.6596f, 0.2571f, 0.8100f, 0.3266f, false);
        put("byd_b27s01", R.drawable.frontal_byd_b27s01, 0.6306f, 0.5123f, 0.7945f, 0.5665f, false);
        put("caio_access", R.drawable.frontal_caio_access, 0.1850f, 0.4716f, 0.3231f, 0.5432f, false);
        put("caio_luminus", R.drawable.frontal_caio_luminus, 0.6831f, 0.2362f, 0.8476f, 0.3049f, false);
        put("caio_mondego", R.drawable.frontal_caio_mondego, 0.7011f, 0.4819f, 0.8210f, 0.5363f, true);
        put("dina_brighter", R.drawable.frontal_dina_brighter, 0.6806f, 0.4712f, 0.8185f, 0.5298f, false);
        put("enviro500", R.drawable.frontal_enviro500, 0.4364f, 0.6994f, 0.5819f, 0.7476f, false);
        put("gran_viale", R.drawable.frontal_gran_viale, 0.5129f, 0.5192f, 0.6559f, 0.5907f, false);
        put("karsan_jest", R.drawable.frontal_karsan_jest, 0.1734f, 0.1855f, 0.3137f, 0.2419f, false);
        put("mp60_express", R.drawable.frontal_mp60_express, 0.5710f, 0.5393f, 0.7417f, 0.6089f, false);
        put("scania_neobus", R.drawable.frontal_scania_neobus, 0.5037f, 0.5161f, 0.6144f, 0.5706f, false);
        put("scania_comil_doppio", R.drawable.frontal_scania_comil_doppio, 0.5143f, 0.4566f, 0.6480f, 0.5378f, false);
        put("scania_san_marino", R.drawable.frontal_scania_san_marino, 0.7409f, 0.2035f, 0.8560f, 0.2721f, true);
        put("sunwin_iev18_27", R.drawable.frontal_sunwin_iev18_27, 0.7105f, 0.2437f, 0.8706f, 0.3130f, false);
        put("sunwin_iev8", R.drawable.frontal_sunwin_iev8, 0.6199f, 0.2846f, 0.7675f, 0.3652f, false);
        put("sunwin_swb6107", R.drawable.frontal_sunwin_swb6107, 0.6953f, 0.2366f, 0.8594f, 0.2794f, false);
        put("volvo_7300_g1", R.drawable.frontal_volvo_7300_g1, 0.7067f, 0.5479f, 0.8185f, 0.5926f, false);
        put("volvo_7300_upgrade", R.drawable.frontal_volvo_7300_upgrade, 0.6793f, 0.5513f, 0.8739f, 0.6107f, false);
        put("volvo_7700", R.drawable.frontal_volvo_7700, 0.6974f, 0.1935f, 0.8173f, 0.2550f, false);
        put("volvo_7800", R.drawable.frontal_volvo_7800, 0.6679f, 0.1986f, 0.8266f, 0.2742f, false);
        put("volvo_7900", R.drawable.frontal_volvo_7900, 0.6831f, 0.2362f, 0.8476f, 0.3049f, false);
        put("volvo_b12m", R.drawable.frontal_volvo_b12m, 0.1713f, 0.4660f, 0.2936f, 0.5330f, false);
        put("yutong_zk6180", R.drawable.frontal_yutong_zk6180, 0.6042f, 0.5037f, 0.7379f, 0.5707f, false);
        put("yutong_zk6180_le", R.drawable.frontal_yutong_zk6180_le, 0.6328f, 0.3044f, 0.7832f, 0.3649f, false);
        put("zhongtong_lck6180", R.drawable.frontal_zhongtong_lck6180, 0.6402f, 0.2067f, 0.7897f, 0.2762f, false);
        put("zhongtong_lck6270", R.drawable.frontal_zhongtong_lck6270, 0.6836f, 0.4879f, 0.8054f, 0.5363f, false);

        // Letreros de ruta, medidos sobre cada ilustración (todos apagados en el webp).
        letrero("busscar_optimuss_epluss", 0.3919f, 0.0935f, 0.6942f, 0.1509f);
        letrero("busscar_urbanuss", 0.2583f, 0.0728f, 0.7278f, 0.1426f);
        letrero("byd_b12s01", 0.2542f, 0.0527f, 0.7403f, 0.1303f);
        letrero("byd_b15e01", 0.1597f, 0.1517f, 0.8111f, 0.2367f);
        letrero("byd_b27s01", 0.2062f, 0.1486f, 0.7923f, 0.2125f);
        letrero("byd_b87s01", 0.2488f, 0.0836f, 0.7536f, 0.1707f);
        letrero("caio_access", 0.2097f, 0.0579f, 0.7931f, 0.1235f);
        letrero("caio_luminus", 0.2000f, 0.1017f, 0.7931f, 0.1862f);
        letrero("caio_mondego", 0.1389f, 0.0880f, 0.8611f, 0.1700f);
        letrero("dina_brighter", 0.2194f, 0.1012f, 0.7667f, 0.1686f);
        letrero("enviro500", 0.2116f, 0.3208f, 0.7901f, 0.3972f);
        letrero("gran_viale", 0.2250f, 0.0880f, 0.7639f, 0.1684f);
        letrero("iusa_balam", 0.2650f, 0.0803f, 0.6918f, 0.1548f);
        letrero("karsan_jest", 0.2764f, 0.0865f, 0.7167f, 0.1396f);
        letrero("kinglong_xmq6601", 0.3096f, 0.0762f, 0.6554f, 0.1331f);
        letrero("mp60_express", 0.2417f, 0.0986f, 0.7472f, 0.1760f);
        letrero("scania_citywide", 0.2640f, 0.0450f, 0.8114f, 0.1511f);
        letrero("scania_comil_doppio", 0.1647f, 0.0722f, 0.8691f, 0.1611f);
        letrero("scania_neobus", 0.2556f, 0.1639f, 0.7194f, 0.2398f);
        letrero("scania_san_marino", 0.2167f, 0.0677f, 0.7861f, 0.1293f);
        letrero("sunwin_iev18_27", 0.2931f, 0.1361f, 0.7069f, 0.2056f);
        letrero("sunwin_iev8", 0.3639f, 0.1935f, 0.6361f, 0.2467f);
        letrero("sunwin_swb6107", 0.2986f, 0.1065f, 0.7208f, 0.1826f);
        letrero("sunwin_swb6808", 0.2876f, 0.1028f, 0.7220f, 0.1778f);
        letrero("volvo_7300_g1", 0.1973f, 0.2014f, 0.7681f, 0.2514f);
        letrero("volvo_7300_upgrade", 0.1953f, 0.2083f, 0.8016f, 0.2583f);
        letrero("volvo_7700", 0.2389f, 0.0971f, 0.7264f, 0.1608f);
        letrero("volvo_7800", 0.3208f, 0.0895f, 0.6681f, 0.1533f);
        letrero("volvo_7900", 0.2000f, 0.1017f, 0.7931f, 0.1862f);
        letrero("volvo_b12m", 0.2236f, 0.0682f, 0.7569f, 0.1437f);
        letrero("yutong_zk6120", 0.2694f, 0.1578f, 0.7333f, 0.2261f);
        letrero("yutong_zk6180", 0.1750f, 0.0842f, 0.8125f, 0.1515f);
        letrero("yutong_zk6180_le", 0.2833f, 0.1593f, 0.7222f, 0.2443f);
        letrero("zhongtong_lck6180", 0.2986f, 0.0850f, 0.7000f, 0.1563f);
        letrero("zhongtong_lck6270", 0.2458f, 0.1563f, 0.7417f, 0.2200f);
        letrero("zhongtong_n12", 0.3022f, 0.1240f, 0.6978f, 0.1877f);
        // Variantes «_banda» de los frentes NEGROS: misma ilustración con la banda roja oficial
        // «mi | MB | Soy eléctrico» (fondo de color Metrobús). Las usan las unidades SIN logo de gobierno.
        put("volvo_7900_banda", R.drawable.frontal_volvo_7900_banda, 0.6831f, 0.2362f, 0.8476f, 0.3049f, false);
        letrero("volvo_7900_banda", 0.2000f, 0.1017f, 0.7931f, 0.1862f);
        put("yutong_zk6120_banda", R.drawable.frontal_yutong_zk6120_banda, 0.6402f, 0.2873f, 0.7860f, 0.3427f, false);
        letrero("yutong_zk6120_banda", 0.2694f, 0.1578f, 0.7333f, 0.2261f);
        put("zhongtong_n12_banda", R.drawable.frontal_zhongtong_n12_banda, 0.6461f, 0.2446f, 0.8326f, 0.3220f, false);
        letrero("zhongtong_n12_banda", 0.3022f, 0.1240f, 0.6978f, 0.1877f);
        put("karsan_jest_banda", R.drawable.frontal_karsan_jest_banda, 0.1734f, 0.1855f, 0.3137f, 0.2419f, false);
        letrero("karsan_jest_banda", 0.2764f, 0.0865f, 0.7167f, 0.1396f);
        put("scania_citywide_banda", R.drawable.frontal_scania_citywide_banda, 0.7360f, 0.2018f, 0.9015f, 0.2918f, false);
        letrero("scania_citywide_banda", 0.2640f, 0.0450f, 0.8114f, 0.1511f);
        put("sunwin_swb6808_banda", R.drawable.frontal_sunwin_swb6808_banda, 0.6909f, 0.4510f, 0.8890f, 0.5405f, false);
        letrero("sunwin_swb6808_banda", 0.2876f, 0.1028f, 0.7220f, 0.1778f);
        put("yutong_zk6180_banda", R.drawable.frontal_yutong_zk6180_banda, 0.6042f, 0.5037f, 0.7379f, 0.5707f, false);
        letrero("yutong_zk6180_banda", 0.1750f, 0.0842f, 0.8125f, 0.1515f);
    }

    /**
     * Dónde va el logo CDMX 2024 («Ciudad de México / Capital de la transformación», versión blanca
     * con el corazón a color, armado como la calcomanía real: escudo y corazón del alto del cuadro
     * «mi» y el texto debajo, justo a la izquierda de «mi MB Soy eléctrico») en los frentes que comparten las series 93xx, 95xx y 97xx: centro y alto
     * en fracciones de la imagen y, si el frente trae el logo de la administración anterior, el
     * recuadro que se tapa antes con el color de la carrocería. 9527, 9516 y 9507 ya lo traen pintado.
     */
    private static final Map<String, float[]> LOGO_CDMX = new HashMap<>();

    private static void logoCdmx(String k, float cx, float cy, float alto) {
        LOGO_CDMX.put(k, new float[]{cx, cy, alto});
    }

    private static void logoCdmx(String k, float cx, float cy, float alto, float x0, float y0, float x1, float y1) {
        LOGO_CDMX.put(k, new float[]{cx, cy, alto, x0, y0, x1, y1});
    }

    static {
        logoCdmx("sunwin_iev18_27", 0.2759f, 0.7295f, 0.061f);
        logoCdmx("volvo_7900", 0.366f, 0.6046f, 0.0401f);
        logoCdmx("zhongtong_n12", 0.3815f, 0.6655f, 0.055f, 0.3f, 0.625f, 0.41f, 0.705f);
        logoCdmx("karsan_jest", 0.2973f, 0.6235f, 0.071f);
        logoCdmx("scania_citywide", 0.3461f, 0.695f, 0.052f);
        logoCdmx("yutong_zk6180", 0.3929f, 0.6676f, 0.0645f);
        logoCdmx("yutong_zk6120", 0.3906f, 0.636f, 0.042f);
        logoCdmx("busscar_optimuss_epluss", 0.4648f, 0.7125f, 0.055f);
        logoCdmx("iusa_balam", 0.302f, 0.8409f, 0.067f);
        logoCdmx("caio_luminus", 0.4895f, 0.864f, 0.07f);
        logoCdmx("kinglong_xmq6601", 0.4113f, 0.7825f, 0.039f);
        logoCdmx("sunwin_swb6808", 0.3877f, 0.652f, 0.056f);
        logoCdmx("sunwin_iev8", 0.3159f, 0.7425f, 0.061f);
        logoCdmx("byd_b12s01", 0.3648f, 0.6474f, 0.0488f, 0.29f, 0.62f, 0.393f, 0.7f);
        logoCdmx("byd_b15e01", 0.2751f, 0.7055f, 0.057f);
        logoCdmx("byd_b27s01", 0.3886f, 0.7035f, 0.0729f, 0.344f, 0.669f, 0.453f, 0.733f);
    }

    /** true para los económicos que ya rotulan el logo CDMX 2024: toda la 97xx; 95xx y 93xx solo por unidad confirmada. */
    static boolean llevaLogoCdmx(String numero) {
        if (numero == null) return false;
        String d = numero.replaceAll("[^0-9]", "");
        if (d.length() != 4) return false;
        if (d.startsWith("95")) return CON_LOGO_95.contains(d);
        if (d.startsWith("93")) return CON_LOGO_93.contains(d);
        return d.startsWith("97");
    }

    /** 93xx con la firma de gobierno en el frente, confirmadas una por una con foto (dic-2026). Sin logo en su
     *  foto: 9339, 9341 (Sunwin articulados), 9380 (Yutong). Las demás, sin verificar → sin logo. */
    private static final java.util.Set<String> CON_LOGO_93 = new java.util.HashSet<>(java.util.Arrays.asList("9304"));

    /** 95xx que SÍ traen la firma de gobierno en el frente, verificado una por una con fotos (dic-2026).
     *  Sin logo en su foto: 9501-9506, 9508-9512, 9515, 9522. Sin foto: 9514 y 9542 (se dejan sin logo). */
    private static final java.util.Set<String> CON_LOGO_95 = new java.util.HashSet<>(java.util.Arrays.asList(
            "9507", "9513", "9516", "9517", "9518", "9519", "9520", "9521", "9523", "9524", "9525",
            "9527", "9529", "9541", "9543"));

    /** true si el frente tiene medido el lugar del logo CDMX (para pruebas). */
    static boolean tieneLogoCdmx(String clave) { return clave != null && LOGO_CDMX.containsKey(clave); }

    private static void pintarLogoCdmx(Context ctx, Bitmap bmp, String k, boolean divisor) {
        float[] p = LOGO_CDMX.get(k);
        if (p == null) return;
        Bitmap logo = BitmapFactory.decodeResource(ctx.getResources(), R.drawable.logo_cdmx_2024);
        if (logo == null) return;
        int W = bmp.getWidth(), H = bmp.getHeight();
        if (p.length == 7) {   // tapa el logo anterior: cada renglón con el color justo a su izquierda
            int x0 = Math.round(p[3] * W), y0 = Math.round(p[4] * H);
            int x1 = Math.min(W - 1, Math.round(p[5] * W)), y1 = Math.min(H - 1, Math.round(p[6] * H));
            int[] fila = new int[x1 - x0 + 1];
            for (int y = Math.max(0, y0); y <= y1; y++) {
                java.util.Arrays.fill(fila, bmp.getPixel(Math.max(0, x0 - 2), y));
                bmp.setPixels(fila, 0, fila.length, x0, y, fila.length, 1);
            }
        }
        float alto = p[2] * H, ancho = alto * logo.getWidth() / logo.getHeight();
        RectF r = new RectF(p[0] * W - ancho / 2f, p[1] * H - alto / 2f, p[0] * W + ancho / 2f, p[1] * H + alto / 2f);
        Canvas c = new Canvas(bmp);
        c.drawBitmap(logo, null, r, new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG));
        logo.recycle();
        if (divisor) {   // línea vertical entre la firma y el «mi», a la mitad del hueco de 2X (X = alto / 10)
            float x = alto / 10f, cx = r.right + x;
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            lp.setColor(0xFFE6E6E6);
            lp.setStrokeWidth(Math.max(1f, x * 0.22f));
            c.drawLine(cx, r.top, cx, r.bottom, lp);
        }
    }

    /** Unidades cuya calcomanía separa la firma de gobierno del «mi» con una línea vertical (foto de la 9304). */
    static boolean llevaDivisorCdmx(String numero) {
        if (numero == null) return false;
        String d = numero.replaceAll("[^0-9]", "");
        return d.length() == 4 && (d.startsWith("97") || d.equals("9304"));
    }

    /** Claves con ilustración (para pruebas). */
    static boolean existe(String clave) { return clave != null && TABLA.containsKey(clave); }

    /** true si la ilustración tiene medido su letrero de ruta (para pruebas). */
    static boolean tieneLetrero(String clave) { return clave != null && LETRERO.containsKey(clave); }

    /** Unidades cuyo frente real difiere del de su modelo en el catálogo: económico -> modelo
     *  cuya ilustración se usa. 9505 (Yutong ZK6180BEVG de CCASA) tiene el frente ROJO con «mi»/MB
     *  en tono rojo y «Soy eléctrico» (la ilustración LE), no el negro de las 97xx. */
    private static final Map<String, String> FRENTE_POR_UNIDAD = new HashMap<>();
    static { FRENTE_POR_UNIDAD.put("9505", "ZK6180BEVG LE"); }

    /** Modelo que se usa para ELEGIR la ilustración de {@code numero} (el texto del catálogo no cambia). */
    public static String modeloFrente(String numero, String modelo) {
        String d = numero == null ? "" : numero.replaceAll("[^0-9]", "");
        String o = FRENTE_POR_UNIDAD.get(d);
        return o != null ? o : modelo;
    }

    /** Clave de la ilustración para la unidad {@code numero}: aplica {@link #modeloFrente} y, si la
     *  unidad no lleva logo de gobierno y su frente es negro, la variante con banda roja. */
    public static String claveUnidad(String marca, String modelo, String numero) {
        String k = clave(marca, modeloFrente(numero, modelo));
        if (k != null && !llevaLogoCdmx(numero) && TABLA.containsKey(k + "_banda")) return k + "_banda";
        return k;
    }

    /** "Marca Modelo" del catálogo -> clave de la ilustración, o null si no hay. */
    public static String clave(String marca, String modelo) {
        String s = norm((marca == null ? "" : marca) + " " + (modelo == null ? "" : modelo));
        if (s.isEmpty()) return null;
        if (s.contains("mp60") || s.contains("torino")) return "mp60_express";
        if (s.contains("enviro")) return "enviro500";
        if (s.contains("upgrade") || (s.contains("7300") && s.contains("ventura"))) return "volvo_7300_upgrade";
        if (s.contains("7300")) return "volvo_7300_g1";   // "7300 G1 Articulado/Biarticulado"
        if (s.contains("granviale")) return "gran_viale";
        if (s.contains("7700")) return "volvo_7700";
        if (s.contains("7800")) return "volvo_7800";
        if (s.contains("b15")) return "byd_b15e01";        // "eBus B15 6x2", "B15E01"
        if (s.contains("b12s")) return "byd_b12s01";
        if (s.contains("b27s")) return "byd_b27s01";
        if (s.contains("caioaccess") || s.contains("access")) return "caio_access";
        if (s.contains("mondego")) return "caio_mondego";
        if (s.contains("luminus")) return "caio_luminus";
        if (s.contains("b87")) return "byd_b87s01";                // 9527
        if (s.contains("xmq6601") || s.contains("kinglong")) return "kinglong_xmq6601";   // 9511
        if (s.contains("zhongtong") && (s.contains("n12") || s.contains("n10"))) return "zhongtong_n12"; // en MB solo hay N12
        if (s.contains("swb6808")) return "sunwin_swb6808";
        if (s.contains("swb6188")) return "sunwin_iev18_27";   // L2 9301: mismo frente que el iEV18/27
        if (s.contains("zk6126")) return "yutong_zk6120";      // L4 4001–40xx: mismo frente que la 9506
        if (s.contains("optimuss") || s.contains("epluss")) return "busscar_optimuss_epluss";
        if (s.contains("citywide")) return "scania_citywide";
        if (s.contains("balam")) return "iusa_balam";
        if (s.contains("doppio")) return "scania_comil_doppio";   // RTP 61–80
        if (s.contains("neobus") || s.contains("megabrt")) return "scania_neobus";
        if (s.contains("busscar") && s.contains("urban")) return "busscar_urbanuss";
        if (s.contains("lck6180")) return "zhongtong_lck6180";
        if (s.contains("lck6270")) return "zhongtong_lck6270";
        if (s.contains("brighter") || s.contains("brigther")) return "dina_brighter";
        if (s.contains("zk6180bevgle")) return "yutong_zk6180_le";
        if (s.contains("zk6180") || s.contains("zk6260")) return "yutong_zk6180";   // mismo frente
        if (s.contains("iev18") || s.contains("iev27")) return "sunwin_iev18_27";
        if (s.contains("iev8")) return "sunwin_iev8";
        if (s.contains("swb6107")) return "sunwin_swb6107";
        if (s.contains("b12m")) return "volvo_b12m";
        if (s.contains("7900")) return "volvo_7900";
        if (s.contains("karsan") || s.contains("jest")) return "karsan_jest";
        if (s.contains("zk6120")) return "yutong_zk6120";
        if (s.contains("sanmarino")) return "scania_san_marino";
        return null;
    }

    /** Minúsculas, sin acentos ni espacios/símbolos y con las erratas conocidas del catálogo. */
    static String norm(String s) {
        String t = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        return t.replace("ciao", "caio").replace("zhongthong", "zhongtong").replace("byb", "byd")
                .replace("brigther", "brighter");
    }

    /**
     * Ilustración del modelo con el económico pintado, o null si el modelo no tiene ilustración.
     * Decodifica y dibuja: llamar fuera del hilo principal si se puede (son ~720 px).
     */
    public static Bitmap conNumero(Context ctx, String marca, String modelo, String numero) {
        return conNumero(ctx, marca, modelo, numero, null);
    }

    /**
     * Igual que {@link #conNumero(Context, String, String, String)} y además enciende el letrero de
     * ruta con {@code destino} (el destino del viaje que la unidad trae asignado según el GTFS). Con
     * destino null o vacío el letrero se queda apagado.
     */
    public static Bitmap conNumero(Context ctx, String marca, String modelo, String numero, String destino) {
        String k = claveUnidad(marca, modelo, numero);
        Frontal f = k == null ? null : TABLA.get(k);
        if (f == null) return null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = true;
            Bitmap bmp = BitmapFactory.decodeResource(ctx.getResources(), f.res, o);
            if (bmp == null) return null;
            if (!bmp.isMutable()) bmp = bmp.copy(Bitmap.Config.ARGB_8888, true);
            if (llevaLogoCdmx(numero)) pintarLogoCdmx(ctx, bmp, k, llevaDivisorCdmx(numero));
            pintarNumero(ctx, bmp, f, numero);
            RectF l = LETRERO.get(k);
            if (l != null && destino != null && !destino.trim().isEmpty()) {
                pintarDestino(new Canvas(bmp), new RectF(l.left * bmp.getWidth(), l.top * bmp.getHeight(),
                        l.right * bmp.getWidth(), l.bottom * bmp.getHeight()), destino);
            }
            if (numero == null || numero.isEmpty()) return bmp;
            // Franja inferior con el número en NEGATIVO (recuadro oscuro, cifra blanca), legible
            // a simple vista aunque el cuadro del parabrisas salga chico.
            int franja = Math.round(bmp.getHeight() * 0.14f);
            Bitmap conFranja = Bitmap.createBitmap(bmp.getWidth(), bmp.getHeight() + franja, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(conFranja);
            c.drawBitmap(bmp, 0, 0, null);
            bmp.recycle();
            recuadroNegativo(c, conFranja.getWidth() / 2f, conFranja.getHeight() - franja * 0.92f,
                    franja * 0.80f, numero, Tipografia.metro(ctx));
            return conFranja;
        } catch (Throwable t) {   // OOM o recurso dañado: sin ilustración, nunca cerrar la app
            android.util.Log.w("GeoMB", "Frontales: no se pudo dibujar " + k, t);
            return null;
        }
    }

    /** Bases para el MAPA ya escaladas y con halo blanco, por (modelo, lado): solo hay ~28 modelos,
     *  así que cientos de unidades reusan las mismas pocas bases (no se decodifica una por unidad). */
    private static final Map<String, Bitmap> BASE_MAPA = new HashMap<>();
    /** Dónde quedó la ilustración dentro de cada base (para ubicar el cuadro del parabrisas). */
    private static final Map<String, RectF> RECT_MAPA = new HashMap<>();

    /**
     * Ilustración del modelo para usarse COMO MARCADOR del mapa: cuadrada de {@code lado} px, el
     * frente centrado y con un contorno blanco (para que resalte sobre el mapa claro u oscuro). Sin
     * número (en el mapa el parabrisas queda diminuto; el económico va en la cápsula de abajo).
     * Devuelve null si el modelo no tiene ilustración.
     */
    public static Bitmap baseMapa(Context ctx, String marca, String modelo, int lado) {
        return baseMapaClave(ctx, clave(marca, modelo), lado);
    }

    /** Como {@link #baseMapa} pero con la clave ya resuelta (p. ej. {@link #claveUnidad}). */
    public static synchronized Bitmap baseMapaClave(Context ctx, String k, int lado) {
        Frontal f = k == null ? null : TABLA.get(k);
        if (f == null || lado <= 0) return null;
        String ck = k + "|" + lado;
        Bitmap hecho = BASE_MAPA.get(ck);
        if (hecho != null) return hecho;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(ctx.getResources(), f.res, o);
            int muestra = 1;
            while (Math.max(o.outWidth, o.outHeight) / (muestra * 2) >= lado * 2) muestra *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = muestra;
            Bitmap src = BitmapFactory.decodeResource(ctx.getResources(), f.res, o);
            if (src == null) return null;
            float halo = Math.max(1.5f, lado * 0.035f);
            float caja = lado - 2 * halo;
            float esc = Math.min(caja / src.getWidth(), caja / src.getHeight());
            int w = Math.max(1, Math.round(src.getWidth() * esc)), h = Math.max(1, Math.round(src.getHeight() * esc));
            Bitmap chico = Bitmap.createScaledBitmap(src, w, h, true);
            if (chico != src) src.recycle();
            Bitmap out = Bitmap.createBitmap(lado, lado, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(out);
            float x = (lado - w) / 2f, y = (lado - h) / 2f;
            android.graphics.Paint blanco = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
            blanco.setColorFilter(new android.graphics.PorterDuffColorFilter(0xFFFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN));
            for (int i = 0; i < 12; i++) {   // silueta blanca alrededor = contorno
                double a = i * Math.PI / 6;
                c.drawBitmap(chico, x + (float) (Math.cos(a) * halo), y + (float) (Math.sin(a) * halo), blanco);
            }
            c.drawBitmap(chico, x, y, new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
            chico.recycle();
            BASE_MAPA.put(ck, out);
            RECT_MAPA.put(ck, new RectF(x, y, x + w, y + h));
            return out;
        } catch (Throwable t) {
            android.util.Log.w("GeoMB", "Frontales: base de mapa " + k, t);
            return null;
        }
    }

    /** Fondo del recuadro en negativo (mismo tono oscuro que el contorno del número del mapa). */
    public static final int NEGATIVO_FONDO = 0xFF10233A;

    /**
     * Recuadro chico con el económico en NEGATIVO (fondo oscuro, cifra blanca en Tipo Metro, borde
     * blanco fino), centrado en {@code cx} a partir de {@code arriba}, de {@code alto} px. Lo usan
     * la ilustración frontal (debajo de la unidad) y el marcador de la unidad en rastreo del mapa,
     * para que se vean iguales. Devuelve el rectángulo dibujado.
     */
    public static RectF recuadroNegativo(Canvas c, float cx, float arriba, float alto, String numero,
                                         android.graphics.Typeface tf) {
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        if (tf != null) tp.setTypeface(tf);
        tp.setTextSize(alto * 0.70f);
        float ancho = tp.measureText(numero) + alto * 0.70f;
        RectF r = new RectF(cx - ancho / 2f, arriba, cx + ancho / 2f, arriba + alto);
        float radio = alto * 0.20f;
        Paint fondo = new Paint(Paint.ANTI_ALIAS_FLAG);
        fondo.setColor(NEGATIVO_FONDO);
        c.drawRoundRect(r, radio, radio, fondo);
        fondo.setStyle(Paint.Style.STROKE);
        fondo.setStrokeWidth(Math.max(1f, alto * 0.06f));
        fondo.setColor(Color.WHITE);
        c.drawRoundRect(r, radio, radio, fondo);
        tp.setColor(Color.WHITE);
        c.drawText(numero, cx, r.centerY() - (tp.descent() + tp.ascent()) / 2f, tp);
        return r;
    }

    private static void pintarNumero(Context ctx, Bitmap bmp, Frontal f, String numero) {
        RectF caja = new RectF(f.x0 * bmp.getWidth(), f.y0 * bmp.getHeight(),
                f.x1 * bmp.getWidth(), f.y1 * bmp.getHeight());
        pintarEnCaja(ctx, new Canvas(bmp), caja, f.sintetica, numero, Math.max(1f, bmp.getWidth() / 540f));
    }

    /** Económico en el cuadro blanco del parabrisas ({@code caja}); si la ilustración no lo trae
     *  ({@code sintetica}) primero dibuja el cuadro. Tipo Metro, a lo más 86 % de ancho y 72 % de alto. */
    private static void pintarEnCaja(Context ctx, Canvas c, RectF caja, boolean sintetica, String numero, float trazo) {
        if (sintetica) {
            Paint fondo = new Paint(Paint.ANTI_ALIAS_FLAG);
            fondo.setColor(Color.rgb(250, 250, 250));
            c.drawRect(caja, fondo);
            fondo.setStyle(Paint.Style.STROKE);
            fondo.setStrokeWidth(trazo);
            fondo.setColor(Color.rgb(200, 200, 200));
            c.drawRect(caja, fondo);
        }
        if (numero == null || numero.isEmpty()) return;
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setColor(Color.rgb(20, 20, 20));
        p.setTypeface(Tipografia.metro(ctx));
        Rect b = new Rect();
        float size = caja.height();
        float paso = Math.max(0.25f, caja.height() / 40f);
        while (size > 2f) {
            p.setTextSize(size);
            p.getTextBounds(numero, 0, numero.length(), b);
            if (b.width() <= caja.width() * 0.86f && b.height() <= caja.height() * 0.72f) break;
            size -= paso;
        }
        p.getTextBounds(numero, 0, numero.length(), b);
        float x = caja.centerX() - b.exactCenterX();
        float y = caja.centerY() - b.exactCenterY();
        c.drawText(numero, x, y, p);
    }

    /** Color de los LEDs del letrero: blanco frío, como la mayoría de las unidades actuales (fotos 2025-26). */
    static final int LED_COLOR = 0xFFE6F0FF;

    /**
     * Destino en el letrero de ruta como matriz de LEDs: el texto se rasteriza a una rejilla de
     * {@code filas} y cada celda encendida es un punto de LED. Si en una línea los puntos quedan
     * muy chicos, se parte en dos renglones por el espacio más cercano a la mitad.
     */
    static void pintarDestino(Canvas c, RectF caja, String destino) {
        String txt = textoLetrero(destino);
        RectF in = new RectF(caja);
        in.inset(caja.width() * 0.03f, caja.height() * 0.12f);
        String[] lineas = {txt};
        Rejilla r = rejilla(lineas, in, 9);
        int corte = txt.length() > 10 ? espacioCentral(txt) : -1;
        if (corte > 0 && r.paso < in.height() / 16f) {
            Rejilla dos = rejilla(new String[]{txt.substring(0, corte), txt.substring(corte + 1)}, in, 7);
            if (dos.paso > r.paso) r = dos;
        }
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setColor(LED_COLOR);
        if (r.paso < 1.6f) {   // letrero diminuto (marcador del mapa): puntos ilegibles, texto liso
            textoEnLetrero(c, in, txt, p);
            return;
        }
        float radio = r.paso * 0.38f;
        float alto = r.celdas.length * r.paso;
        float y0 = in.centerY() - alto / 2f;
        for (int j = 0; j < r.celdas.length; j++) {
            boolean[] fila = r.celdas[j];
            float x0 = in.centerX() - fila.length * r.paso / 2f;
            for (int i = 0; i < fila.length; i++) {
                if (fila[i]) c.drawCircle(x0 + (i + 0.5f) * r.paso, y0 + (j + 0.5f) * r.paso, radio, p);
            }
        }
    }

    /** Texto liso (negrita condensada) que llena el letrero {@code in}; en 2 renglones si así se lee más grande. */
    private static void textoEnLetrero(Canvas c, RectF in, String txt, Paint p) {
        p.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
        String[] uno = {txt};
        int corte = espacioCentral(txt);
        String[] dos = corte > 0 ? new String[]{txt.substring(0, corte), txt.substring(corte + 1)} : null;
        float t1 = tamanoQueCabe(p, uno, in), t2 = dos != null ? tamanoQueCabe(p, dos, in) : 0;
        String[] lineas = t2 > t1 * 1.15f ? dos : uno;
        p.setTextSize(Math.max(t1, t2 > t1 * 1.15f ? t2 : 0));
        Paint.FontMetrics fm = p.getFontMetrics();
        float alto = (fm.descent - fm.ascent) * 0.9f;
        float y = in.centerY() - alto * lineas.length / 2f - fm.ascent * 0.92f;
        p.setTextAlign(Paint.Align.CENTER);
        for (String l : lineas) { c.drawText(l, in.centerX(), y, p); y += alto; }
    }

    private static float tamanoQueCabe(Paint p, String[] lineas, RectF in) {
        p.setTextSize(100f);
        float ancho = 0;
        for (String l : lineas) ancho = Math.max(ancho, p.measureText(l));
        Paint.FontMetrics fm = p.getFontMetrics();
        float alto = (fm.descent - fm.ascent) * 0.9f * lineas.length;
        return 100f * Math.min(in.width() / Math.max(1f, ancho), in.height() / alto);
    }

    /** Destino como sale en un letrero: MAYÚSCULAS, sin acentos (los letreros reales no los llevan
     *  y la rejilla de LEDs solo cubre la altura de las mayúsculas) y espacios simples. "" si es null. */
    public static String textoLetrero(String destino) {
        if (destino == null) return "";
        return Normalizer.normalize(destino.trim(), Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
    }

    private static final class Rejilla {
        boolean[][] celdas; float paso;
    }

    /** Rasteriza cada renglón a {@code filas} puntos de alto y calcula el paso que cabe en {@code in}. */
    private static Rejilla rejilla(String[] lineas, RectF in, int filas) {
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD));
        tp.setTextSize(80f);
        tp.setColor(Color.WHITE);
        Paint.FontMetrics fm = tp.getFontMetrics();
        int espacio = 1;   // fila apagada entre renglones
        java.util.List<boolean[]> todas = new java.util.ArrayList<>();
        int maxCols = 1;
        for (int n = 0; n < lineas.length; n++) {
            String t = lineas[n];
            int altoTxt = Math.round(-fm.ascent * 0.78f);   // de la base a lo alto de mayúsculas
            int ancho = Math.max(1, Math.round(tp.measureText(t)) + 4);
            Bitmap m = Bitmap.createBitmap(ancho, altoTxt + 6, Bitmap.Config.ALPHA_8);
            new Canvas(m).drawText(t, 2, altoTxt + 3, tp);
            int cols = Math.max(1, Math.round(ancho * filas / (float) (altoTxt + 6)));
            Bitmap chica = Bitmap.createScaledBitmap(m, cols, filas, true);
            m.recycle();
            for (int j = 0; j < filas; j++) {
                boolean[] fila = new boolean[cols];
                for (int i = 0; i < cols; i++) fila[i] = Color.alpha(chica.getPixel(i, j)) > 96;
                todas.add(fila);
            }
            chica.recycle();
            maxCols = Math.max(maxCols, cols);
            if (n < lineas.length - 1) for (int e = 0; e < espacio; e++) todas.add(new boolean[0]);
        }
        Rejilla r = new Rejilla();
        r.celdas = todas.toArray(new boolean[0][]);
        r.paso = Math.min(in.height() / r.celdas.length, in.width() / maxCols);
        return r;
    }

    /** Índice del espacio más cercano a la mitad del texto, o -1 si no hay. */
    static int espacioCentral(String t) {
        int mejor = -1;
        for (int i = 0; i < t.length(); i++) {
            if (t.charAt(i) == ' ' && (mejor < 0 || Math.abs(i - t.length() / 2) < Math.abs(mejor - t.length() / 2))) mejor = i;
        }
        return mejor;
    }

    /** Económico en el parabrisas de un marcador del mapa hecho con {@link #baseMapa} (mismo
     *  modelo y {@code lado}); se dibuja sobre el canvas del marcador, no sobre la base compartida. */
    /** Destino en el letrero de la ilustración de un marcador del mapa (como {@link #numeroEnMapa}). */
    public static void destinoEnMapa(Canvas c, String marca, String modelo, int lado, String destino) {
        destinoEnMapaClave(c, clave(marca, modelo), lado, destino);
    }

    public static synchronized void destinoEnMapaClave(Canvas c, String k, int lado, String destino) {
        if (destino == null || destino.trim().isEmpty()) return;
        RectF l = k == null ? null : LETRERO.get(k);
        RectF img = k == null ? null : RECT_MAPA.get(k + "|" + lado);
        if (l == null || img == null) return;
        pintarDestino(c, new RectF(img.left + l.left * img.width(), img.top + l.top * img.height(),
                img.left + l.right * img.width(), img.top + l.bottom * img.height()), destino);
    }

    public static void numeroEnMapa(Context ctx, Canvas c, String marca, String modelo, int lado, String numero) {
        numeroEnMapaClave(ctx, c, clave(marca, modelo), lado, numero);
    }

    public static synchronized void numeroEnMapaClave(Context ctx, Canvas c, String k, int lado, String numero) {
        Frontal f = k == null ? null : TABLA.get(k);
        RectF img = k == null ? null : RECT_MAPA.get(k + "|" + lado);
        if (f == null || img == null) return;
        RectF caja = new RectF(img.left + f.x0 * img.width(), img.top + f.y0 * img.height(),
                img.left + f.x1 * img.width(), img.top + f.y1 * img.height());
        pintarEnCaja(ctx, c, caja, f.sintetica, numero, Math.max(0.6f, lado / 300f));
    }
}
