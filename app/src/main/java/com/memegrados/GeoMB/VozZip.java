package com.memegrados.GeoMB;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Exporta e importa los audios del aviso de estaciones como un .zip con la MISMA jerarquía que usa
 * la caché de voz (ver {@link Fragmento#rutaRelativa(int)}):
 * <pre>
 *   voz/&lt;voz&gt;/_estaciones/&lt;hash&gt;.mp3
 *   voz/&lt;voz&gt;/_comunes/&lt;hash&gt;.mp3
 *   voz/&lt;voz&gt;/&lt;sistema&gt;/L&lt;línea&gt;/&lt;estación&gt;/&lt;hash&gt;.mp3
 * </pre>
 * Como el nombre de cada archivo es el hash de la frase (igual en todos los teléfonos), un audio
 * importado queda exactamente donde {@code RecorridoService} lo busca y ya no se pide al servidor.
 */
public final class VozZip {

    private VozZip() {}

    /** Resultado de una importación: cuántos audios se copiaron y cuántas entradas se ignoraron. */
    public static final class Resultado {
        public int importados, omitidos;
    }

    /** Tope por archivo (un aviso dura segundos; nada legítimo pasa de esto) y total (anti zip-bomb). */
    private static final long MAX_ARCHIVO = 2L * 1024 * 1024;
    private static final long MAX_TOTAL = 1024L * 1024 * 1024;
    /** Cada segmento de ruta: lo mismo que deja Locuciones.carpetaEstacion() (sin \\ / : * ? " < > |
     *  ni caracteres de control), hasta 120 caracteres. */
    private static final Pattern SEGMENTO = Pattern.compile("[^\\\\/:*?\"<>|\\p{Cntrl}]{1,120}");

    static File raizVoz(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        return new File(base, "voz");
    }

    /** Escribe todos los .mp3 de la caché en {@code out} (lo cierra). Devuelve cuántos exportó. */
    public static int exportar(Context ctx, OutputStream out) throws IOException {
        File raiz = raizVoz(ctx);
        int[] n = {0};
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(out))) {
            // Los mp3 ya vienen comprimidos: STORED/DEFLATED casi igual; nivel bajo = más rápido.
            zip.setLevel(1);
            agregar(zip, raiz, "voz", n);
            ZipEntry info = new ZipEntry("geomb_voz.txt");
            zip.putNextEntry(info);
            String txt = "GeoMB audios de voz\nformato=1\naudios=" + n[0]
                    + "\nestructura=voz/<voz>/{_estaciones|_comunes|<sistema>/L<linea>/<estacion>}/<hash>.mp3\n";
            zip.write(txt.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return n[0];
    }

    private static void agregar(ZipOutputStream zip, File dir, String ruta, int[] n) throws IOException {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        java.util.Arrays.sort(fs);
        byte[] buf = new byte[16 * 1024];
        for (File f : fs) {
            String r = ruta + "/" + f.getName();
            if (f.isDirectory()) { agregar(zip, f, r, n); continue; }
            if (!f.getName().endsWith(".mp3") || f.length() == 0) continue;
            ZipEntry e = new ZipEntry(r);
            e.setTime(f.lastModified());
            zip.putNextEntry(e);
            try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
                int k;
                while ((k = in.read(buf)) > 0) zip.write(buf, 0, k);
            }
            zip.closeEntry();
            n[0]++;
        }
    }

    /** Lee el .zip de {@code in} (lo cierra) y copia a la caché solo los .mp3 bajo voz/ con una ruta
     *  válida. Sobrescribe el existente con el mismo nombre (misma frase). */
    public static Resultado importar(Context ctx, InputStream in) throws IOException {
        File raiz = raizVoz(ctx);
        String raizCanon = raiz.getCanonicalPath() + File.separator;
        Resultado res = new Resultado();
        long total = 0;
        byte[] buf = new byte[16 * 1024];
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(in))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                String rel = rutaValida(e.getName());
                if (rel == null) { res.omitidos++; continue; }
                File destino = new File(raiz, rel);
                if (!destino.getCanonicalPath().startsWith(raizCanon)) { res.omitidos++; continue; }  // zip-slip
                File dir = destino.getParentFile();
                if (dir != null && !dir.exists() && !dir.mkdirs()) { res.omitidos++; continue; }
                File tmp = new File(dir, destino.getName() + ".tmp");
                long tam = 0;
                boolean ok = true;
                try (OutputStream o = new BufferedOutputStream(new FileOutputStream(tmp))) {
                    int k;
                    while ((k = zip.read(buf)) > 0) {
                        tam += k;
                        if (tam > MAX_ARCHIVO || total + tam > MAX_TOTAL) { ok = false; break; }
                        o.write(buf, 0, k);
                    }
                }
                if (ok && tam > 0 && pareceMp3(tmp) && (!destino.exists() || destino.delete()) && tmp.renameTo(destino)) {
                    res.importados++;
                    total += tam;
                } else {
                    //noinspection ResultOfMethodCallIgnored
                    tmp.delete();
                    res.omitidos++;
                    if (total + tam > MAX_TOTAL) break;
                }
            }
        }
        return res;
    }

    /** "voz/Mia/_comunes/abc.mp3" -> "Mia/_comunes/abc.mp3"; null si no es un audio con la jerarquía
     *  esperada (3 a 6 segmentos tras voz/, cada uno con caracteres seguros, sin "." ni ".."). */
    static String rutaValida(String nombre) {
        if (nombre == null) return null;
        String n = nombre.replace('\\', '/');
        while (n.startsWith("/")) n = n.substring(1);
        if (!n.startsWith("voz/") || !n.toLowerCase(java.util.Locale.ROOT).endsWith(".mp3")) return null;
        String[] seg = n.substring(4).split("/");
        if (seg.length < 3 || seg.length > 6) return null;
        for (String s : seg) {
            if (s.isEmpty() || s.equals(".") || s.equals("..") || !SEGMENTO.matcher(s).matches()) return null;
        }
        return n.substring(4);
    }

    /** Cabecera ID3 o sincronía de cuadro MPEG (0xFFE). */
    private static boolean pareceMp3(File f) {
        byte[] b = new byte[3];
        try (InputStream in = new FileInputStream(f)) {
            if (in.read(b) < 2) return false;
        } catch (IOException e) {
            return false;
        }
        if (b[0] == 'I' && b[1] == 'D' && b[2] == '3') return true;
        return (b[0] & 0xFF) == 0xFF && (b[1] & 0xE0) == 0xE0;
    }
}
