package com.memegrados.GeoMB;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.Rect;
import android.media.ExifInterface;

import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceLandmark;

import org.tensorflow.lite.Interpreter;

import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Huella facial con MobileFaceNet (LiteRT, en el teléfono). Todo en memoria: ninguna imagen de
 * rostro se escribe a disco. NO es seguro entre hilos: usar siempre desde el mismo hilo.
 */
final class RostroMotor implements AutoCloseable {

    static final int LADO = 112;
    private static final String MODELO = "mobilefacenet.tflite";

    private final Interpreter interprete;
    private final int idxA, idxB;

    RostroMotor(Context c) throws Exception {
        ByteBuffer modelo = cargar(c);
        Interpreter.Options o = new Interpreter.Options();
        o.setNumThreads(2);
        interprete = new Interpreter(modelo, o);
        // El modelo recibe DOS rostros (img1, img2) y devuelve sus dos huellas [2,128].
        int a = 0, b = 1;
        if (interprete.getInputTensorCount() >= 2) {
            String n0 = interprete.getInputTensor(0).name();
            if (n0 != null && n0.contains("2")) { a = 1; b = 0; }
        }
        idxA = a; idxB = b;
    }

    private static ByteBuffer cargar(Context c) throws Exception {
        try (AssetFileDescriptor fd = c.getAssets().openFd(MODELO);
             FileInputStream in = new FileInputStream(fd.getFileDescriptor())) {
            FileChannel ch = in.getChannel();
            MappedByteBuffer m = ch.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
            return m;
        } catch (Exception comprimido) {
            // Por si el asset quedó comprimido: se lee completo a un buffer directo.
            try (InputStream in = c.getAssets().open(MODELO)) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(4 << 20);
                byte[] buf = new byte[64 << 10];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                byte[] bytes = out.toByteArray();
                ByteBuffer bb = ByteBuffer.allocateDirect(bytes.length).order(ByteOrder.nativeOrder());
                bb.put(bytes).rewind();
                return bb;
            }
        }
    }

    /** Huellas de dos rostros ya alineados a 112×112. */
    float[][] huellas(Bitmap a, Bitmap b) {
        Object[] entradas = new Object[2];
        entradas[idxA] = tensor(a);
        entradas[idxB] = tensor(b);
        float[][] salida = new float[2][128];
        Map<Integer, Object> salidas = new HashMap<>();
        salidas.put(0, salida);
        interprete.runForMultipleInputsOutputs(entradas, salidas);
        return salida;
    }

    /** NCHW, RGB en [0,1]. */
    private static ByteBuffer tensor(Bitmap bmp) {
        int[] px = new int[LADO * LADO];
        bmp.getPixels(px, 0, LADO, 0, 0, LADO, LADO);
        ByteBuffer bb = ByteBuffer.allocateDirect(3 * LADO * LADO * 4).order(ByteOrder.nativeOrder());
        for (int canal = 0; canal < 3; canal++) {
            int corr = 16 - 8 * canal;   // R, G, B
            for (int p : px) bb.putFloat(((p >> corr) & 0xFF) / 255f);
        }
        bb.rewind();
        return bb;
    }

    @Override public void close() { interprete.close(); }

    // ---------------------------------------------------------------- utilidades de imagen

    /** Recorte alineado 112×112 del rostro (por los ojos) o null si el detector no dio los ojos. */
    static Bitmap alinear(Bitmap fuente, Face cara) {
        FaceLandmark oi = cara.getLandmark(FaceLandmark.LEFT_EYE);
        FaceLandmark od = cara.getLandmark(FaceLandmark.RIGHT_EYE);
        if (oi == null || od == null) return null;
        PointF p = oi.getPosition(), q = od.getPosition();
        float[] t = RostroMath.similitud(p.x, p.y, q.x, q.y);
        if (t == null) return null;
        Matrix m = new Matrix();
        m.setValues(new float[]{t[0], -t[1], t[2], t[1], t[0], t[3], 0, 0, 1});
        Bitmap out = Bitmap.createBitmap(LADO, LADO, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        cv.drawColor(0xFF000000);
        cv.drawBitmap(fuente, m, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
        return out;
    }

    /** El rostro más grande (en la credencial es la foto principal; el holograma/fantasma es menor). */
    static Face mayor(List<Face> caras) {
        Face mejor = null;
        long area = -1;
        for (Face f : caras) {
            Rect r = f.getBoundingBox();
            long a = (long) r.width() * r.height();
            if (a > area) { area = a; mejor = f; }
        }
        return mejor;
    }

    /** Carga la foto de la identificación ya enderezada (EXIF) y reducida a ≤ maxLado px. */
    static Bitmap cargarDerecha(String ruta, int maxLado) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(ruta, o);
        int escala = 1;
        while (Math.max(o.outWidth, o.outHeight) / escala > maxLado * 2) escala *= 2;
        o = new BitmapFactory.Options();
        o.inSampleSize = escala;
        Bitmap b = BitmapFactory.decodeFile(ruta, o);
        if (b == null) return null;
        int grados = 0;
        try {
            int or = new ExifInterface(ruta).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            if (or == ExifInterface.ORIENTATION_ROTATE_90) grados = 90;
            else if (or == ExifInterface.ORIENTATION_ROTATE_180) grados = 180;
            else if (or == ExifInterface.ORIENTATION_ROTATE_270) grados = 270;
        } catch (Exception ignore) {}
        float f = Math.min(1f, (float) maxLado / Math.max(b.getWidth(), b.getHeight()));
        if (grados == 0 && f >= 1f) return b;
        Matrix m = new Matrix();
        m.postScale(f, f);
        m.postRotate(grados);
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }

    /** Gira un cuadro de la cámara a su orientación vertical. */
    static Bitmap rotar(Bitmap b, int grados) {
        if (grados % 360 == 0) return b;
        Matrix m = new Matrix();
        m.postRotate(grados);
        Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
        if (r != b) b.recycle();
        return r;
    }
}
