package com.memegrados.GeoMB;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;

import com.google.android.gms.location.LocationServices;
import com.google.android.gms.maps.model.LatLng;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Reporte de irregularidad con formulario DINÁMICO por tipo:
 *   - Unidad y personal / Personal ajeno -> económico, nombre del personal, cargo.
 *   - Estación -> estación (se ubica como en el mapa).
 * Requiere login + verificación KYC (el nombre del reportante sale de la sesión). Evidencia en vivo
 * obligatoria; línea deducida por cercanía; teléfono opcional.
 */
// ============================================================
// CLASE    : ReporteFragment   (extends Fragment)
// PROYECTO : GeoMB
// ============================================================
//
// DESCRIPCIÓN:
//
// Formulario para REPORTAR una irregularidad (ubicándola como en el mapa,
// estación → estación). Requiere login + verificación KYC (el nombre del
// reportante sale de la sesión). Evidencia en vivo obligatoria; la línea se
// deduce por cercanía; teléfono opcional.
// ============================================================
public class ReporteFragment extends Fragment {

    private static final float RADIO_UNIDADES_M = 500f;

    private Spinner spTipo, spCargo, spMotivo, spLineaRep, spSentidoRep;
    private EditText inEco, inEstacion, inDesc, inInvolucrado, inTel, inPlaca;
    private com.google.android.material.button.MaterialButton btnCuando;
    /** Líneas del selector (0 = sin especificar): Metrobús, Mexibús (troncales y ramales) y Mexicable. */
    private final java.util.List<Integer> codigosLinea = new java.util.ArrayList<>();
    /** Terminales del selector de sentido (índice 0 = sin especificar → null). */
    private final java.util.List<String> sentidos = new java.util.ArrayList<>();
    /** Hora del hecho (por defecto, cuando se abrió el formulario; editable). */
    private long momentoHecho;
    private TextView txtFoto, txtVerificado;
    private View grpUnidad, grpPersonal, grpEstacion;
    private View btnPanelAdmin;
    private Uri evidenciaUri, capturaPendiente;
    private String modoPendiente;
    private LatLng posReporte;
    private int lineaReporte = 0;
    private final long abiertoEn = System.currentTimeMillis();
    {
        momentoHecho = abiertoEn;
    }

    private int intentosVerif = 0;
    private final Handler hVerif = new Handler(Looper.getMainLooper());

