package com.memegrados.GeoMB;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Confirmación facial OBLIGATORIA de la verificación de identidad, 100 % en el teléfono:
 * <ol>
 *   <li>Se localiza el rostro en la foto de la identificación (ML Kit) y se saca su huella
 *       (MobileFaceNet, LiteRT).</li>
 *   <li>Con la cámara frontal en vivo se pide una prueba de vida con retos al azar (parpadear y
 *       girar la cabeza o sonreír), siempre con la MISMA cara rastreada y sin nadie más en cuadro.</li>
 *   <li>Con la cara de frente se compara su huella con la de la identificación.</li>
 * </ol>
 * Las imágenes del rostro solo existen en memoria mientras dura la comparación: nunca se escriben a
 * disco ni se envían. Lo único que queda es el resultado (coincide / no coincide).
 */
public class RostroActivity extends AppCompatActivity {

    static final String EXTRA_FOTO_ID = "foto_id";
    static final int RESULT_SIN_ROSTRO_ID = RESULT_FIRST_USER + 1;
    static final int RESULT_NO_COINCIDE = RESULT_FIRST_USER + 2;

    private static final long LIMITE_MS = 45_000;
    private static final int MAX_INTENTOS = 3;
    private static final int MAX_COMPARACIONES = 6;

    private PreviewView vistaCamara;
    private TextView instruccion, detalle;
    private Button btnReintentar;

    private final ExecutorService hilo = Executors.newSingleThreadExecutor();
    private RostroMotor motor;            // solo se usa en `hilo`
    private FaceDetector detectorVivo;
    private Bitmap rostroId;              // recorte 112×112 de la identificación (memoria)
    private float[] huellaId;
    private ProcessCameraProvider proveedor;

    // Estado del intento (solo en `hilo`, salvo las banderas volátiles).
    private volatile boolean activo = false, terminado = false;
    private final List<RostroMath.Reto> retos = new ArrayList<>();
    private int retoActual;
    private Integer caraRastreada;
    private long inicio;
    private int comparaciones;
    private float mejor;
    private int intentos;
    private int ultimoTexto;

