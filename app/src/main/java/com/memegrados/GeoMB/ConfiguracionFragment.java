package com.memegrados.GeoMB;

import android.content.pm.PackageInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.fragment.app.Fragment;

import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.ump.ConsentInformation;
import com.google.android.ump.UserMessagingPlatform;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import java.io.InputStream;

// ============================================================
// CLASE    : ConfiguracionFragment   (extends Fragment)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Pantalla "Configuración" (antes "Acerca de"): organizada en 2 MÓDULOS
// visuales -- Personalización (perfil de Google, idioma, ahorro de datos,
// refresco del mapa, Mostrar Mexibús, sincronización, notificaciones,
// descarga de voz offline) y Agradecimientos (info de la app) -- más el
// "modo personalizado" OCULTO (5 toques al logo). Es el panel de
// configuración que lee/escribe en Modos.
// ============================================================
/** Configuración (perfil + ajustes) y agradecimientos, en 2 módulos, más el "modo personalizado" oculto. */
public class ConfiguracionFragment extends Fragment {

    private View panel;
    private SwitchMaterial swCachondo, swPbs, swEstiloCiti, swUnidadesPatio, swInterpLocal;
    private SwitchMaterial swVozXimenaMetrobus, swVozXimenaMexibus, swVozXimenaMexicable;
    private View btnVerClaves;
    private AlertDialog dlgDescargaAudios;   // se cierra en onDestroyView para no dejar la ventana "colgada"
    private final CheckBox[] chkLineas = new CheckBox[8];   // 1..7 (índice 0 sin usar)
    private final java.util.LinkedHashMap<Integer, CheckBox> chkTodas = new java.util.LinkedHashMap<>();  // Metrobús + Mexibús
    private int taps = 0;
    private long ultimoTap = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());

    // Reporte de un problema DE LA APP (ver ReporteApp): imagen opcional elegida de la galería.
    private Uri imagenReporteApp;
    private TextView txtImagenReporteApp;
    private final ActivityResultLauncher<String> elegirImagenReporteApp =
            registerForActivityResult(new ActivityResultContracts.GetContent(), uri -> {
                if (uri != null) fijarImagenReporteApp(uri);
            });

    // Exportar / importar los audios de voz como .zip (ver VozZip), con el selector de archivos del sistema.
    private final ActivityResultLauncher<String> exportarAudiosZip =
            registerForActivityResult(new ActivityResultContracts.CreateDocument("application/zip"), uri -> {
                if (uri != null) exportarAudios(uri);
            });
    private final ActivityResultLauncher<String[]> importarAudiosZip =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) importarAudios(uri);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_configuracion, container, false);
    }

    /** Evita dejar la "carta" de progreso colgada (window leak) si el fragmento se destruye a
     *  mitad de una descarga; la descarga en sí sigue viva en {@link DescargaVozService}. */
    @Override
    public void onDestroyView() {
        if (dlgDescargaAudios != null) {
            try { if (dlgDescargaAudios.isShowing()) dlgDescargaAudios.dismiss(); } catch (Exception ignore) {}
            dlgDescargaAudios = null;
        }
        DescargaVozService.setEscucha(null);
        super.onDestroyView();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        // Excepción: en Configuración solo el nombre de la app y los títulos de módulo
        // ("Personalización"/"Agradecimientos") usan Tipo Metro.
        Tipografia.aplicar((TextView) view.findViewById(R.id.txt_app_nombre));
        Tipografia.aplicar((TextView) view.findViewById(R.id.txt_agradecimientos));
        Tipografia.aplicar((TextView) view.findViewById(R.id.txt_personalizacion_titulo));

        cargarPerfilGoogle(view);

        TextView txtVersion = view.findViewById(R.id.txt_version);
        String v = "1.0";
        try {
            PackageInfo pi = requireContext().getPackageManager()
                    .getPackageInfo(requireContext().getPackageName(), 0);
            if (pi.versionName != null) v = pi.versionName;
        } catch (Exception ignore) {}
        txtVersion.setText(getString(R.string.acerca_version, v));
        // Colaboradores, Síguenos y cuentas oficiales: filas tocables que abren su Instagram.
        armarLinks(view);

        view.findViewById(R.id.btn_idioma).setOnClickListener(x -> Idiomas.mostrarSelector(requireContext()));
        view.findViewById(R.id.btn_editar_perfil).setOnClickListener(x -> editarPerfil());
        view.findViewById(R.id.btn_descargar_audios).setOnClickListener(x -> menuAudios());
        view.findViewById(R.id.btn_reportar_app).setOnClickListener(x -> mostrarReporteApp());
        view.findViewById(R.id.btn_diagnostico_rendimiento).setOnClickListener(x -> mostrarDiagnosticoRendimiento());
        view.findViewById(R.id.btn_mis_unidades).setOnClickListener(x -> {
            if (requireActivity() instanceof MainActivity) ((MainActivity) requireActivity()).mostrarUnidadesGuardadas();
            else if (requireActivity() instanceof CitiActivity)   // configuración abierta desde el estilo CITI
                ((CitiActivity) requireActivity()).abrirGeoMB(CitiContenedorFragment.MIS_UNIDADES);
        });
        configurarOpcionesPrivacidad(view);
        configurarPrivacidadPublicaYEliminarCuenta(view);
        configurarSimulador(view);
        configurarLecturaLocal(view);

        panel = view.findViewById(R.id.panel_personalizado);
        swCachondo = view.findViewById(R.id.sw_cachondo);
        swPbs = view.findViewById(R.id.sw_pbs);
        swEstiloCiti = view.findViewById(R.id.sw_estilo_citi);
        swUnidadesPatio = view.findViewById(R.id.sw_unidades_patio);
        swInterpLocal = view.findViewById(R.id.sw_interp_local);
        swVozXimenaMetrobus = view.findViewById(R.id.sw_voz_ximena_metrobus);
        swVozXimenaMexibus = view.findViewById(R.id.sw_voz_ximena_mexibus);
        swVozXimenaMexicable = view.findViewById(R.id.sw_voz_ximena_mexicable);
        btnVerClaves = view.findViewById(R.id.btn_ver_claves);
        EditText inputFrase = view.findViewById(R.id.input_frase);

        // Sincronización en segundo plano (siempre visible, independiente del modo oculto)
        SwitchMaterial swSincro = view.findViewById(R.id.sw_sincro);
        swSincro.setChecked(Modos.sincronizacionFondo(requireContext()));
        swSincro.setOnCheckedChangeListener((btn, activar) -> {
            Modos.setSincronizacionFondo(requireContext(), activar);
            if (activar) SincronizacionService.iniciar(requireContext());
            else SincronizacionService.detener(requireContext());
        });

        // Tiempo de actualización del mapa (visible para todos). Rango MAPA_SEG_MIN..MAPA_SEG_MAX.
        TextView txtRefresco = view.findViewById(R.id.txt_refresco_valor);
        android.widget.SeekBar seekRefresco = view.findViewById(R.id.seek_refresco);
        int segAct = Modos.mapaRefrescoSeg(requireContext());
        txtRefresco.setText(getString(R.string.mapa_refresco_valor, segAct));
        seekRefresco.setProgress(segAct - Modos.MAPA_SEG_MIN);
        seekRefresco.setMax(Modos.MAPA_SEG_MAX - Modos.MAPA_SEG_MIN);
        seekRefresco.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(android.widget.SeekBar sb, int prog, boolean fromUser) {
                int seg = prog + Modos.MAPA_SEG_MIN;
                txtRefresco.setText(getString(R.string.mapa_refresco_valor, seg));
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) {
                Modos.setMapaRefrescoSeg(requireContext(), sb.getProgress() + Modos.MAPA_SEG_MIN);   // guarda en el dispositivo
            }
        });

        // Sistemas de transporte: Metrobús, Mexibús y Mexicable siempre activos (sin interruptores).

        // "Ahorro de datos": activo por defecto; espacia el refresco de unidades en vivo y evita
        // descargar la voz Mia mientras se está en datos móviles (ver Red.java).
        SwitchMaterial swAhorroDatos = view.findViewById(R.id.sw_ahorro_datos);
        swAhorroDatos.setChecked(Modos.ahorroDatos(requireContext()));
        swAhorroDatos.setOnCheckedChangeListener((btn, activar) ->
                Modos.setAhorroDatos(requireContext(), activar));

        // "Recibir por líneas": activa la suscripción a afectaciones y despliega el menú por línea.
        View panelLineas = view.findViewById(R.id.panel_notif_lineas);
        SwitchMaterial swAfect = view.findViewById(R.id.sw_notif_afect);
        boolean recibir = Modos.notifAfectaciones(requireContext());
        swAfect.setChecked(recibir);
        if (panelLineas != null) panelLineas.setVisibility(recibir ? View.VISIBLE : View.GONE);
        swAfect.setOnCheckedChangeListener((btn, activar) -> {
            Modos.setNotifAfectaciones(requireContext(), activar);
            com.google.firebase.messaging.FirebaseMessaging fm =
                    com.google.firebase.messaging.FirebaseMessaging.getInstance();
            if (activar) fm.subscribeToTopic("afectaciones");
            else fm.unsubscribeFromTopic("afectaciones");
            if (panelLineas != null) panelLineas.setVisibility(activar ? View.VISIBLE : View.GONE);
        });

        // Avisos de actualización de la app: SIEMPRE activos (sin interruptor). Se fuerza la
        // suscripción para que todos los reciban en la próxima versión.
        Modos.setNotifActualizaciones(requireContext(), true);
        com.google.firebase.messaging.FirebaseMessaging.getInstance().subscribeToTopic("actualizaciones");

        configurarNotifLineas(view);

        view.findViewById(R.id.img_logo).setOnClickListener(v2 -> contarTap());

        view.findViewById(R.id.btn_activar_frase).setOnClickListener(v2 -> {
            String f = inputFrase.getText() != null ? inputFrase.getText().toString() : "";
            aplicarFrase(f);
            inputFrase.setText("");
        });

        // Cada switch aparece al desbloquear su frase y se queda en el panel: se apaga y se vuelve a prender.
        swCachondo.setOnClickListener(v2 -> {
            Modos.setCachondo(requireContext(), swCachondo.isChecked());
            refrescar();
        });
        swEstiloCiti.setOnClickListener(v2 -> {
            Modos.setEstiloCiti(requireContext(), swEstiloCiti.isChecked());
            // El estilo CITI es otra actividad (réplica de la app de Indra): se entra de inmediato.
            // Apagado desde la configuración abierta DENTRO del estilo CITI: se sale a GeoMB.
            if (!swEstiloCiti.isChecked() && requireActivity() instanceof CitiActivity) {
                ((CitiActivity) requireActivity()).salirDelEstilo();
                return;
            }
            if (swEstiloCiti.isChecked() && !(requireActivity() instanceof CitiActivity)) {
                android.content.Intent i = new android.content.Intent(requireContext(), CitiActivity.class);
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            }
        });
        swUnidadesPatio.setOnClickListener(v2 -> {
            Modos.setVerUnidadesPatio(requireContext(), swUnidadesPatio.isChecked());
            refrescar();
        });
        swInterpLocal.setOnClickListener(v2 -> {
            Modos.setInterpretacionLocal(requireContext(), swInterpLocal.isChecked());
            refrescar();
        });
        swPbs.setOnClickListener(v2 -> {
            Modos.setPbs(requireContext(), swPbs.isChecked());
            refrescar();
        });
        swVozXimenaMetrobus.setOnClickListener(v2 -> {
            Modos.setVozXimenaMetrobus(requireContext(), swVozXimenaMetrobus.isChecked());
            refrescar();
        });
        swVozXimenaMexibus.setOnClickListener(v2 -> {
            Modos.setVozXimenaMexibus(requireContext(), swVozXimenaMexibus.isChecked());
            refrescar();
        });
        swVozXimenaMexicable.setOnClickListener(v2 -> {
            Modos.setVozXimenaMexicable(requireContext(), swVozXimenaMexicable.isChecked());
            refrescar();
        });
        btnVerClaves.setOnClickListener(v2 -> verClaves());
        view.findViewById(R.id.btn_salir_personalizado).setOnClickListener(v2 -> {
            Modos.setPersonalizado(requireContext(), false);
            refrescar();
        });

        refrescar();
    }

    /** Encabezado de perfil (módulo Personalización): nombre/correo/foto de la cuenta de Google con
     *  la que se inició sesión ({@link LoginActivity}). La foto se descarga aparte (URL remota de
     *  Google) y se recorta en círculo; si algo falla, se queda el icono genérico de la plantilla. */
    private void cargarPerfilGoogle(View view) {
        TextView txtNombre = view.findViewById(R.id.txt_perfil_nombre);
        TextView txtEmail = view.findViewById(R.id.txt_perfil_email);
        ImageView imgFoto = view.findViewById(R.id.img_perfil_foto);
        FirebaseUser u;
        try {
            u = FirebaseAuth.getInstance().getCurrentUser();
        } catch (Throwable ex) {
            u = null;   // sin Firebase disponible (p. ej. sin Google Play Services): se queda el respaldo
        }
        if (u == null) {
            txtNombre.setText(R.string.config_perfil_sin_nombre);
            txtEmail.setVisibility(View.GONE);
            return;
        }
        String nombre = u.getDisplayName();
        txtNombre.setText(nombre != null && !nombre.isEmpty() ? nombre : getString(R.string.config_perfil_sin_nombre));
        String email = u.getEmail();
        if (email != null && !email.isEmpty()) {
            txtEmail.setText(email);
            txtEmail.setVisibility(View.VISIBLE);
        } else {
            txtEmail.setVisibility(View.GONE);
        }
        cargarFotoPerfil(imgFoto, u.getPhotoUrl());
    }

    /** Descarga (hilo aparte) la foto de perfil de Google y la aplica recortada en círculo. Cualquier
     *  falla (sin red, URL vencida, etc.) simplemente deja el icono genérico de la plantilla. */
    private void cargarFotoPerfil(ImageView iv, Uri photoUrl) {
        if (photoUrl == null) return;
        new Thread(() -> {
            Bitmap bmp = null;
            java.net.HttpURLConnection c = null;
            try {
                c = (java.net.HttpURLConnection) new java.net.URL(photoUrl.toString()).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                try (InputStream in = c.getInputStream()) {
                    bmp = BitmapFactory.decodeStream(in);
                }
            } catch (Throwable ignore) {
                // sin red, URL vencida, etc.: se queda el icono genérico
            } finally {
                if (c != null) c.disconnect();
            }
            if (bmp == null) return;
            Bitmap fondo = bmp;
            handler.post(() -> {
                if (!isAdded()) return;   // el fragmento ya no está en pantalla
                RoundedBitmapDrawable rd = RoundedBitmapDrawableFactory.create(getResources(), fondo);
                rd.setCircular(true);
                iv.setPadding(0, 0, 0, 0);
                iv.setBackground(null);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageDrawable(rd);
            });
        }).start();
    }

    /** Botón "Opciones de privacidad" (reabre el formulario de consentimiento de anuncios): solo
     *  se muestra si UMP determina que el usuario está en una región donde puede revisar su
     *  elección (GDPR/UK), como pide Google al publicar el mensaje de consentimiento. */
    private void configurarOpcionesPrivacidad(View view) {
        View btn = view.findViewById(R.id.btn_privacidad);
        ConsentInformation consentInfo = UserMessagingPlatform.getConsentInformation(requireContext());
        if (consentInfo.getPrivacyOptionsRequirementStatus()
                != ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED) {
            return;
        }
        btn.setVisibility(View.VISIBLE);
        btn.setOnClickListener(x -> UserMessagingPlatform.showPrivacyOptionsForm(requireActivity(),
                formError -> {}));
    }

    /**
     * Política de privacidad pública (web, abre en el navegador — nunca dentro de la app, así se
     * puede revisar/compartir como una URL normal) y "Eliminar mi cuenta" (flujo real, no un
     * simple enlace): ver {@link EliminarCuenta}. Ambos botones son siempre visibles, a
     * diferencia de "Opciones de privacidad" (AdMob) que solo aparece si UMP lo exige.
     */
    private void configurarPrivacidadPublicaYEliminarCuenta(View view) {
        view.findViewById(R.id.btn_donar).setOnClickListener(x -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse(Config.DONACION_URL)));
            } catch (Exception e) {
                Toast.makeText(requireContext(), R.string.eliminar_cuenta_error_token, Toast.LENGTH_SHORT).show();
            }
        });
        view.findViewById(R.id.btn_politica_privacidad).setOnClickListener(x -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse(Config.PRIVACY_URL)));
            } catch (Exception e) {
                Toast.makeText(requireContext(), R.string.eliminar_cuenta_error_token, Toast.LENGTH_SHORT).show();
            }
        });
        view.findViewById(R.id.btn_terminos).setOnClickListener(x -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        Uri.parse(Config.TERMS_URL)));
            } catch (Exception e) {
                Toast.makeText(requireContext(), R.string.eliminar_cuenta_error_token, Toast.LENGTH_SHORT).show();
            }
        });
        view.findViewById(R.id.btn_eliminar_cuenta).setOnClickListener(x -> confirmarEliminarCuenta());
    }

    /** Confirmación explícita (acción destructiva) antes de llamar a {@link EliminarCuenta#eliminar}. */
    /** Tiempos medidos por {@link Rendimiento} en esta sesión, con botón para copiarlos. */
    private void mostrarDiagnosticoRendimiento() {
        String encabezado = "GeoMB " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ") · "
                + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " · Android " + android.os.Build.VERSION.RELEASE
                + "\n" + getString(R.string.config_diag_nota);
        final String texto = Rendimiento.reporte(encabezado);
        TextView tv = new TextView(requireContext());
        tv.setText(texto);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextSize(11f);
        tv.setTextIsSelectable(true);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        tv.setPadding(pad, pad / 2, pad, 0);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(requireContext());
        hs.addView(tv);
        android.widget.ScrollView sv = new android.widget.ScrollView(requireContext());
        sv.addView(hs);
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.config_diag_titulo)
                .setView(sv)
                .setPositiveButton(R.string.config_diag_copiar, (d, w) -> {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("GeoMB rendimiento", texto));
                    Toast.makeText(requireContext(), R.string.config_diag_copiado, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmarEliminarCuenta() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.eliminar_cuenta_confirmar_titulo)
                .setMessage(R.string.eliminar_cuenta_confirmar_mensaje)
                .setPositiveButton(R.string.eliminar_cuenta_confirmar_boton, (d, w) -> ejecutarEliminarCuenta())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void ejecutarEliminarCuenta() {
        AlertDialog progreso = new AlertDialog.Builder(requireContext())
                .setMessage(R.string.eliminar_cuenta_eliminando)
                .setCancelable(false)
                .show();
        EliminarCuenta.eliminar(requireContext(), new EliminarCuenta.Callback() {
            @Override public void onExito() {
                cerrarYCerrarSesion(progreso, R.string.eliminar_cuenta_exito);
            }
            @Override public void onCuentaYaEliminada() {
                cerrarYCerrarSesion(progreso, R.string.eliminar_cuenta_ya_eliminada);
            }
            @Override public void onError(String mensaje) {
                if (progreso.isShowing()) progreso.dismiss();
                if (isAdded()) Toast.makeText(requireContext(), mensaje, Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Éxito o "ya estaba eliminada": mismo resultado para el usuario -- cierra sesión y vuelve
     *  a {@link LoginActivity} con la pila de tareas limpia (no debe poder "regresar" a Main). */
    private void cerrarYCerrarSesion(AlertDialog progreso, int mensajeResId) {
        if (progreso.isShowing()) progreso.dismiss();
        if (!isAdded()) return;
        try { FirebaseAuth.getInstance().signOut(); } catch (Exception ignore) {}
        Verificacion.borrar(requireContext());   // nombre + foto de la identificación guardados en el teléfono
        Toast.makeText(requireContext(), mensajeResId, Toast.LENGTH_LONG).show();
        android.content.Intent i = new android.content.Intent(requireContext(), LoginActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        requireActivity().finish();
    }

    /**
     * Control maestro de avisos por línea: una CASILLA por cada línea (1..7) con el icono de la línea.
     * Apagar una línea evita que ServicioMB te notifique de ella. El botón maestro apaga/enciende todas
     * y alterna su texto entre "Desactivar todas" y "Seleccionar líneas".
     */
    private void configurarNotifLineas(View view) {
        android.widget.LinearLayout cont = view.findViewById(R.id.cont_notif_lineas);
        android.widget.Button maestro = view.findViewById(R.id.btn_lineas_maestro);
        if (cont == null) return;
        cont.removeAllViews();
        chkTodas.clear();
        // Metrobús L1..L7
        for (int n = 1; n <= 7; n++)
            agregarChkLinea(cont, maestro, n, getString(R.string.linea_formato, n), "linea_" + n);
        // Mexibús: troncales (101..104) y ramales (111..113), si la capa está activa.
        if (Modos.mostrarMexibus(requireContext())) {
            for (Linea l : GtfsRepository.getMexibus(requireContext())) {
                int c = l.numero;
                if (!((c >= 101 && c <= 104) || (c >= 111 && c <= 113))) continue;
                String dr = "mexibus_0" + (c >= 111 ? (c - 110) + "a" : String.valueOf(c - 100));
                agregarChkLinea(cont, maestro, c, "MXB L" + Planificador.etiquetaLineaCortaPub(c), dr);
            }
        }
        if (maestro != null) {
            actualizarBotonMaestro(maestro);
            maestro.setOnClickListener(x -> {
                boolean nuevo = !algunaLineaActiva();   // todas apagadas -> encender; alguna activa -> apagar
                for (java.util.Map.Entry<Integer, CheckBox> e : chkTodas.entrySet()) {
                    Modos.setNotifLinea(requireContext(), e.getKey(), nuevo);
                    e.getValue().setChecked(nuevo);
                }
                actualizarBotonMaestro(maestro);
            });
        }
    }

    /** Crea una casilla de notificación para una línea (Metrobús o Mexibús) con su ícono. */
    private void agregarChkLinea(android.widget.LinearLayout cont, android.widget.Button maestro,
                                 int codigo, String etiqueta, String drawableNombre) {
        float dp = getResources().getDisplayMetrics().density;
        int pad = Math.round(8 * dp), ic = Math.round(28 * dp);
        CheckBox cb = new CheckBox(requireContext());
        cb.setText(etiqueta);
        cb.setChecked(Modos.notifLinea(requireContext(), codigo));
        cb.setCompoundDrawablePadding(pad);
        Tipografia.aplicar(cb);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = pad;
        cb.setLayoutParams(lp);
        int idIcon = getResources().getIdentifier(drawableNombre, "drawable", requireContext().getPackageName());
        if (idIcon != 0) {
            android.graphics.drawable.Drawable d =
                    androidx.core.content.ContextCompat.getDrawable(requireContext(), idIcon);
            if (d != null) { d.setBounds(0, 0, ic, ic); cb.setCompoundDrawables(d, null, null, null); }
        }
        cb.setOnCheckedChangeListener((b, v) -> {
            Modos.setNotifLinea(requireContext(), codigo, v);
            actualizarBotonMaestro(maestro);
        });
        if (codigo >= 1 && codigo <= 7) chkLineas[codigo] = cb;
        chkTodas.put(codigo, cb);
        cont.addView(cb);
    }

    private boolean algunaLineaActiva() {
        for (int c : chkTodas.keySet()) if (Modos.notifLinea(requireContext(), c)) return true;
        return false;
    }

    /** "Desactivar todas" si hay alguna activa; "Seleccionar líneas" si están todas apagadas. */
    private void actualizarBotonMaestro(android.widget.Button maestro) {
        if (maestro == null) return;
        maestro.setText(algunaLineaActiva()
                ? R.string.notif_lineas_desactivar : R.string.notif_lineas_seleccionar);
    }

    /** Cuenta 5 toques seguidos al logo para desbloquear el modo personalizado. */
    private void contarTap() {
        long now = System.currentTimeMillis();
        if (now - ultimoTap > 1500) taps = 0;
        ultimoTap = now;
        taps++;
        if (taps >= 5) {
            taps = 0;
            if (!Modos.personalizado(requireContext())) {
                Modos.setPersonalizado(requireContext(), true);
                Toast.makeText(requireContext(), R.string.modo_desbloqueado, Toast.LENGTH_SHORT).show();
                refrescar();
            }
        }
    }

    /** Activa un sub-modo si la frase coincide EXACTAMENTE (sin normalizar). */
    private void aplicarFrase(String f) {
        if (!Modos.personalizado(requireContext())) return;
        if (Modos.FRASE_CACHONDO.equals(f)) {
            Modos.setCachondo(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_PBS.equals(f)) {
            Modos.setPbs(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_ESTILO_CITI.equals(f)) {
            Modos.setEstiloCitiDisponible(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_INTERPRETACION_LOCAL.equals(f)) {
            Modos.setInterpretacionLocal(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_LECTURA_METROBUS.equals(f)) {
            Modos.desbloquearLecturaMetrobus(requireContext());
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_UNIDADES_PATIO.equals(f)) {
            Modos.setVerUnidadesPatio(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else if (Modos.FRASE_VOZ_XIMENA.equals(f)) {
            Modos.setVozXimenaDisponible(requireContext(), true);
            Toast.makeText(requireContext(), R.string.modo_frase_ok, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(requireContext(), R.string.modo_frase_no, Toast.LENGTH_SHORT).show();
        }
        refrescar();
    }

    private void refrescar() {
        boolean person = Modos.personalizado(requireContext());
        panel.setVisibility(person ? View.VISIBLE : View.GONE);
        if (!person) return;
        boolean cach = Modos.cachondo(requireContext());
        boolean pbs = Modos.pbs(requireContext());
        boolean vozXimenaDisp = Modos.vozXimenaDisponible(requireContext());
        // Cada switch aparece en cuanto su frase se desbloquea y SE QUEDA aunque se apague.
        swCachondo.setVisibility(Modos.cachondoDesbloqueado(requireContext()) ? View.VISIBLE : View.GONE);
        swCachondo.setChecked(cach);
        swPbs.setVisibility(Modos.pbsDesbloqueado(requireContext()) ? View.VISIBLE : View.GONE);
        swPbs.setChecked(pbs);
        boolean citiDisp = Modos.estiloCitiDisponible(requireContext());
        swEstiloCiti.setVisibility(citiDisp ? View.VISIBLE : View.GONE);
        swEstiloCiti.setChecked(Modos.estiloCiti(requireContext()));
        boolean patio = Modos.verUnidadesPatio(requireContext());
        swUnidadesPatio.setVisibility(Modos.patioDesbloqueado(requireContext()) ? View.VISIBLE : View.GONE);
        swUnidadesPatio.setChecked(patio);
        boolean interp = Modos.interpretacionLocal(requireContext());
        swInterpLocal.setVisibility(Modos.interpretacionLocalDesbloqueada(requireContext()) ? View.VISIBLE : View.GONE);
        swInterpLocal.setChecked(interp);
        View swLectura = getView() == null ? null : getView().findViewById(R.id.sw_lectura_local);
        View tvLectura = getView() == null ? null : getView().findViewById(R.id.tv_lectura_local);
        if (swLectura != null && tvLectura != null) {
            boolean desb = Modos.lecturaMetrobusDesbloqueada(requireContext());
            boolean on = ManifestacionesService.lecturaLocalActiva(requireContext());
            swLectura.setVisibility(desb ? View.VISIBLE : View.GONE);
            tvLectura.setVisibility(desb ? View.VISIBLE : View.GONE);
            ((SwitchMaterial) swLectura).setChecked(on);
            estadoLecturaLocal((TextView) tvLectura, on);
        }
        int visXimena = vozXimenaDisp ? View.VISIBLE : View.GONE;
        swVozXimenaMetrobus.setVisibility(visXimena);
        swVozXimenaMetrobus.setChecked(Modos.vozXimenaMetrobus(requireContext()));
        swVozXimenaMexibus.setVisibility(visXimena);
        swVozXimenaMexibus.setChecked(Modos.vozXimenaMexibus(requireContext()));
        swVozXimenaMexicable.setVisibility(visXimena);
        swVozXimenaMexicable.setChecked(Modos.vozXimenaMexicable(requireContext()));
        btnVerClaves.setVisibility(pbs ? View.VISIBLE : View.GONE);
    }

    /** Muestra claves.png (colocada en res/raw) en un diálogo con scroll. */
    private void verClaves() {
        int id = getResources().getIdentifier("claves", "raw", requireContext().getPackageName());
        if (id == 0) {
            Toast.makeText(requireContext(), R.string.modo_claves_no, Toast.LENGTH_LONG).show();
            return;
        }
        try (InputStream is = getResources().openRawResource(id)) {
            Bitmap bmp = BitmapFactory.decodeStream(is);
            ImageView iv = new ImageView(requireContext());
            iv.setAdjustViewBounds(true);
            iv.setImageBitmap(bmp);
            ScrollView sv = new ScrollView(requireContext());
            sv.addView(iv);
            new AlertDialog.Builder(requireContext())
                    .setView(sv)
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.modo_claves_no, Toast.LENGTH_LONG).show();
        }
    }

    /**
     * Inyector de PRUEBA: simula una afectación por sentido (línea, estación, sentido) para
     * validar el planificador sin esperar una afectación real. "Quitar" la borra.
     */
    /** Interruptor de la lectura local de la página de Metrobús (ManifestacionesService) en este
     *  teléfono, con su estado: si está trayendo la tabla o si está fallando. */
    private void configurarLecturaLocal(View v) {
        final SwitchMaterial sw = v.findViewById(R.id.sw_lectura_local);
        final TextView tv = v.findViewById(R.id.tv_lectura_local);
        if (sw == null || tv == null) return;
        sw.setChecked(ManifestacionesService.lecturaLocalActiva(requireContext()));
        estadoLecturaLocal(tv, sw.isChecked());
        // Click (no OnCheckedChange): refrescar() también hace setChecked y no debe reaplicarlo.
        sw.setOnClickListener(x -> {
            boolean on = sw.isChecked();
            ManifestacionesService.setLecturaLocalActiva(requireContext(), on);
            estadoLecturaLocal(tv, on);
        });
    }

    private void estadoLecturaLocal(TextView tv, boolean on) {
        if (!on) { tv.setText(R.string.lectura_local_off); return; }
        long ok = ManifestacionesService.ultimaLecturaOk, mal = ManifestacionesService.ultimaLecturaFallida;
        long ahora = System.currentTimeMillis();
        if (mal > ok) tv.setText(getString(R.string.lectura_local_falla, (int) ((ahora - mal) / 60000)));
        else if (ok > 0) tv.setText(getString(R.string.lectura_local_ok, (int) ((ahora - ok) / 60000)));
        else tv.setText(R.string.lectura_local_sin_datos);
    }

    private void configurarSimulador(View v) {
        final Spinner spL = v.findViewById(R.id.sp_sim_linea);
        final Spinner spE = v.findViewById(R.id.sp_sim_estacion);
        final Spinner spE2 = v.findViewById(R.id.sp_sim_estacion2);
        final Spinner spS = v.findViewById(R.id.sp_sim_sentido);
        final TextView tvEstado = v.findViewById(R.id.tv_sim_estado);
        final View btnQuitarSim = v.findViewById(R.id.btn_quitar_sim);
        // Metrobús (1..7) + Mexibús/Mexicable (troncal/ramal/Mexicable): el simulador es de prueba
        // (Modo personalizado), así que siempre incluye Mexibús aunque el toggle esté apagado. Se
        // OMITE el exprés (12X) de la lista: corre por la MISMA vía/estaciones que su troncal, y ahora
        // un bloqueo/simulación en el troncal ya afecta también al exprés (Manifestaciones.clave()),
        // así que tenerlos por separado aquí solo duplicaría la línea sin ningún efecto adicional.
        final List<Linea> lineas = new ArrayList<>(GtfsRepository.getLineas(requireContext()));
        for (Linea l : GtfsRepository.getMexibus(requireContext()))
            if (l.numero < 121 || l.numero > 129) lineas.add(l);

        // Mexibús/Mexicable: su nombre ya es autodescriptivo ("Mexibús L4", "Mexicable L2"), no se
        // antepone "Línea 104" (mismo criterio que LinesAdapter).
        List<String> nombresL = new ArrayList<>();
        for (Linea l : lineas) nombresL.add(l.numero < 100 ? "Línea " + l.numero : l.nombre);
        spL.setAdapter(adaptador(nombresL));

        spL.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View vv, int pos, long id) {
                Linea l = lineas.get(pos);
                List<String> est = new ArrayList<>();
                for (Estacion e : l.estaciones) est.add(e.nombre);
                spE.setAdapter(adaptador(est));
                spE2.setAdapter(adaptador(new ArrayList<>(est)));
                String t1 = l.estaciones.isEmpty() ? "" : l.estaciones.get(0).nombre;
                String t2 = l.estaciones.isEmpty() ? "" : l.estaciones.get(l.ultimaReal()).nombre;
                spS.setAdapter(adaptador(Arrays.asList("Ambos sentidos", "Hacia " + t1, "Hacia " + t2)));
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        v.findViewById(R.id.btn_simular).setOnClickListener(x -> {
            Object es = spE.getSelectedItem();
            if (es == null) return;
            Linea l = lineas.get(spL.getSelectedItemPosition());
            int sentido = spS.getSelectedItemPosition();
            String term = null;
            if (!l.estaciones.isEmpty()) {
                if (sentido == 1) term = Planificador.norm(l.estaciones.get(0).nombre);
                else if (sentido == 2) term = Planificador.norm(l.estaciones.get(l.ultimaReal()).nombre);
            }
            Manifestaciones.simular(l.numero, Planificador.norm(es.toString()), term);
            String direccion = term == null ? "Ambos sentidos" : spS.getSelectedItem().toString();
            simularYAvisar(l, es.toString(), "Afectación simulada", direccion,
                    "Afectación simulada: " + es + (term == null ? " (ambos)" : " → " + direccion),
                    tvEstado, btnQuitarSim);
        });
        v.findViewById(R.id.btn_sin_servicio).setOnClickListener(x -> {
            Linea l = lineas.get(spL.getSelectedItemPosition());
            int i1 = spE.getSelectedItemPosition(), i2 = spE2.getSelectedItemPosition();
            if (i1 < 0 || i2 < 0 || l.estaciones.isEmpty()) return;
            int lo = Math.min(i1, i2), hi = Math.max(i1, i2);
            for (int k = lo; k <= hi; k++)                       // todo el tramo fuera de servicio (ambos)
                Manifestaciones.simular(l.numero, Planificador.norm(l.estaciones.get(k).nombre), null);
            String lugar = l.estaciones.get(lo).nombre + " a " + l.estaciones.get(hi).nombre;
            simularYAvisar(l, lugar, "Sin servicio", "Ambos sentidos",
                    "Sin servicio: " + lugar, tvEstado, btnQuitarSim);
        });
        v.findViewById(R.id.btn_cortar).setOnClickListener(x -> {
            Linea l = lineas.get(spL.getSelectedItemPosition());
            int ep = spE.getSelectedItemPosition();
            if (ep < 0 || l.estaciones.isEmpty()) return;
            // Vecino del corte: hacia la 1ª terminal = ep-1; hacia la 2ª (o "ambos") = ep+1.
            int vecino = (spS.getSelectedItemPosition() == 1) ? ep - 1 : ep + 1;
            if (vecino < 0 || vecino >= l.estaciones.size()) {
                Toast.makeText(requireContext(), getString(R.string.sim_sin_vecina), Toast.LENGTH_SHORT).show();
                return;
            }
            Estacion a = l.estaciones.get(ep), b = l.estaciones.get(vecino);
            Manifestaciones.cortar(l.numero, Planificador.norm(a.nombre), Planificador.norm(b.nombre));
            String lugar = a.nombre + " y " + b.nombre;
            simularYAvisar(l, lugar, "Corte de vía (prueba)", "Ambos sentidos",
                    "L" + l.numero + " cortada entre " + lugar, tvEstado, btnQuitarSim);
        });
        v.findViewById(R.id.btn_quitar_sim).setOnClickListener(x -> {
            Manifestaciones.limpiarSimulado();
            actualizarEstadoSim(tvEstado, btnQuitarSim);
            Toast.makeText(requireContext(), getString(R.string.sim_quitada), Toast.LENGTH_SHORT).show();
        });
        actualizarEstadoSim(tvEstado, btnQuitarSim);   // estado inicial (por si ya había una simulación activa)
    }

    /**
     * Lógica COMÚN a los 3 botones que inyectan una simulación: dispara la MISMA notificación (local)
     * que produciría una afectación real (para probar el flujo completo, no solo el bloqueo de ruteo),
     * muestra el Toast de confirmación y refresca el estado "consciente" del panel (botón Quitar /
     * texto de estado). Evita repetir esta secuencia en cada botón.
     */
    private void simularYAvisar(Linea l, String lugar, String estado, String direccion,
                                 String toast, TextView tvEstado, View btnQuitarSim) {
        Manifestaciones.Afectacion a = new Manifestaciones.Afectacion(
                l.numero < 100 ? "Línea " + l.numero : l.nombre, l.numero, lugar, estado, direccion, "", false);
        ManifestacionesService.emitirAvisoPrueba(requireContext(), a);
        Toast.makeText(requireContext(), toast, Toast.LENGTH_LONG).show();
        actualizarEstadoSim(tvEstado, btnQuitarSim);
    }

    /** Refleja si hay una simulación/corte activo: habilita "Quitar" solo si hay algo que quitar y
     *  muestra un texto de estado, en vez de dejar los botones ciegos al estado real. */
    private void actualizarEstadoSim(TextView tvEstado, View btnQuitarSim) {
        boolean activo = Manifestaciones.haySimulado();
        btnQuitarSim.setEnabled(activo);
        if (tvEstado != null) {
            tvEstado.setText(activo
                    ? getString(R.string.sim_activa)
                    : getString(R.string.sim_inactiva));
        }
    }

    private ArrayAdapter<String> adaptador(List<String> items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    /**
     * Cambio de tipo de usuario y movilidad reducida desde Configuración. Pensado para quien
     * eligió mal en el mini-formulario de inicio. Reajusta la suscripción de avisos de elevadores.
     */
    private void editarPerfil() {
        View v = getLayoutInflater().inflate(R.layout.dialog_perfil, null, false);
        RadioGroup rg = v.findViewById(R.id.rg_tipo);
        RadioGroup rgGen = v.findViewById(R.id.rg_genero);
        CheckBox cb = v.findViewById(R.id.cb_movilidad);
        // Preselecciona el perfil actual.
        ((RadioButton) v.findViewById(
                Perfil.tipo(requireContext()) == Perfil.AFICIONADO ? R.id.rb_aficionado : R.id.rb_normal))
                .setChecked(true);
        ((RadioButton) v.findViewById(
                Perfil.genero(requireContext()) == Perfil.MUJER ? R.id.rb_mujer : R.id.rb_hombre))
                .setChecked(true);
        cb.setChecked(Perfil.movilidadReducida(requireContext()));

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.perfil_titulo)
                .setView(v)
                .setPositiveButton(R.string.perfil_continuar, (d, w) -> {
                    int tipo = rg.getCheckedRadioButtonId() == R.id.rb_aficionado
                            ? Perfil.AFICIONADO : Perfil.NORMAL;
                    int genero = rgGen.getCheckedRadioButtonId() == R.id.rb_mujer
                            ? Perfil.MUJER : Perfil.HOMBRE;
                    boolean movilidad = cb.isChecked();
                    Perfil.guardar(requireContext(), tipo, movilidad, genero);
                    // Los avisos de elevadores solo aplican con movilidad reducida.
                    com.google.firebase.messaging.FirebaseMessaging fm =
                            com.google.firebase.messaging.FirebaseMessaging.getInstance();
                    if (movilidad) fm.subscribeToTopic("elevadores");
                    else fm.unsubscribeFromTopic("elevadores");
                    Toast.makeText(requireContext(), R.string.perfil_guardado, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    /**
     * Reporte de un problema DE LA APP (mala información, proceso incompleto, sugerencia…), a
     * diferencia del reporte de irregularidad del SERVICIO (pestaña "Reportar"). Ver ReporteApp.
     */
    private void mostrarReporteApp() {
        View v = getLayoutInflater().inflate(R.layout.dialog_reporte_app, null, false);
        Spinner spCat = v.findViewById(R.id.sp_reporte_app_categoria);
        EditText inDesc = v.findViewById(R.id.in_reporte_app_desc);
        txtImagenReporteApp = v.findViewById(R.id.txt_reporte_app_imagen);
        imagenReporteApp = null;

        spCat.setAdapter(adaptador(Arrays.asList(
                getString(R.string.reporte_app_categoria_mala_info),
                getString(R.string.reporte_app_categoria_incompleto),
                getString(R.string.reporte_app_categoria_otro))));

        v.findViewById(R.id.btn_reporte_app_imagen).setOnClickListener(x -> {
            try {
                elegirImagenReporteApp.launch("image/*");
            } catch (Exception e) {
                Toast.makeText(requireContext(), R.string.panel_admin_sin_lector, Toast.LENGTH_LONG).show();
            }
        });

        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.reporte_app_titulo)
                .setView(v)
                .setPositiveButton(R.string.reporte_app_enviar, (d, w) ->
                        ReporteApp.enviar(requireContext(), (String) spCat.getSelectedItem(),
                                spCat.getSelectedItemPosition(), inDesc.getText().toString(), imagenReporteApp))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void fijarImagenReporteApp(Uri uri) {
        imagenReporteApp = uri;
        if (txtImagenReporteApp == null) return;
        String nombre = uri.getLastPathSegment();
        txtImagenReporteApp.setText(getString(R.string.reporte_app_imagen_adjunta, nombre != null ? nombre : "1"));
        txtImagenReporteApp.setVisibility(View.VISIBLE);
    }

    /** Menú de descarga de audios offline: elige línea (o borra todo). */
    private void menuAudios() {
        final java.util.List<Integer> cod = new java.util.ArrayList<>();
        final java.util.List<String> nom = new java.util.ArrayList<>();
        final java.util.List<Integer> todas = new java.util.ArrayList<>();
        for (int i = 1; i <= 7; i++) { cod.add(i); nom.add("Metrobús L" + i); todas.add(i); }
        if (Modos.mostrarMexibus(requireContext()) || Modos.mostrarMexicable(requireContext())) {
            for (Linea l : GtfsRepository.getMexibus(requireContext())) {
                boolean esMxc = Sistemas.sistemaDe(l.numero) == Sistemas.MEXICABLE;
                if (esMxc ? !Modos.mostrarMexicable(requireContext()) : !Modos.mostrarMexibus(requireContext())) continue;
                boolean esMxbOrdinarioORamal = (l.numero >= 101 && l.numero <= 104) || (l.numero >= 111 && l.numero <= 113);
                if (!esMxc && !esMxbOrdinarioORamal) continue;
                cod.add(l.numero);
                nom.add((esMxc ? "Mexicable L" : "Mexibús L") + Planificador.etiquetaLineaCortaPub(l.numero));
                todas.add(l.numero);
            }
        }
        // Opciones extra al inicio (descargar todas) y al final (borrar).
        cod.add(0, -2); nom.add(0, getString(R.string.audios_todas));
        cod.add(-3);    nom.add(getString(R.string.audios_exportar));
        cod.add(-4);    nom.add(getString(R.string.audios_importar));
        cod.add(-1);    nom.add(getString(R.string.audios_borrar));
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.audios_titulo)
                .setItems(nom.toArray(new String[0]), (d, w) -> {
                    int c = cod.get(w);
                    if (c == -1) {
                        int n = DescargaVoz.borrarTodo(requireContext());
                        android.widget.Toast.makeText(requireContext(),
                                getString(R.string.audios_borrados, n), android.widget.Toast.LENGTH_SHORT).show();
                    } else if (c == -2) {
                        preguntarVozYDescargar(todas, getString(R.string.audios_todas));
                    } else if (c == -3) {
                        try { exportarAudiosZip.launch("GeoMB_audios_voz.zip"); }
                        catch (android.content.ActivityNotFoundException e) { avisoSinSelector(); }
                    } else if (c == -4) {
                        try { importarAudiosZip.launch(new String[]{"application/zip", "application/x-zip-compressed", "application/octet-stream"}); }
                        catch (android.content.ActivityNotFoundException e) { avisoSinSelector(); }
                    } else {
                        preguntarVozYDescargar(java.util.Collections.singletonList(c), nom.get(w));
                    }
                }).show();
    }

    private void avisoSinSelector() {
        android.widget.Toast.makeText(requireContext(), R.string.audios_zip_error, android.widget.Toast.LENGTH_SHORT).show();
    }

    /** Escribe la caché de voz completa (voz/<voz>/...) en el .zip elegido, en segundo plano. */
    private void exportarAudios(Uri uri) {
        final Context app = requireContext().getApplicationContext();
        android.widget.Toast.makeText(app, R.string.audios_zip_trabajando, android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            try (java.io.OutputStream out = app.getContentResolver().openOutputStream(uri, "w")) {
                if (out == null) throw new java.io.IOException("sin flujo");
                msg = app.getString(R.string.audios_exportados, VozZip.exportar(app, out));
            } catch (Throwable t) {
                android.util.Log.w("GeoMB", "exportar audios", t);
                msg = app.getString(R.string.audios_zip_error);
            }
            final String m = msg;
            handler.post(() -> android.widget.Toast.makeText(app, m, android.widget.Toast.LENGTH_LONG).show());
        }, "exportar-voz").start();
    }

    /** Copia a la caché los .mp3 del .zip elegido que respeten la jerarquía voz/<voz>/...; desde
     *  ahí RecorridoService los usa sin pedirlos al servidor. */
    private void importarAudios(Uri uri) {
        final Context app = requireContext().getApplicationContext();
        android.widget.Toast.makeText(app, R.string.audios_zip_trabajando, android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            try (java.io.InputStream in = app.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new java.io.IOException("sin flujo");
                VozZip.Resultado r = VozZip.importar(app, in);
                msg = r.importados == 0 ? app.getString(R.string.audios_importados_ninguno)
                        : app.getString(R.string.audios_importados, r.importados, r.omitidos);
            } catch (Throwable t) {
                android.util.Log.w("GeoMB", "importar audios", t);
                msg = app.getString(R.string.audios_zip_error);
            }
            final String m = msg;
            handler.post(() -> android.widget.Toast.makeText(app, m, android.widget.Toast.LENGTH_LONG).show());
        }, "importar-voz").start();
    }

    /** Si ALGUNA de estas líneas tiene Ximena activa en su sistema (ver Modos.vozXimenaPermitida()),
     *  pregunta qué voz descargar antes de arrancar; si NINGUNA la tiene, descarga "Mia" directo sin
     *  preguntar nada (comportamiento de siempre para quien no activó el modo experimental). Si se
     *  elige Ximena con líneas de VARIOS sistemas (p. ej. "descargar todas"), cada línea respeta su
     *  propio switch (ver DescargaVoz.vozReal()): la que sí lo tenga activo usa Ximena, la que
     *  no, cae a Mia sola -- nunca Ximena (de pago) en un sistema que no la activó. */
    private void preguntarVozYDescargar(java.util.List<Integer> lineas, String nombre) {
        boolean algunaConXimena = false;
        for (int ln : lineas) if (Modos.vozXimenaPermitida(requireContext(), ln)) { algunaConXimena = true; break; }
        if (!algunaConXimena) {
            descargarAudios(lineas, nombre, "Mia");
            return;
        }
        new androidx.appcompat.app.AlertDialog.Builder(requireContext())
                .setTitle(R.string.audios_elegir_voz_titulo)
                .setItems(new String[]{"Mia", "Ximena"}, (d, w) ->
                        descargarAudios(lineas, nombre, w == 1 ? "Ximena" : "Mia"))
                .show();
    }

    /**
     * Descarga los audios de una o varias líneas mostrando el progreso. La descarga corre en
     * {@link DescargaVozService} (primer plano, con notificación de progreso) para que "descargar
     * todas las líneas" (cientos de peticiones, varios minutos) no se corte si la app pasa a
     * segundo plano. La "carta" solo REFLEJA el avance mientras está visible: cerrarla (o que la
     * app se vaya a segundo plano) no cancela nada, solo deja de actualizarse; el progreso real
     * se sigue viendo en la notificación hasta terminar.
     *
     * NO se precalcula aquí el total de textos (DescargaVoz.textosLinea() de TODAS las líneas):
     * eso recorre estaciones de todas las líneas cruzándolas entre sí para las correspondencias
     * (Locuciones.basesCorresp()), cientos de comparaciones para "descargar todas", y hacerlo en el
     * hilo principal antes de mostrar la carta bloqueaba la UI el tiempo suficiente para que Android
     * la reportara como "no responde" y la cerrara -- exactamente el mismo cálculo YA lo hace
     * DescargaVozService en su hilo de 2º plano; aquí solo se refleja cuando llegue el primer avance().
     */
    private void descargarAudios(java.util.List<Integer> lineas, String nombre, String voz) {
        if (DescargaVozService.corriendo) {
            Toast.makeText(requireContext(), R.string.audios_en_curso, Toast.LENGTH_SHORT).show();
            return;
        }
        float dp = getResources().getDisplayMetrics().density;
        final TextView tv = new TextView(requireContext());
        int p = Math.round(22 * dp);
        tv.setPadding(p, p, p, p);
        tv.setText(R.string.audios_preparando);
        final AlertDialog dlg = new AlertDialog.Builder(requireContext())
                .setTitle(nombre).setView(tv)
                .setNegativeButton(android.R.string.cancel, (d, w) -> DescargaVozService.cancelar(requireContext()))
                .create();
        dlg.setOnDismissListener(d -> DescargaVozService.setEscucha(null));   // deja de actualizar la carta; la descarga sigue
        dlgDescargaAudios = dlg;
        dlg.show();
        DescargaVozService.setEscucha(new DescargaVozService.Escucha() {
            @Override public void avance(int h, int t) {
                if (isAdded() && dlg.isShowing()) tv.setText(getString(R.string.audios_descargando, h, t));
            }
            @Override public void fin(int ok, int t) {
                if (dlg.isShowing()) dlg.dismiss();
                if (isAdded()) Toast.makeText(requireContext(), ok < t
                        ? getString(R.string.audios_listo_parcial, ok, t, t - ok)
                        : getString(R.string.audios_listo, ok), ok < t ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
            }
            @Override public void error(String msg) {
                if (dlg.isShowing()) dlg.dismiss();
                if (isAdded()) Toast.makeText(requireContext(), msg, Toast.LENGTH_LONG).show();
            }
        });
        DescargaVozService.iniciar(requireContext(), lineas, nombre, voz);
    }

    /** Un enlace de una cuenta: red social o página web. */
    private static final class Enlace {
        final int nombreRed; final String url;
        Enlace(int nombreRed, String url) { this.nombreRed = nombreRed; this.url = url; }
    }

    private static Enlace web(String url) { return new Enlace(R.string.red_web, url); }
    private static Enlace fb(String pagina) { return new Enlace(R.string.red_facebook, "https://www.facebook.com/" + pagina); }
    private static Enlace x(String usuario) { return new Enlace(R.string.red_x, "https://x.com/" + usuario); }
    private static Enlace ig(String usuario) { return new Enlace(R.string.red_instagram, "https://www.instagram.com/" + usuario); }
    private static Enlace tiktok(String usuario) { return new Enlace(R.string.red_tiktok, "https://www.tiktok.com/@" + usuario); }
    private static Enlace youtube(String canal) { return new Enlace(R.string.red_youtube, "https://www.youtube.com/" + canal); }
    private static Enlace linkedin(String empresa) { return new Enlace(R.string.red_linkedin, "https://www.linkedin.com/company/" + empresa); }

    /**
     * Una cuenta con su logo (0 = sin logo: se dibujan las iniciales). Con un solo enlace de Instagram la
     * fila entera lo abre y debajo del nombre va @usuario (colaboradores); con varios enlaces (cuentas
     * oficiales) va una descripción y una fila de botones, uno por red. Sin enlaces no se muestra.
     */
    private static final class Cuenta {
        final String nombre, subtitulo, iniciales; final int logo; final Enlace[] enlaces;
        /** Se muestra aunque no tenga enlaces (empresas operadoras: el nombre y sus líneas ya informan). */
        boolean fija;
        Cuenta(String nombre, String subtitulo, int logo, String iniciales, Enlace... enlaces) {
            this.nombre = nombre; this.subtitulo = subtitulo; this.logo = logo; this.iniciales = iniciales;
            this.enlaces = enlaces;
        }
        static Cuenta instagram(String nombre, String usuario, int logo, String iniciales) {
            return new Cuenta(nombre, "@" + usuario, logo, iniciales, ig(usuario));
        }
    }

    private void armarLinks(View raiz) {
        android.widget.LinearLayout lista = raiz.findViewById(R.id.lista_links);
        android.widget.LinearLayout oficial = raiz.findViewById(R.id.lista_links_oficial);
        if (lista == null || oficial == null) return;
        lista.removeAllViews(); oficial.removeAllViews();
        seccionLinks(lista, getString(R.string.links_colaboradores), new Cuenta[]{
                Cuenta.instagram("Augusto Neri · ABT", "augusto_byt", R.drawable.abt_logo, null),
                Cuenta.instagram("TranspoArte", "transpoarte", R.drawable.transpoarte_logo, null),
                Cuenta.instagram("RingoCat", "ringocatgd", R.drawable.ringocat_logo, null),
                Cuenta.instagram("Aldo Yoshioping", "dragonyoshiopingnm_22.casike", R.drawable.aldo_logo, null),
                Cuenta.instagram("Dante Sifuentes", "dante_sg_4", 0, "DS")});
        seccionLinks(lista, getString(R.string.links_siguenos), new Cuenta[]{
                Cuenta.instagram("GeoMB", "geomb_oficial", R.drawable.logo_geomb, null)});
        // Solo enlaces publicados en el sitio oficial de cada quien (o ya confirmados): las cuentas falsas
        // que imitan a Semovi/Mexibús existen. Las operadoras sin enlaces confirmados no se muestran.
        seccionLinks(oficial, getString(R.string.links_oficial), new Cuenta[]{
                new Cuenta("SEMOVI CDMX", getString(R.string.links_desc_semovi), R.drawable.avatar_semovi_cdmx, null,
                        web("https://www.semovi.cdmx.gob.mx/"), fb("LaSEMOVI"), x("LaSEMOVI"), ig("semovicdmx")),
                new Cuenta("SEMOV Edomex", getString(R.string.links_desc_semov), R.drawable.avatar_semov_edomex, null,
                        web("https://smovilidad.edomex.gob.mx/"), fb("SEMOV.Edomex"), x("SEMOV_Edomex"),
                        ig("semov.edomex"), tiktok("movilidadedomex")),
                new Cuenta("Metrobús CDMX", getString(R.string.links_desc_metrobus), R.drawable.avatar_metrobus, null,
                        web("https://www.metrobus.cdmx.gob.mx/"), fb("MetrobusCDMX"), x("MetrobusCDMX"), ig("metrobusdela_cdmx")),
                new Cuenta("Mexibús Informa", getString(R.string.links_desc_mexibus), R.drawable.logo_mexibus_nuevo, null,
                        x("MexibusInforma"))});
        seccionLinks(oficial, getString(R.string.links_operadoras), new Cuenta[]{
                new Cuenta("Transmasivo", getString(R.string.links_desc_linea, "1"), R.drawable.avatar_transmasivo, null,
                        web("https://transmasivo.com.mx/"), fb("MexibusL1"), x("Transmasivo_Mex"), ig("mexibus_l1"),
                        linkedin("transmasivomexibus")),
                new Cuenta("Transcomunicador", getString(R.string.links_desc_linea, "2"), R.drawable.avatar_transcomunicador, null,
                        web("https://www.transcomunicador.com.mx/"), fb("profile.php?id=100064553537358"),
                        x("mexibusl2"), ig("mexibuslinea2")),
                new Cuenta("Transfed", getString(R.string.links_desc_linea, "3"), R.drawable.avatar_transfed, null,
                        web("https://mexibusiii.mx/"), fb("Mexibus3"), x("Mexibuslll"), ig("mexibusiii"),
                        youtube("channel/UCOc3cxbfQXoBaBaUIiiwmtA")),
                new Cuenta("MexiBus 4", getString(R.string.links_desc_linea, "4"), R.drawable.avatar_mx4, null,
                        x("MexiBus_4")),
                new Cuenta("Mexicable", getString(R.string.links_desc_mxc), 0, "MXC", web("https://www.mexicable.com/"))});
        // Directorio de empresas operadoras que publica Metrobús (convocatoria de conductores). Ninguna de estas
        // empresas publica redes en su sitio, salvo MIV, que enlaza las de su grupo (Mobility ADO). Logos tal cual
        // vienen en el directorio o en el sitio de la empresa, en positivo.
        seccionLinks(oficial, getString(R.string.links_operadoras_mb), getString(R.string.links_operadoras_mb_nota), new Cuenta[]{
                empresaMb("CISA", "Corredor Insurgentes, S.A. de C.V.", "L1", R.drawable.emp_cisa),
                empresaMb("Vanguardia y Cambio", "Vanguardia y Cambio, S.A. de C.V.", "L1", R.drawable.emp_vycsa),
                empresaMb("RECSA", "Corredor Insurgentes Sur Rey Cuauhtémoc, S.A. de C.V.", "L1", R.drawable.emp_recsa),
                empresaMb("RTP", "Red de Transporte de Pasajeros de la CDMX", "L1 · L2 · L5", R.drawable.emp_rtp),
                empresaMb("CE4-17M", "Corredor Eje 4-17M, S.A. de C.V.", "L2 · L6", R.drawable.emp_ce417m,
                        web("https://ce4-17m.com.mx/")),
                empresaMb("COPSA", "Corredor Oriente Poniente, S.A. de C.V.", "L2", R.drawable.emp_copsa),
                empresaMb("CTT", "Corredor Tepalcates-Tacubaya, S.A. de C.V.", "L2", R.drawable.emp_ctt),
                empresaMb("Transportes SAJJ", "Transportes SAJJ, S.A. de C.V.", "L2", R.drawable.emp_tsajj),
                new Cuenta("MIV", getString(R.string.links_desc_grupo, "Movilidad Integral de Vanguardia, S.A.P.I. de C.V.\n"
                        + getString(R.string.links_desc_mb, "L3"), "Mobility ADO"), R.drawable.emp_miv, null,
                        web("https://mobilityado.com/"), fb("mobilityado"), x("mobilityado"), ig("mobilityado"),
                        youtube("channel/UCSuZK9RLbXOl9b1XCafojkg")),
                empresaMb("CCA", "Conexión Centro Aeropuerto, S.A. de C.V.", "L4", R.drawable.emp_cca),
                empresaMb("COPATTSA", "Corredor Pantitlán Tepito Toreo, S.A. de C.V.", "L4", R.drawable.emp_copattsa),
                empresaMb("CITEMSA", "Corredor Integral de Transporte Eduardo Molina, S.A. de C.V.", "L5", R.drawable.emp_citemsa,
                        web("https://citemsa.com.mx/")),
                empresaMb("CORENSA", "Corredor Eje 3 Oriente Norte-Sur", "L5", R.drawable.emp_corensa),
                empresaMb("CURVIX", "Curva Villa Ixtacala, S.A.", "L6", R.drawable.emp_curvix, ig("curvix_mb")),
                empresaMb("CARSA", "Corredor Antenas-Rosario, S.A. de C.V.", "L6", R.drawable.emp_carsa),
                empresaMb("Skybus", "Skybus Reforma, S.A. de C.V.", "L7", R.drawable.emp_skybus),
                empresaMb("OL7", "Operadora Línea 7", "L7", R.drawable.emp_ol7)});
    }

    /** Empresa operadora de Metrobús: razón social y líneas; se lista aunque no publique redes. */
    private Cuenta empresaMb(String nombre, String razonSocial, String lineas, int logo, Enlace... enlaces) {
        Cuenta k = new Cuenta(nombre, razonSocial + "\n" + getString(R.string.links_desc_mb, lineas), logo,
                logo == 0 ? nombre : null, enlaces);
        k.fija = true;
        return k;
    }

    private void seccionLinks(android.widget.LinearLayout destino, String titulo, Cuenta[] todas) {
        seccionLinks(destino, titulo, null, todas);
    }

    private void seccionLinks(android.widget.LinearLayout destino, String titulo, String nota, Cuenta[] todas) {
        java.util.List<Cuenta> cuentas = new java.util.ArrayList<>();
        for (Cuenta k : todas) if (k.enlaces.length > 0 || k.fija) cuentas.add(k);
        if (cuentas.isEmpty()) return;
        Context c = requireContext();
        float dp = getResources().getDisplayMetrics().density;
        int cPrim = com.google.android.material.color.MaterialColors.getColor(destino, androidx.appcompat.R.attr.colorPrimary);
        int cTexto = com.google.android.material.color.MaterialColors.getColor(destino, com.google.android.material.R.attr.colorOnSurface);
        int cSub = com.google.android.material.color.MaterialColors.getColor(destino, com.google.android.material.R.attr.colorOnSurfaceVariant);
        int cFondoIni = com.google.android.material.color.MaterialColors.getColor(destino, com.google.android.material.R.attr.colorPrimaryContainer);
        int cTextoIni = com.google.android.material.color.MaterialColors.getColor(destino, com.google.android.material.R.attr.colorOnPrimaryContainer);
        int cBorde = com.google.android.material.color.MaterialColors.getColor(destino, com.google.android.material.R.attr.colorOutline);

        TextView t = new TextView(c);
        t.setText(titulo); t.setTextColor(cPrim); t.setTextSize(14); t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        t.setPadding((int) (4 * dp), (int) (12 * dp), 0, (int) (4 * dp));
        destino.addView(t);
        if (nota != null) {
            TextView tn = new TextView(c);
            tn.setText(nota); tn.setTextColor(cSub); tn.setTextSize(12);
            tn.setPadding((int) (4 * dp), 0, (int) (4 * dp), (int) (6 * dp));
            destino.addView(tn);
        }

        android.util.TypedValue tv = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        for (Cuenta k : cuentas) {
            boolean soloInstagram = k.enlaces.length == 1 && k.enlaces[0].nombreRed == R.string.red_instagram;
            android.widget.LinearLayout fila = new android.widget.LinearLayout(c);
            fila.setOrientation(android.widget.LinearLayout.HORIZONTAL);
            fila.setGravity(soloInstagram ? android.view.Gravity.CENTER_VERTICAL : android.view.Gravity.TOP);
            fila.setMinimumHeight((int) (60 * dp));
            fila.setPadding((int) (4 * dp), (int) (6 * dp), (int) (8 * dp), (int) (6 * dp));

            int lado = (int) (48 * dp);
            android.widget.LinearLayout.LayoutParams lpLogo = new android.widget.LinearLayout.LayoutParams(lado, lado);
            if (k.logo != 0) {
                ImageView iv = new ImageView(c);
                iv.setImageResource(k.logo); iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                // El logo de GeoMB es blanco puro: se tiñe con el color del tema para que se vea en modo claro.
                if (k.logo == R.drawable.logo_geomb) iv.setColorFilter(cPrim, android.graphics.PorterDuff.Mode.SRC_IN);
                // Logos de empresas: sin fondo y en positivo. En modo oscuro llevan una placa clara para que su
                // texto oscuro se lea (no se invierten los colores de la marca).
                if (k.fija && (getResources().getConfiguration().uiMode
                        & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES) {
                    android.graphics.drawable.GradientDrawable placa = new android.graphics.drawable.GradientDrawable();
                    placa.setColor(0xFFF4F4F4); placa.setCornerRadius(8 * dp);
                    iv.setBackground(placa);
                    int pad = (int) (3 * dp); iv.setPadding(pad, pad, pad, pad);
                }
                iv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                fila.addView(iv, lpLogo);
            } else {
                TextView ini = new TextView(c);
                ini.setText(k.iniciales); ini.setGravity(android.view.Gravity.CENTER);
                ini.setTextColor(cTextoIni); ini.setTextSize(17); ini.setTypeface(ini.getTypeface(), android.graphics.Typeface.BOLD);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
                g.setShape(android.graphics.drawable.GradientDrawable.OVAL); g.setColor(cFondoIni);
                ini.setBackground(g);
                ini.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                fila.addView(ini, lpLogo);
            }

            android.widget.LinearLayout textos = new android.widget.LinearLayout(c);
            textos.setOrientation(android.widget.LinearLayout.VERTICAL);
            android.widget.LinearLayout.LayoutParams lpT = new android.widget.LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lpT.setMarginStart((int) (14 * dp)); lpT.setMarginEnd((int) (8 * dp));
            TextView n = new TextView(c);
            n.setText(k.nombre); n.setTextColor(cTexto); n.setTextSize(16); n.setTypeface(n.getTypeface(), android.graphics.Typeface.BOLD);
            TextView u = new TextView(c);
            u.setText(k.subtitulo); u.setTextColor(cSub); u.setTextSize(13);
            if (soloInstagram) { u.setSingleLine(true); u.setEllipsize(android.text.TextUtils.TruncateAt.END); }
            textos.addView(n); textos.addView(u);
            fila.addView(textos, lpT);

            if (soloInstagram) {
                fila.setBackgroundResource(tv.resourceId);
                fila.setContentDescription(getString(R.string.links_abrir, k.nombre));
                ImageView ig = new ImageView(c);
                ig.setImageResource(R.drawable.ic_instagram); ig.setColorFilter(cPrim);
                ig.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                android.widget.LinearLayout.LayoutParams lpIg = new android.widget.LinearLayout.LayoutParams((int) (24 * dp), (int) (24 * dp));
                fila.addView(ig, lpIg);
                abrirAlTocar(fila, k.enlaces[0].url);
            } else {
                // Botones por red, en renglones que se acomodan solos al ancho (FlexboxLayout no está en el
                // proyecto: se reparten en filas de 3 para que quepan en pantallas angostas).
                android.widget.LinearLayout renglon = null;
                for (int e = 0; e < k.enlaces.length; e++) {
                    if (e % 3 == 0) {
                        renglon = new android.widget.LinearLayout(c);
                        renglon.setOrientation(android.widget.LinearLayout.HORIZONTAL);
                        android.widget.LinearLayout.LayoutParams lpR = new android.widget.LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                        lpR.topMargin = (int) (6 * dp);
                        textos.addView(renglon, lpR);
                    }
                    Enlace en = k.enlaces[e];
                    String red = getString(en.nombreRed);
                    TextView chip = new TextView(c);
                    chip.setText(red); chip.setTextColor(cPrim); chip.setTextSize(13);
                    chip.setTypeface(chip.getTypeface(), android.graphics.Typeface.BOLD);
                    chip.setGravity(android.view.Gravity.CENTER);
                    chip.setMinHeight((int) (36 * dp));
                    chip.setPadding((int) (12 * dp), 0, (int) (12 * dp), 0);
                    android.graphics.drawable.GradientDrawable borde = new android.graphics.drawable.GradientDrawable();
                    borde.setCornerRadius(18 * dp); borde.setStroke((int) Math.max(1, dp), cBorde);
                    chip.setBackground(new android.graphics.drawable.RippleDrawable(
                            android.content.res.ColorStateList.valueOf((cPrim & 0x00FFFFFF) | 0x33000000), borde, borde));
                    chip.setContentDescription(getString(R.string.links_abrir_en, k.nombre, red));
                    abrirAlTocar(chip, en.url);
                    android.widget.LinearLayout.LayoutParams lpC = new android.widget.LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lpC.setMarginEnd((int) (8 * dp));
                    renglon.addView(chip, lpC);
                }
            }
            destino.addView(fila, new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void abrirAlTocar(View v, String url) {
        if (v == null) return;
        v.setOnClickListener(x -> {
            try {
                startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
            } catch (android.content.ActivityNotFoundException ignore) {}
        });
    }


    /** Reproductor de prueba vigente (referencia fuerte: si no, el recolector puede cortarlo). */
    private android.media.MediaPlayer mpPrueba;

    /** Un audio de prueba: el jingle (archivo null) o un mp3 de voz; 'luego' corre al terminar. */
    private void reproducirPrueba(float ganancia, java.io.File archivo, Runnable luego) {
        try {
            if (mpPrueba != null) { try { mpPrueba.release(); } catch (Exception ignore) {} }
            android.media.MediaPlayer mp = new android.media.MediaPlayer();
            mpPrueba = mp;
            if (archivo != null) mp.setDataSource(archivo.getAbsolutePath());
            else try (android.content.res.AssetFileDescriptor fd = getResources().openRawResourceFd(R.raw.tururu_mb)) {
                mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            }
            mp.setVolume(ganancia, ganancia);
            mp.setOnCompletionListener(m -> {
                m.release();
                if (mpPrueba == m) mpPrueba = null;
                if (luego != null) luego.run();
            });
            mp.setOnErrorListener((m, a, b) -> { m.release(); if (mpPrueba == m) mpPrueba = null; return true; });
            mp.prepare();
            mp.start();
        } catch (Exception ignore) {}
    }
}