    private final ActivityResultLauncher<Uri> tomarFoto =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), ok -> {
                if (Boolean.TRUE.equals(ok) && capturaPendiente != null) fijarEvidencia(capturaPendiente);
            });
    private final ActivityResultLauncher<Uri> grabarVideo =
            registerForActivityResult(new ActivityResultContracts.CaptureVideo(), ok -> {
                if (Boolean.TRUE.equals(ok) && capturaPendiente != null) fijarEvidencia(capturaPendiente);
            });
    private final ActivityResultLauncher<Intent> grabarAudio =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), res -> {
                if (res.getResultCode() == Activity.RESULT_OK && res.getData() != null
                        && res.getData().getData() != null) fijarEvidencia(res.getData().getData());
            });
    private final ActivityResultLauncher<String> pedirCamara =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
                if (Boolean.TRUE.equals(ok)) lanzarCaptura(modoPendiente);
            });

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup c, @Nullable Bundle s) {
        return inflater.inflate(R.layout.fragment_reporte, c, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(v, savedInstanceState);
        Tipografia.aplicar((TextView) v.findViewById(R.id.txt_reporte_titulo));
        spTipo = v.findViewById(R.id.sp_tipo);
        spCargo = v.findViewById(R.id.sp_cargo);
        inEco = v.findViewById(R.id.in_eco);
        inEstacion = v.findViewById(R.id.in_estacion);
        inDesc = v.findViewById(R.id.in_desc);
        inInvolucrado = v.findViewById(R.id.in_involucrado);
        inTel = v.findViewById(R.id.in_tel);
        txtFoto = v.findViewById(R.id.txt_foto);
        txtVerificado = v.findViewById(R.id.txt_verificado);
        grpUnidad = v.findViewById(R.id.grp_unidad);
        grpPersonal = v.findViewById(R.id.grp_personal);
        grpEstacion = v.findViewById(R.id.grp_estacion);
        spMotivo = v.findViewById(R.id.sp_motivo);
        spLineaRep = v.findViewById(R.id.sp_linea_reporte);
        spSentidoRep = v.findViewById(R.id.sp_sentido_reporte);
        inPlaca = v.findViewById(R.id.in_placa);
        btnCuando = v.findViewById(R.id.btn_cuando);
        configurarLineas();
        btnCuando.setOnClickListener(x -> elegirCuando());
        pintarCuando();

        spTipo.setAdapter(adaptador(new String[]{
                getString(R.string.reporte_tipo_unidad),       // 0 Unidad
                getString(R.string.reporte_tipo_personal),     // 1 Personal
                getString(R.string.reporte_tipo_estacion)}));  // 2 Estación
        spCargo.setAdapter(adaptador(new String[]{
                getString(R.string.reporte_cargo_policia),
                getString(R.string.reporte_cargo_chaleco),
                getString(R.string.reporte_cargo_operador),
                getString(R.string.reporte_cargo_otro)}));

        // Case por tipo: muestra solo los datos que aplican.
        spTipo.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v2, int pos, long id) { mostrarCampos(pos); llenarMotivos(pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        mostrarCampos(spTipo.getSelectedItemPosition());

        autollenarContexto();
        actualizarVerificado();

        inEstacion.setOnEditorActionListener((t, id, e) -> { resolverEstacion(); return true; });
        v.findViewById(R.id.btn_unidades_cerca).setOnClickListener(x -> capturarUnidadCerca());
        v.findViewById(R.id.btn_foto).setOnClickListener(x -> elegirTipoEvidencia());
        v.findViewById(R.id.btn_enviar).setOnClickListener(x -> enviar());

        btnPanelAdmin = v.findViewById(R.id.btn_panel_admin);
        btnPanelAdmin.setOnClickListener(x ->
                startActivity(new Intent(requireContext(), PanelAdminActivity.class)));
        actualizarPanelAdmin();
    }

    /** El botón del panel admin (mTLS) solo se ve con el modo personalizado activo -- se
     *  revisa también en onResume() porque el usuario puede activarlo/desactivarlo en
     *  "Acerca de" sin salir de la app y volver a este tab. */
    private void actualizarPanelAdmin() {
        if (btnPanelAdmin != null)
            btnPanelAdmin.setVisibility(Modos.personalizado(requireContext()) ? View.VISIBLE : View.GONE);
    }

    private java.util.List<Linea> todasLineas() {
        java.util.List<Linea> t = new java.util.ArrayList<>(GtfsRepository.getLineas(requireContext()));
        t.addAll(GtfsRepository.getMexibus(requireContext()));
        return t;
    }

    /** Selector de línea: Metrobús 1-7, Mexibús troncales y ramales, Mexicable (el exprés va con su troncal). */
    private void configurarLineas() {
        java.util.List<String> nombres = new java.util.ArrayList<>();
        codigosLinea.clear();
        codigosLinea.add(0);
        nombres.add(getString(R.string.reporte_sin_especificar));
        for (Linea l : todasLineas()) {
            if (l.numero >= 121 && l.numero <= 124) continue;
            codigosLinea.add(l.numero);
            String sis = l.numero >= 200 ? "Mexicable" : l.numero >= 100 ? "Mexibús" : "Metrobús";
            String par = l.numero >= 100 ? Planificador.terminalesMexibusPar(l.numero) : l.nombre;
            nombres.add(sis + " L" + Planificador.etiquetaLineaCortaPub(l.numero) + (par != null ? " · " + par : ""));
        }
        spLineaRep.setAdapter(adaptador(nombres.toArray(new String[0])));
        spLineaRep.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v2, int pos, long id) { llenarSentidos(codigosLinea.get(pos)); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        llenarSentidos(0);
    }

    private void seleccionarLinea(int linea) {
        lineaReporte = linea;
        int base = linea >= 121 && linea <= 124 ? linea - 20 : linea;   // exprés: su troncal
        int i = codigosLinea.indexOf(base);
        if (i > 0 && spLineaRep != null) spLineaRep.setSelection(i);
    }

    /** Sentido: "hacia" cada terminal de la línea elegida. */
    private void llenarSentidos(int linea) {
        sentidos.clear();
        sentidos.add(null);
        java.util.List<String> nombres = new java.util.ArrayList<>();
        nombres.add(getString(R.string.reporte_sin_especificar));
        Linea l = linea > 0 ? GtfsRepository.porNumero(requireContext(), linea) : null;
        if (l != null && !l.estaciones.isEmpty()) {
            String a = Planificador.sinMxb(l.estaciones.get(0).nombre);
            String b = Planificador.sinMxb(l.estaciones.get(l.ultimaReal()).nombre);
            for (String t : new String[]{a, b}) {
                int par = t.indexOf('(');
                String limpio = par >= 0 ? t.substring(0, par).trim() : t;
                if (sentidos.contains(limpio)) continue;
                sentidos.add(limpio);
                nombres.add(getString(R.string.reporte_hacia, limpio));
            }
        }
        spSentidoRep.setAdapter(adaptador(nombres.toArray(new String[0])));
    }

    /** Motivos frecuentes según el tipo (se agregan al tipo del reporte: "Unidad · Exceso de velocidad"). */
    private void llenarMotivos(int tipoPos) {
        if (spMotivo == null) return;
        int arr = tipoPos == 1 ? R.array.reporte_motivos_personal
                : tipoPos == 2 ? R.array.reporte_motivos_estacion : R.array.reporte_motivos_unidad;
        spMotivo.setAdapter(adaptador(getResources().getStringArray(arr)));
    }

    private void pintarCuando() {
        if (btnCuando == null) return;
        btnCuando.setText(new java.text.SimpleDateFormat("EEE dd/MM/yyyy · HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(momentoHecho)));
    }

    /** Fecha y hora del hecho (no puede ser futura). */
    private void elegirCuando() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(momentoHecho);
        android.app.DatePickerDialog dp = new android.app.DatePickerDialog(requireContext(), (dv, y, m, d) -> {
            java.util.Calendar c2 = java.util.Calendar.getInstance();
            c2.setTimeInMillis(momentoHecho);
            c2.set(y, m, d);
            new android.app.TimePickerDialog(requireContext(), (tv, h, min) -> {
                c2.set(java.util.Calendar.HOUR_OF_DAY, h);
                c2.set(java.util.Calendar.MINUTE, min);
                momentoHecho = Math.min(c2.getTimeInMillis(), System.currentTimeMillis());
                pintarCuando();
            }, c2.get(java.util.Calendar.HOUR_OF_DAY), c2.get(java.util.Calendar.MINUTE), true).show();
        }, c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH), c.get(java.util.Calendar.DAY_OF_MONTH));
        dp.getDatePicker().setMaxDate(System.currentTimeMillis());
        dp.show();
    }

    /** Case por tipo: Unidad(0)=económico; Personal(1)=económico + nombre/cargo; Estación(2)=estación. */
    private void mostrarCampos(int tipoPos) {
        boolean unidad = tipoPos == 0 || tipoPos == 1;   // Unidad y Personal usan el económico
        boolean personal = tipoPos == 1;
        boolean estacion = tipoPos == 2;
        if (grpUnidad != null) grpUnidad.setVisibility(unidad ? View.VISIBLE : View.GONE);
        if (grpPersonal != null) grpPersonal.setVisibility(personal ? View.VISIBLE : View.GONE);
        if (grpEstacion != null) grpEstacion.setVisibility(estacion ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onResume() {
        super.onResume();
        actualizarVerificado();
        actualizarPanelAdmin();
        intentosVerif = 0;
        pollVerificacion();
    }

    @Override
    public void onPause() {
        super.onPause();
        hVerif.removeCallbacksAndMessages(null);
    }

    private ArrayAdapter<String> adaptador(String[] items) {
        ArrayAdapter<String> a = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return a;
    }

    private void autollenarContexto() {
        String eco = RealtimeRepository.unidadSeleccionada;
        if (eco != null && !eco.isEmpty()) {
            inEco.setText(eco);
            UnidadReal u = RealtimeRepository.get().buscar(eco);
            if (u != null) {
                posReporte = u.posicion;
                if (u.linea != null) seleccionarLinea(u.linea);
            }
        } else if (RealtimeRepository.lineaSeleccionada > 0) {
            seleccionarLinea(RealtimeRepository.lineaSeleccionada);
        }
    }

    // ---- verificación ----

    private void actualizarVerificado() {
        if (txtVerificado != null)
            txtVerificado.setVisibility(Verificacion.verificado(requireContext()) ? View.VISIBLE : View.GONE);
    }

    private void pollVerificacion() {
        // isAdded() se revisa APARTE: actualizarVerificado() llama a requireContext(), que lanza
        // IllegalStateException si el fragment ya se desprendió (p. ej. el Handler.postDelayed de
        // este mismo método dispara 3s después de que el usuario ya salió de la pantalla).
        if (!isAdded()) return;
        if (Verificacion.verificado(requireContext())) { actualizarVerificado(); return; }
        String uid = uidUsuario();
        if (uid == null || !DiditKYC.configurado()) return;
        DiditKYC.consultarEstado(uid, (verif, nombre) -> {
            if (!isAdded()) return;
            if (verif) {
                Verificacion.marcarVerificado(requireContext(), nombre);
                actualizarVerificado();
                Toast.makeText(requireContext(), R.string.verif_listo, Toast.LENGTH_SHORT).show();
            } else if (intentosVerif++ < 6) {
                hVerif.postDelayed(this::pollVerificacion, 3000);
            }
        });
    }

    // ---- estación (mismo método que el mapa) + línea por cercanía ----

    private void resolverEstacion() {
        String txt = inEstacion.getText().toString().trim();
        if (txt.isEmpty()) return;
        String nombre = Planificador.estacionParecida(requireContext(), txt);
        if (nombre == null) {
            Toast.makeText(requireContext(), R.string.estacion_no_encontrada, Toast.LENGTH_SHORT).show();
            return;
        }
        inEstacion.setText(nombre);
        String nn = Planificador.norm(nombre);
        LatLng p = posicionEstacion(nn);
        if (p != null) posReporte = p;
        int ln = lineaEstacion(nn);
        if (ln > 0) seleccionarLinea(ln);
    }

    private LatLng posicionEstacion(String nn) {
        double lat = 0, lon = 0;
        int c = 0;
        for (Linea l : todasLineas())
            for (Estacion e : l.estaciones) {
                if (e.nombre == null || e.posicion == null) continue;
                if (Planificador.norm(e.nombre).equals(nn)) {
                    lat += e.posicion.latitude; lon += e.posicion.longitude; c++;
                }
            }
        return c == 0 ? null : new LatLng(lat / c, lon / c);
    }

    private int lineaEstacion(String nn) {
        for (Linea l : todasLineas())
            for (Estacion e : l.estaciones) {
                if (e.nombre == null || e.posicion == null) continue;
                if (Planificador.norm(e.nombre).equals(nn)) return l.numero;
            }
        return 0;
    }

    // ---- captura de unidades cercanas ----

    @android.annotation.SuppressLint("MissingPermission")
    private void capturarUnidadCerca() {
        if (posReporte != null) { fetchYMostrarUnidades(posReporte); return; }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            LocationServices.getFusedLocationProviderClient(requireContext()).getLastLocation()
                    .addOnSuccessListener(loc -> {
                        if (!isAdded()) return;
                        if (loc != null) fetchYMostrarUnidades(new LatLng(loc.getLatitude(), loc.getLongitude()));
                        else Toast.makeText(requireContext(), R.string.reporte_elige_estacion, Toast.LENGTH_LONG).show();
                    });
        } else {
            Toast.makeText(requireContext(), R.string.reporte_elige_estacion, Toast.LENGTH_LONG).show();
        }
    }

    private void fetchYMostrarUnidades(LatLng ref) {
        RealtimeRepository.get().fetch(new RealtimeRepository.Callback() {
            @Override public void onData(List<UnidadReal> unidades) { mostrarUnidadesCerca(ref, unidades); }
            @Override public void onError(String m) {
                mostrarUnidadesCerca(ref, RealtimeRepository.get().getUltimo());
            }
        });
    }

    private void mostrarUnidadesCerca(LatLng ref, List<UnidadReal> todas) {
        if (!isAdded() || ref == null) return;
        List<UnidadReal> cerca = new ArrayList<>();
        for (UnidadReal u : todas)
            if (Linea.distancia(u.posicion, ref) <= RADIO_UNIDADES_M) cerca.add(u);
        Collections.sort(cerca, (a, b) -> Double.compare(
                Linea.distancia(a.posicion, ref), Linea.distancia(b.posicion, ref)));
        if (cerca.isEmpty()) {
            Toast.makeText(requireContext(), R.string.reporte_unidades_ninguna, Toast.LENGTH_LONG).show();
            return;
        }
        if (cerca.size() > 20) cerca = cerca.subList(0, 20);
        final List<UnidadReal> lista = cerca;
        CharSequence[] items = new CharSequence[lista.size()];
        for (int i = 0; i < lista.size(); i++) {
            UnidadReal u = lista.get(i);
            int m = (int) Math.round(Linea.distancia(u.posicion, ref));
            String ln = u.linea != null ? "L" + u.linea : "—";
            String dest = u.destino != null && !u.destino.isEmpty() ? " · " + u.destino : "";
            items[i] = u.numero + " · " + ln + dest + "  (" + m + " m)";
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.reporte_unidades_cerca)
                .setItems(items, (d, w) -> {
                    UnidadReal u = lista.get(w);
                    inEco.setText(u.numero);
                    posReporte = u.posicion;
                    if (u.linea != null) seleccionarLinea(u.linea);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // ---- captura EN VIVO de evidencia ----

    private void elegirTipoEvidencia() {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.reporte_adjuntar)
                .setItems(new CharSequence[]{
                        getString(R.string.reporte_ev_foto),
                        getString(R.string.reporte_ev_video),
                        getString(R.string.reporte_ev_audio)}, (d, w) -> {
                    if (w == 2) lanzarCaptura("audio");
                    else { modoPendiente = (w == 0) ? "foto" : "video"; pedirCamaraYCapturar(); }
                })
                .show();
    }

    private void pedirCamaraYCapturar() {
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            lanzarCaptura(modoPendiente);
        } else {
            pedirCamara.launch(Manifest.permission.CAMERA);
        }
    }

    private void lanzarCaptura(String modo) {
        try {
            if ("audio".equals(modo)) {
                Intent i = new Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION);
                if (i.resolveActivity(requireContext().getPackageManager()) != null) grabarAudio.launch(i);
                else Toast.makeText(requireContext(), R.string.reporte_sin_grabadora, Toast.LENGTH_LONG).show();
                return;
            }
            String ext = "foto".equals(modo) ? "jpg" : "mp4";
            capturaPendiente = nuevoArchivo(ext);
            if (capturaPendiente == null) return;
            if ("foto".equals(modo)) tomarFoto.launch(capturaPendiente);
            else grabarVideo.launch(capturaPendiente);
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.reporte_sin_camara, Toast.LENGTH_LONG).show();
        }
    }

    private Uri nuevoArchivo(String ext) {
        try {
            File dir = new File(requireContext().getCacheDir(), "evidencia");
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "ev_" + System.currentTimeMillis() + "." + ext);
            return FileProvider.getUriForFile(requireContext(),
                    requireContext().getPackageName() + ".fileprovider", f);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void fijarEvidencia(Uri uri) {
        evidenciaUri = uri;
        String nombre = uri.getLastPathSegment();
        txtFoto.setText(getString(R.string.reporte_foto_adjunta, nombre != null ? nombre : "1"));
        txtFoto.setVisibility(View.VISIBLE);
    }

    // ---- envío ----

    private void enviar() {
        if (correoUsuario() == null) {
            Toast.makeText(requireContext(), R.string.reporte_requiere_login, Toast.LENGTH_LONG).show();
            return;
        }
        if (!Verificacion.verificado(requireContext())) {
            String uid = uidUsuario();
            if (uid != null && DiditKYC.configurado()) {
                DiditKYC.consultarEstado(uid, (verif, nombre) -> {
                    if (!isAdded()) return;
                    if (verif) {
                        Verificacion.marcarVerificado(requireContext(), nombre);
                        actualizarVerificado();
                        enviar();
                    } else {
                        Toast.makeText(requireContext(), R.string.reporte_requiere_verificacion, Toast.LENGTH_LONG).show();
                        Verificacion.iniciar(this);
                    }
                });
            } else {
                Toast.makeText(requireContext(), R.string.reporte_requiere_verificacion, Toast.LENGTH_LONG).show();
                Verificacion.iniciar(this);
            }
            return;
        }
        String desc = inDesc.getText().toString().trim();
        if (desc.isEmpty()) {
            Toast.makeText(requireContext(), R.string.reporte_falta_desc, Toast.LENGTH_SHORT).show();
            inDesc.requestFocus();
            return;
        }
        if (evidenciaUri == null) {
            Toast.makeText(requireContext(), R.string.reporte_falta_evidencia, Toast.LENGTH_LONG).show();
            return;
        }

        int tipoPos = spTipo.getSelectedItemPosition();
        String tipo = (String) spTipo.getSelectedItem();
        String motivo = spMotivo != null ? (String) spMotivo.getSelectedItem() : null;
        String tipoCompleto = motivo != null && !motivo.isEmpty() ? tipo + " · " + motivo : tipo;
        int lineaSel = spLineaRep != null && spLineaRep.getSelectedItemPosition() > 0
                ? codigosLinea.get(spLineaRep.getSelectedItemPosition()) : lineaReporte;
        String sentido = spSentidoRep != null && spSentidoRep.getSelectedItemPosition() > 0
                ? sentidos.get(spSentidoRep.getSelectedItemPosition()) : null;
        String placa = inPlaca != null ? inPlaca.getText().toString().trim() : "";
        if (!placa.isEmpty() && tipoPos != 2) desc = getString(R.string.reporte_placa_en_desc, placa) + "\n" + desc;
        String tel = inTel.getText().toString().trim();
        String nombre = Verificacion.nombre(requireContext());   // reportante: nombre de la sesión

        String eco = null, estacion = null, personalNombre = null, personalCargo = null;
        if (tipoPos == 2) {                       // Estación
            estacion = vacioNull(inEstacion.getText().toString());
        } else {                                  // Unidad(0) o Personal(1) -> económico
            eco = vacioNull(inEco.getText().toString());
            if (tipoPos == 1) {                   // Personal -> nombre + cargo
                personalNombre = vacioNull(inInvolucrado.getText().toString());
                personalCargo = (String) spCargo.getSelectedItem();
            }
        }

        ReporteIrregularidad.enviar(requireContext(), momentoHecho, lineaSel,
                estacion, posReporte, eco, sentido, tipoCompleto, desc,
                personalNombre, personalCargo,
                nombre.isEmpty() ? null : nombre,
                tel.isEmpty() ? null : tel, correoUsuario(), evidenciaUri);
    }

    private static String vacioNull(String s) {
        String t = s == null ? "" : s.trim();
        return t.isEmpty() ? null : t;
    }

    private String correoUsuario() {
        try {
            com.google.firebase.auth.FirebaseUser u =
                    com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
            return u != null ? u.getEmail() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private String uidUsuario() {
        try {
            com.google.firebase.auth.FirebaseUser u =
                    com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
            return u != null ? u.getUid() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