    private final ActivityResultLauncher<String> permisoCamara =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
                if (ok) prepararIdentificacion();
                else fallarYSalir(R.string.ident_sin_camara, RESULT_CANCELED);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setTitle(R.string.rostro_titulo);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(16 * d);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);
        col.setFitsSystemWindows(true);

        instruccion = new TextView(this);
        instruccion.setTextSize(22);
        instruccion.setGravity(Gravity.CENTER);
        instruccion.setTypeface(instruccion.getTypeface(), android.graphics.Typeface.BOLD);
        instruccion.setText(R.string.rostro_preparando);
        col.addView(instruccion, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        detalle = new TextView(this);
        detalle.setTextSize(14);
        detalle.setGravity(Gravity.CENTER);
        detalle.setPadding(0, pad / 3, 0, pad / 2);
        col.addView(detalle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout marco = new FrameLayout(this);
        vistaCamara = new PreviewView(this);
        vistaCamara.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        marco.addView(vistaCamara, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        col.addView(marco, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        btnReintentar = new Button(this);
        btnReintentar.setText(R.string.rostro_reintentar);
        btnReintentar.setVisibility(android.view.View.GONE);
        btnReintentar.setOnClickListener(v -> reintentar());
        col.addView(btnReintentar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView privacidad = new TextView(this);
        privacidad.setText(R.string.rostro_privacidad);
        privacidad.setTextSize(12);
        privacidad.setPadding(0, pad / 2, 0, 0);
        col.addView(privacidad);

        setContentView(col);

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            prepararIdentificacion();
        else permisoCamara.launch(Manifest.permission.CAMERA);
    }

    /** Paso 1 (en segundo plano): modelo + huella del rostro de la identificación. */
    private void prepararIdentificacion() {
        final String ruta = getIntent().getStringExtra(EXTRA_FOTO_ID);
        hilo.execute(() -> {
            Bitmap foto = null;
            try {
                if (ruta == null) throw new IllegalStateException("sin foto");
                motor = new RostroMotor(this);
                foto = RostroMotor.cargarDerecha(ruta, 1600);
                if (foto == null) throw new IllegalStateException("foto ilegible");
                FaceDetector det = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .setMinFaceSize(0.05f)
                        .build());
                List<Face> caras;
                try { caras = Tasks.await(det.process(InputImage.fromBitmap(foto, 0))); }
                finally { det.close(); }
                Face cara = RostroMotor.mayor(caras);
                Bitmap recorte = cara != null ? RostroMotor.alinear(foto, cara) : null;
                if (recorte == null) {
                    runOnUiThread(() -> fallarYSalir(R.string.rostro_sin_rostro_id, RESULT_SIN_ROSTRO_ID));
                    return;
                }
                rostroId = recorte;
                huellaId = motor.huellas(recorte, recorte)[0];
                detectorVivo = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                        .setMinFaceSize(0.15f)
                        .enableTracking()
                        .build());
                runOnUiThread(this::iniciarCamara);
            } catch (Throwable e) {
                Telemetria.registrarError(getApplicationContext(), Telemetria.ERR_EXCEPCION, "Rostro.preparar", String.valueOf(e));
                runOnUiThread(() -> fallarYSalir(R.string.rostro_error, RESULT_CANCELED));
            } finally {
                if (foto != null) foto.recycle();
            }
        });
    }

    /** Paso 2: cámara frontal con vista previa + análisis cuadro a cuadro. */
    private void iniciarCamara() {
        if (isFinishing() || isDestroyed()) return;
        ListenableFuture<ProcessCameraProvider> f = ProcessCameraProvider.getInstance(this);
        f.addListener(() -> {
            try {
                proveedor = f.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(vistaCamara.getSurfaceProvider());
                ImageAnalysis analisis = new ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analisis.setAnalyzer(hilo, this::analizar);
                proveedor.unbindAll();
                proveedor.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analisis);
                hilo.execute(this::nuevoIntento);
            } catch (Throwable e) {
                Telemetria.registrarError(getApplicationContext(), Telemetria.ERR_EXCEPCION, "Rostro.camara", String.valueOf(e));
                fallarYSalir(R.string.rostro_error, RESULT_CANCELED);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /** Retos al azar: siempre parpadear + (girar o sonreír), en orden aleatorio. (En `hilo`.) */
    private void nuevoIntento() {
        retos.clear();
        retos.add(new RostroMath.Reto(RostroMath.PARPADEA));
        retos.add(new RostroMath.Reto(Math.random() < 0.5 ? RostroMath.GIRA : RostroMath.SONRIE));
        Collections.shuffle(retos);
        retoActual = 0;
        caraRastreada = null;
        comparaciones = 0;
        mejor = -1f;
        inicio = SystemClock.elapsedRealtime();
        ultimoTexto = 0;
        activo = true;
    }

    /** Reinicia los retos (otra cara o varias caras): la prueba de vida debe ser de UNA sola persona. */
    private void reiniciarRetos() {
        for (int i = 0; i < retos.size(); i++) retos.set(i, new RostroMath.Reto(retos.get(i).tipo));
        retoActual = 0;
        comparaciones = 0;
        mejor = -1f;
    }

    private void analizar(ImageProxy img) {
        if (!activo || terminado || detectorVivo == null) { img.close(); return; }
        Bitmap cuadro;
        try {
            cuadro = RostroMotor.rotar(img.toBitmap(), img.getImageInfo().getRotationDegrees());
        } catch (Throwable e) {
            return;
        } finally {
            try { img.close(); } catch (Throwable ignore) {}
        }
        try {
            List<Face> caras = Tasks.await(detectorVivo.process(InputImage.fromBitmap(cuadro, 0)));
            procesar(cuadro, caras);
        } catch (Throwable e) {
            Telemetria.registrarError(getApplicationContext(), Telemetria.ERR_EXCEPCION, "Rostro.analizar", String.valueOf(e));
        } finally {
            cuadro.recycle();   // el cuadro de la cámara nunca sale de la memoria
        }
    }

    private void procesar(Bitmap cuadro, List<Face> caras) {
        if (SystemClock.elapsedRealtime() - inicio > LIMITE_MS) { fallo(R.string.rostro_tiempo, false); return; }
        if (caras.isEmpty()) { mostrar(R.string.rostro_sin_cara); return; }
        if (caras.size() > 1) { reiniciarRetos(); mostrar(R.string.rostro_varias); return; }
        Face f = caras.get(0);
        Integer id = f.getTrackingId();
        if (caraRastreada == null || !caraRastreada.equals(id)) { caraRastreada = id; reiniciarRetos(); }
        float ancho = f.getBoundingBox().width();
        if (ancho / cuadro.getWidth() < 0.25f) { mostrar(R.string.rostro_acercate); return; }

        float oi = prob(f.getLeftEyeOpenProbability()), od = prob(f.getRightEyeOpenProbability());
        float sonrisa = prob(f.getSmilingProbability());
        float giroY = f.getHeadEulerAngleY(), giroZ = f.getHeadEulerAngleZ();

        if (retoActual < retos.size()) {
            RostroMath.Reto r = retos.get(retoActual);
            mostrar(r.tipo == RostroMath.PARPADEA ? R.string.rostro_parpadea
                    : r.tipo == RostroMath.GIRA ? R.string.rostro_gira : R.string.rostro_sonrie);
            if (r.lectura(oi, od, sonrisa, giroY)) retoActual++;
            return;
        }
        if (!RostroMath.deFrente(oi, od, giroY, giroZ, ancho, cuadro.getWidth())) {
            mostrar(R.string.rostro_de_frente);
            return;
        }
        Bitmap recorte = RostroMotor.alinear(cuadro, f);
        if (recorte == null) return;
        float sim;
        try { sim = RostroMath.coseno(huellaId, motor.huellas(rostroId, recorte)[1]); }
        finally { recorte.recycle(); }
        comparaciones++;
        if (sim > mejor) mejor = sim;
        mostrar(R.string.rostro_comparando);
        if (mejor >= RostroMath.UMBRAL) exito();
        else if (comparaciones >= MAX_COMPARACIONES) fallo(R.string.rostro_no_coincide, true);
    }

    private static float prob(Float p) { return p != null ? p : -1f; }

    private void mostrar(int texto) {
        if (texto == ultimoTexto) return;
        ultimoTexto = texto;
        runOnUiThread(() -> { if (!terminado) instruccion.setText(texto); });
    }

    private void exito() {
        activo = false;
        terminado = true;
        runOnUiThread(() -> {
            instruccion.setText(R.string.rostro_ok);
            setResult(RESULT_OK);
            finish();
        });
    }

    /** Intento fallido: se ofrece reintentar hasta {@link #MAX_INTENTOS}. (En `hilo`.) */
    private void fallo(int texto, boolean noCoincide) {
        activo = false;
        intentos++;
        Telemetria.registrarError(getApplicationContext(), Telemetria.ERR_EXCEPCION, "Rostro.intento",
                (noCoincide ? "no_coincide" : "tiempo") + " intento=" + intentos);
        final boolean agotado = intentos >= MAX_INTENTOS;
        runOnUiThread(() -> {
            if (agotado) {
                fallarYSalir(noCoincide ? R.string.rostro_demasiados : texto,
                        noCoincide ? RESULT_NO_COINCIDE : RESULT_CANCELED);
                return;
            }
            instruccion.setText(texto);
            detalle.setText(getString(R.string.rostro_intentos, MAX_INTENTOS - intentos));
            btnReintentar.setVisibility(android.view.View.VISIBLE);
        });
    }

    private void reintentar() {
        btnReintentar.setVisibility(android.view.View.GONE);
        detalle.setText("");
        hilo.execute(this::nuevoIntento);
    }

    private void fallarYSalir(int texto, int resultado) {
        terminado = true;
        activo = false;
        android.widget.Toast.makeText(this, texto, android.widget.Toast.LENGTH_LONG).show();
        setResult(resultado);
        finish();
    }

    @Override
    protected void onDestroy() {
        terminado = true;
        activo = false;
        try { if (proveedor != null) proveedor.unbindAll(); } catch (Throwable ignore) {}
        // Liberar modelo, detector y la huella/recorte en el mismo hilo que los usa.
        try {
            hilo.execute(() -> {
                try { if (detectorVivo != null) detectorVivo.close(); } catch (Throwable ignore) {}
                try { if (motor != null) motor.close(); } catch (Throwable ignore) {}
                if (rostroId != null) rostroId.recycle();
                rostroId = null;
                huellaId = null;
            });
        } catch (Throwable ignore) {}
        hilo.shutdown();
        super.onDestroy();
    }
}
