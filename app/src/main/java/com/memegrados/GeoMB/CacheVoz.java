package com.memegrados.GeoMB;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Caché de los audios de voz en el teléfono (voz/&lt;voz&gt;/..., ver {@link Fragmento#rutaRelativa}).
 * Antes de pedir un audio al servidor, {@link #existente} lo busca también donde pudo quedar:
 * <ul>
 *   <li>el esquema anterior ({@code _comunes/}, {@code _estaciones/}, {@code <sistema>/L<n>/_general/},
 *       ramales mezclados en la carpeta de su troncal) o un .zip importado con ese esquema: se MUEVE
 *       a su lugar nuevo;</li>
 *   <li>la carpeta de la MISMA estación en otra línea o sistema (Indios Verdes en L1 y L7, un mismo
 *       nombre leído igual): se COPIA, sin volver a descargarlo.</li>
 * </ul>
 * Así un audio que ya está en el teléfono nunca se vuelve a pedir.
 */
final class CacheVoz {

    private CacheVoz() {}

    /** Carpeta del caché. Cambia con la versión del audio del servidor: "voz" = mp3 crudos (cada
     *  motor a su volumen: Ximena fuerte, Mia baja); "voz_n1" = normalizados a −16 LUFS en el
     *  servidor, todos al mismo nivel. Al cambiarla, el teléfono vuelve a bajar los audios (el
     *  servidor los tiene en caché: no se vuelven a sintetizar) y {@link #limpiarVersionesViejas}
     *  borra los anteriores. */
    static final String CARPETA = "voz_n1";
    private static final String[] CARPETAS_VIEJAS = {"voz"};

    static File raiz(Context ctx) {
        return new File(base(ctx), CARPETA);
    }

    private static File base(Context ctx) {
        File base = ctx.getExternalFilesDir(null);
        if (base == null) base = ctx.getFilesDir();
        return base;
    }

    /** Borra (en segundo plano) los audios de versiones anteriores del caché. Una vez por arranque. */
    static void limpiarVersionesViejas(Context ctx) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                for (String n : CARPETAS_VIEJAS) borrarArbol(new File(base(app), n));
            } catch (Throwable ignore) {}
        }, "voz-limpieza").start();
    }

    private static void borrarArbol(File f) {
        if (f == null || !f.exists()) return;
        File[] hijos = f.listFiles();
        if (hijos != null) for (File h : hijos) borrarArbol(h);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    /** Dónde VA el audio (crea la carpeta); no dice si existe. */
    static File archivo(Context ctx, String voz, Fragmento f, int linea) {
        return archivo(raiz(ctx), voz, f, linea);
    }

    static File archivo(File raiz, String voz, Fragmento f, int linea) {
        File out = new File(raiz, voz + "/" + f.rutaRelativa(linea));
        File dir = out.getParentFile();
        if (dir != null && !dir.exists()) //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        return out;
    }

    static boolean valido(File f) {
        return f != null && f.isFile() && f.length() > 0;
    }

    /** El audio en su lugar si ya está en el teléfono (recuperándolo de otra carpeta si hace falta);
     *  null si de verdad hay que descargarlo. */
    static File existente(Context ctx, String voz, Fragmento f, int linea) {
        return existente(raiz(ctx), voz, f, linea);
    }

    static File existente(File raiz, String voz, Fragmento f, int linea) {
        File destino = archivo(raiz, voz, f, linea);
        if (valido(destino)) return destino;
        File dirVoz = new File(raiz, voz);
        String nombre = f.nombreArchivo();
        // 1) Esquema anterior: se mueve.
        File viejo;
        if (f.tipo == Fragmento.COMUN) viejo = new File(dirVoz, "_comunes/" + nombre);
        else if (f.tipo == Fragmento.ESTACION) viejo = new File(dirVoz, "_estaciones/" + nombre);
        else viejo = new File(dirVoz, Sistemas.carpeta(Sistemas.sistemaDe(linea)) + "/L" + Sistemas.numeroDeLinea(linea)
                + "/" + Locuciones.carpetaEstacion(f.estacion) + "/" + nombre);
        if (recuperar(viejo, destino, true)) return destino;
        // 2) Misma carpeta de estación (o "_general" viejo) en cualquier otra línea/sistema.
        String sub = f.esGeneral() ? "_general"
                : Locuciones.carpetaEstacion(f.tipo == Fragmento.ESTACION ? f.texto : f.estacion);
        File[] sistemas = dirVoz.listFiles(File::isDirectory);
        if (sistemas == null) return null;
        for (File sis : sistemas) {
            if (sis.getName().startsWith("_")) continue;
            File[] lineas = sis.listFiles(File::isDirectory);
            if (lineas == null) continue;
            for (File l : lineas) {
                File cand = new File(l, sub + "/" + nombre);
                if (!cand.equals(destino) && recuperar(cand, destino, f.esGeneral())) return destino;
            }
        }
        return null;
    }

    private static boolean recuperar(File origen, File destino, boolean mover) {
        if (!valido(origen)) return false;
        if (mover && origen.renameTo(destino)) return true;
        try {
            copiar(origen, destino);
            return valido(destino);
        } catch (IOException e) {
            //noinspection ResultOfMethodCallIgnored
            destino.delete();
            return false;
        }
    }

    static void copiar(File origen, File destino) throws IOException {
        File tmp = new File(destino.getPath() + ".tmp");
        try (InputStream in = new FileInputStream(origen); OutputStream out = new FileOutputStream(tmp)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        if (!tmp.renameTo(destino)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            throw new IOException("no se pudo renombrar " + tmp);
        }
    }

    /** Borra todo voz/ (recursivo). Devuelve cuántos ARCHIVOS borró. */
    static int borrarTodo(Context ctx) {
        return borrar(raiz(ctx));
    }

    private static int borrar(File dir) {
        int n = 0;
        File[] fs = dir.listFiles();
        if (fs == null) return 0;
        for (File f : fs) {
            if (f.isDirectory()) { n += borrar(f); f.delete(); }
            else if (f.delete()) n++;
        }
        return n;
    }
}
