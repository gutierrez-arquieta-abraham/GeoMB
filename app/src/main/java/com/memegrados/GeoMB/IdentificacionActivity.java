package com.memegrados.GeoMB;

import android.Manifest;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Verificación de identidad LOCAL (sustituye al proveedor externo): el usuario toma una foto de su
 * identificación oficial, el texto se lee en el propio teléfono (ML Kit, sin red) y se extrae el
 * nombre. La foto queda guardada SOLO en el almacenamiento privado de la app
 * ({@link Verificacion#archivoIdentificacion}); a ningún servidor se manda nada. Lo único que usa
 * el resto de la app es el nombre (firma de los reportes).
 *
 * Tras confirmar el nombre sigue la confirmación facial OBLIGATORIA ({@link RostroActivity}); solo si
 * el rostro en vivo coincide con el de la identificación se guarda la verificación.
 */
public class IdentificacionActivity extends AppCompatActivity {

    private ImageView vista;
    private TextView estado;
    private Button btnEscanear, btnConfirmar;
    private File captura;          // foto recién tomada (aún sin confirmar)
    private String nombreLeido;

    private final ActivityResultLauncher<android.content.Intent> rostro =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), r -> {
                if (r.getResultCode() == RESULT_OK && nombreLeido != null && captura != null) {
                    Verificacion.guardar(this, nombreLeido, captura);
                    android.widget.Toast.makeText(this, R.string.verif_listo, android.widget.Toast.LENGTH_SHORT).show();
                    setResult(RESULT_OK);
                    finish();
                } else if (r.getResultCode() == RostroActivity.RESULT_SIN_ROSTRO_ID) {
                    estado.setText(R.string.rostro_sin_rostro_id);
                    btnConfirmar.setEnabled(false);
                } else if (r.getResultCode() == RostroActivity.RESULT_NO_COINCIDE) {
                    estado.setText(R.string.rostro_demasiados);
                    btnConfirmar.setEnabled(false);
                } else {
                    estado.setText(R.string.rostro_pendiente);
                }
            });

    private final ActivityResultLauncher<String> permisoCamara =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
                if (ok) tomarFoto();
                else estado.setText(R.string.ident_sin_camara);
            });

    private final ActivityResultLauncher<Uri> camara =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
                if (ok && captura != null && captura.length() > 0) leer();
                else estado.setText(R.string.ident_instrucciones);
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) {
            String c = savedInstanceState.getString("captura");
            if (c != null) captura = new File(c);
            nombreLeido = savedInstanceState.getString("nombre");
        }
        setTitle(R.string.verif_titulo);
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(20 * d);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(pad, pad, pad, pad);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView titulo = new TextView(this);
        titulo.setText(R.string.verif_titulo);
        titulo.setTextSize(22);
        titulo.setTypeface(titulo.getTypeface(), android.graphics.Typeface.BOLD);
        col.addView(titulo);

        estado = new TextView(this);
        estado.setText(R.string.ident_instrucciones);
        estado.setTextSize(15);
        estado.setPadding(0, pad / 2, 0, pad / 2);
        col.addView(estado, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        vista = new ImageView(this);
        vista.setAdjustViewBounds(true);
        vista.setScaleType(ImageView.ScaleType.FIT_CENTER);
        col.addView(vista, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.round(220 * d)));

        btnEscanear = new Button(this);
        btnEscanear.setText(R.string.ident_escanear);
        btnEscanear.setOnClickListener(v -> pedirCamara());
        col.addView(btnEscanear, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btnConfirmar = new Button(this);
        btnConfirmar.setText(R.string.ident_confirmar);
        btnConfirmar.setEnabled(false);
        btnConfirmar.setOnClickListener(v -> confirmar());
        col.addView(btnConfirmar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView privacidad = new TextView(this);
        privacidad.setText(R.string.ident_privacidad);
        privacidad.setTextSize(12);
        privacidad.setPadding(0, pad, 0, 0);
        col.addView(privacidad);

        ScrollView sv = new ScrollView(this);
        sv.setFitsSystemWindows(true);
        sv.addView(col);
        setContentView(sv);
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (captura != null) out.putString("captura", captura.getPath());   // la cámara puede rotar/recrear
        if (nombreLeido != null) out.putString("nombre", nombreLeido);
    }

    private void pedirCamara() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            tomarFoto();
        else permisoCamara.launch(Manifest.permission.CAMERA);
    }

    private void tomarFoto() {
        try {
            File dir = Verificacion.carpeta(this);
            captura = new File(dir, "captura.jpg");
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", captura);
            btnConfirmar.setEnabled(false);
            camara.launch(uri);
        } catch (Exception e) {
            Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "Identificacion.tomarFoto", String.valueOf(e));
            estado.setText(R.string.ident_error);
        }
    }

    /** Lee el texto de la foto en el teléfono (ML Kit) y busca el nombre. */
    private void leer() {
        estado.setText(R.string.ident_leyendo);
        mostrarVista();
        InputImage img;
        try {
            img = InputImage.fromFilePath(this, Uri.fromFile(captura));   // respeta la rotación EXIF
        } catch (Exception e) {
            estado.setText(R.string.ident_error);
            return;
        }
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(img)
                .addOnSuccessListener(t -> {
                    if (isFinishing() || isDestroyed()) return;
                    nombreLeido = NombreIdentificacion.extraer(renglones(t));
                    if (nombreLeido == null) {
                        estado.setText(R.string.ident_no_leido);
                        btnConfirmar.setEnabled(false);
                    } else {
                        estado.setText(getString(R.string.ident_nombre_leido, nombreLeido));
                        btnConfirmar.setEnabled(true);
                        btnEscanear.setText(R.string.ident_repetir);
                    }
                })
                .addOnFailureListener(e -> {
                    if (isFinishing() || isDestroyed()) return;
                    Telemetria.registrarError(this, Telemetria.ERR_EXCEPCION, "Identificacion.ocr", String.valueOf(e));
                    estado.setText(R.string.ident_error);
                });
    }

    private static List<NombreIdentificacion.Renglon> renglones(Text t) {
        List<NombreIdentificacion.Renglon> res = new ArrayList<>();
        for (Text.TextBlock b : t.getTextBlocks())
            for (Text.Line l : b.getLines()) {
                Rect r = l.getBoundingBox();
                if (r == null) continue;
                res.add(new NombreIdentificacion.Renglon(l.getText(), r.left, r.top, r.right, r.bottom));
            }
        return res;
    }

    private void mostrarVista() {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(captura.getPath(), o);
            int escala = 1;
            while (Math.max(o.outWidth, o.outHeight) / escala > 1200) escala *= 2;
            o = new BitmapFactory.Options();
            o.inSampleSize = escala;
            Bitmap b = BitmapFactory.decodeFile(captura.getPath(), o);
            if (b != null) vista.setImageBitmap(b);
        } catch (Throwable ignore) {}
    }

    private void confirmar() {
        if (nombreLeido == null || captura == null || !captura.exists()) return;
        // Paso obligatorio: confirmación facial contra la foto de esta identificación.
        try {
            rostro.launch(new android.content.Intent(this, RostroActivity.class)
                    .putExtra(RostroActivity.EXTRA_FOTO_ID, captura.getPath()));
        } catch (Exception e) {
            estado.setText(R.string.rostro_error);
        }
    }

    @Override
    protected void onDestroy() {
        // Foto sin confirmar: no se queda en el teléfono.
        if (!isChangingConfigurations() && captura != null && captura.exists()) {
            //noinspection ResultOfMethodCallIgnored
            captura.delete();
        }
        super.onDestroy();
    }
}
