package com.memegrados.GeoMB;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.Supplier;

/**
 * Tarjeta de resultado de una UNIDAD (view_carta_unidad.xml): rellena sus campos (número, línea,
 * ficha del catálogo, ruta/destino, badge de estado, foto+créditos) a partir de un UnidadReal
 * (o null si no está en servicio / sin conexión, mostrando solo el catálogo offline).
 *
 * Usada por MapFragment (buscador inline del mapa, único lugar de la app para buscar/seguir
 * unidades) para no reimplementar esta lógica: antes MapFragment tenía su propia validación/
 * consulta del feed y mostraba solo el tooltip genérico de Google Maps en vez de esta ficha.
 *
 * Los botones "Ver en mapa"/"Seguir" solo se muestran/ocultan aquí según haya o no unidad en vivo;
 * el LISTENER de cada uno lo pone MapFragment, porque su acción depende del contexto (permisos,
 * servicio de seguimiento).
 */
// ============================================================
// CLASE    : CartaUnidad   (subclase Vistas)
// PROYECTO : GeoMB
// ============================================================
public final class CartaUnidad {

    private CartaUnidad() {}

    /** Referencias a las vistas de view_carta_unidad.xml, resueltas una sola vez al inflar. */
    public static final class Vistas {
        public final MaterialCardView card;
        public final TextView txtUnidad, txtLinea, txtFicha, txtRuta, txtViaje, txtActualizacion, badgeEstado, txtCredito, txtTagline;
        public final ImageView imgUnidad;
        public final MaterialButton btnVerMapa, btnSeguir;
        public final ImageView btnSeguirOpciones;
        /** Píldora (estado colapsado) y el contenedor de todo lo demás (estado expandido): las
         *  alterna MapFragment.expandirCarta()/colapsarCarta(), nunca esta clase. */
        public final View filaPildora;
        public final View contenidoExpandido;
        public final TextView txtPildoraTitulo, txtPildoraDestino, txtPildoraEstado;

        public Vistas(View raiz) {
            card = raiz.findViewById(R.id.card_resultado);
            txtUnidad = raiz.findViewById(R.id.txt_unidad);
            txtLinea = raiz.findViewById(R.id.txt_linea);
            txtFicha = raiz.findViewById(R.id.txt_ficha);
            txtRuta = raiz.findViewById(R.id.txt_ruta);
            txtViaje = raiz.findViewById(R.id.txt_viaje);
            txtActualizacion = raiz.findViewById(R.id.txt_actualizacion);
            badgeEstado = raiz.findViewById(R.id.badge_estado);
            txtCredito = raiz.findViewById(R.id.txt_credito);
            txtTagline = raiz.findViewById(R.id.txt_tagline);
            imgUnidad = raiz.findViewById(R.id.img_unidad);
            btnVerMapa = raiz.findViewById(R.id.btn_ver_mapa);
            btnSeguir = raiz.findViewById(R.id.btn_seguir);
            btnSeguirOpciones = raiz.findViewById(R.id.btn_seguir_opciones);
            filaPildora = raiz.findViewById(R.id.fila_pildora);
            contenidoExpandido = raiz.findViewById(R.id.contenido_expandido);
            txtPildoraTitulo = raiz.findViewById(R.id.txt_pildora_titulo);
            txtPildoraDestino = raiz.findViewById(R.id.txt_pildora_destino);
            txtPildoraEstado = raiz.findViewById(R.id.txt_pildora_estado);
        }
    }

    /**
     * Rellena la tarjeta para el económico {@code numero}. {@code u} viene del feed en vivo, o es
     * null si no está en servicio o no hay conexión. {@code ecoVigente} se consulta al terminar de
     * bajar la foto (asíncrono): si para entonces ya no coincide con {@code numero} (el usuario
     * buscó otra unidad mientras tanto), la foto vieja NO se aplica.
     */
    public static void bind(Context ctx, Vistas v, String numero, UnidadReal u, Supplier<String> ecoVigente) {
        String tituloUnidad = ctx.getString(R.string.unidad_numero, numero);
        v.txtUnidad.setText(tituloUnidad);

        // Ficha del catálogo (Drive) — disponible siempre, aunque no esté en servicio.
        Modelos.Ficha ficha = Modelos.paraEconomico(numero);
        String empresa = ficha.empresa;
        String mm = ficha.etiqueta();
        v.txtFicha.setText(Modelos.DESCONOCIDO.equals(mm) ? empresa : empresa + " · " + mm);

        mostrarImagen(v, ficha, numero, u != null ? u.destino : null, ecoVigente);

        v.badgeEstado.setVisibility(View.VISIBLE);
        if (u != null) {
            v.badgeEstado.setText(R.string.estado_en_ruta);
            String linea = descripcionLinea(ctx, u);
            v.txtLinea.setText(linea);
            Ruta r = RutasRepository.porRouteId(u.ruta);
            String ruta;
            if (r != null) {
                ruta = ctx.getString(R.string.ruta_codigo_formato, r.codigo) + " · " + r.recorrido();
            } else if (u.destino != null && !u.destino.isEmpty() && u.emergente) {
                // Ruta armada por una manifestación (sin GTFS): se avisa que el recorrido está modificado.
                ruta = ctx.getString(R.string.circuito_emergente_formato, u.destino);
            } else if (u.destino != null && !u.destino.isEmpty()) {
                ruta = ctx.getString(R.string.destino_formato, u.destino);
            } else {
                ruta = ctx.getString(R.string.estado_en_ruta);
            }
            v.txtRuta.setText(ruta);
            v.txtRuta.setVisibility(View.VISIBLE);
            // Origen -> destino del viaje ACTUAL: solo cuando txt_ruta cayó al respaldo "Destino: X"
            // (no se resolvió un código de ruta conocido) y además hay origen -- si no, sería
            // redundante con lo que ya dice txt_ruta (el código+recorrido, o el mismo destino solo).
            if (r == null && u.origen != null && !u.origen.isEmpty()
                    && u.destino != null && !u.destino.isEmpty()) {
                v.txtViaje.setText(ctx.getString(R.string.viaje_formato, u.origen, u.destino));
                v.txtViaje.setVisibility(View.VISIBLE);
            } else {
                v.txtViaje.setVisibility(View.GONE);
            }
            v.txtActualizacion.setText(u.placa != null && !u.placa.isEmpty()
                    ? ctx.getString(R.string.placa_formato, u.placa) : ctx.getString(R.string.estado_en_ruta));
            v.btnVerMapa.setVisibility(View.VISIBLE);
            v.btnSeguir.setVisibility(View.VISIBLE);

            // Píldora: MISMAS cadenas ya calculadas arriba (linea/ruta), nunca derivadas de nuevo.
            v.txtPildoraTitulo.setText(tituloUnidad + " · " + linea);
            v.txtPildoraDestino.setText(ruta);
            v.txtPildoraDestino.setVisibility(View.VISIBLE);
        } else {
            v.badgeEstado.setText(R.string.estado_fuera_servicio);
            v.txtLinea.setText(R.string.sin_ubicacion_vivo);
            v.txtRuta.setVisibility(View.GONE);
            v.txtViaje.setVisibility(View.GONE);
            v.txtActualizacion.setText(R.string.info_catalogo);
            v.btnVerMapa.setVisibility(View.GONE);
            v.btnSeguir.setVisibility(View.GONE);

            v.txtPildoraTitulo.setText(tituloUnidad);
            v.txtPildoraDestino.setText(R.string.estado_fuera_servicio);
            v.txtPildoraDestino.setVisibility(View.VISIBLE);
        }

        aplicarTagline(ctx, v, u);
        v.card.setVisibility(View.VISIBLE);
    }

    /** Modo coqueto: reemplaza el tono por uno insinuante suave (solo si Modos.cachondo está activo). */
    private static void aplicarTagline(Context ctx, Vistas v, UnidadReal u) {
        if (!Modos.cachondo(ctx)) {
            v.txtTagline.setVisibility(View.GONE);
            return;
        }
        if (u != null) {
            String dest = (u.destino != null && !u.destino.isEmpty()) ? u.destino : "algún lugar";
            v.txtTagline.setText(ctx.getString(R.string.cachondo_tagline, dest));
        } else {
            v.txtTagline.setText(R.string.cachondo_tagline_off);
        }
        v.txtTagline.setVisibility(View.VISIBLE);
    }

    private static String descripcionLinea(Context ctx, UnidadReal u) {
        if (u.linea == null) return ctx.getString(R.string.unidad_sin_linea);
        Linea l = GtfsRepository.porNumero(ctx, u.linea);
        String nombre = l != null ? l.nombre : "";
        if (u.linea >= 100) {
            // Mexibús/Mexicable: su nombre ya es autodescriptivo ("Mexibús L4"), no se antepone
            // "Línea 104"; se muestra además el par de terminales oficial en vez de repetir el nombre.
            String par = Planificador.terminalesMexibusPar(u.linea);
            return nombre + (par != null ? " · " + par : "");
        }
        // Metrobús: número PÚBLICO (no el crudo, "Línea 104") + nombre de la ruta.
        return ctx.getString(R.string.linea_formato_txt, Planificador.etiquetaLineaCortaPub(u.linea))
                + (nombre.isEmpty() ? "" : " · " + nombre);
    }

    /** Alto máximo de la ilustración frontal (es casi cuadrada; la foto usa el del layout). */
    private static final int FRONTAL_MAX_DP = 220;

    /**
     * Muestra la ILUSTRACIÓN FRONTAL del modelo con el económico pintado (Frontales) y, si el CSV
     * trae URL, la foto real con sus créditos, que la sustituye al terminar de bajar. Todo en hilo
     * aparte; si para entonces el usuario ya buscó otra unidad, no se aplica nada.
     */
    private static void mostrarImagen(Vistas v, Modelos.Ficha ficha, String eco, String destino, Supplier<String> ecoVigente) {
        v.imgUnidad.setVisibility(View.GONE);
        v.txtCredito.setVisibility(View.GONE);
        Context ctx = v.imgUnidad.getContext().getApplicationContext();
        float dp = ctx.getResources().getDisplayMetrics().density;
        String modeloFrente = Frontales.modeloFrente(eco, ficha.modelo);
        if (Frontales.clave(ficha.marca, modeloFrente) != null) {
            new Thread(() -> {
                Bitmap frontal = Frontales.conNumero(ctx, ficha.marca, modeloFrente, eco, destino);
                if (frontal == null) return;
                v.imgUnidad.post(() -> {
                    if (ecoVigente != null && !eco.equals(ecoVigente.get())) return;   // resultado viejo
                    if (v.imgUnidad.getTag() == FOTO_REAL) return;   // ya llegó la foto, que manda
                    v.imgUnidad.setMaxHeight((int) (FRONTAL_MAX_DP * dp));
                    v.imgUnidad.setImageBitmap(frontal);
                    v.imgUnidad.setVisibility(View.VISIBLE);
                });
            }, "frontal-unidad").start();
        }
        v.imgUnidad.setTag(null);
        String url = ficha.imagen;
        if (url == null || url.isEmpty()) return;

        v.txtCredito.setText(ficha.credito != null && !ficha.credito.isEmpty()
                ? v.txtCredito.getContext().getString(R.string.creditos_imagen_formato, ficha.credito)
                : v.txtCredito.getContext().getString(R.string.creditos_imagen_sin));
        v.txtCredito.setVisibility(View.VISIBLE);

        new Thread(() -> {
            try {
                Bitmap bmp = fotoConCache(ctx, url);
                if (bmp == null) return;
                v.imgUnidad.post(() -> {
                    try {
                        if (ecoVigente != null && !eco.equals(ecoVigente.get())) return;   // resultado viejo
                        v.imgUnidad.setTag(FOTO_REAL);
                        v.imgUnidad.setMaxHeight((int) (140 * dp));   // alto original del layout
                        v.imgUnidad.setImageBitmap(bmp);
                        v.imgUnidad.setVisibility(View.VISIBLE);
                    } catch (Exception ignore) {}
                });
            } catch (Throwable t) {   // un error en este hilo cerraría la app
                android.util.Log.w("GeoMB", "CartaUnidad: fallo en segundo plano", t);
            }
        }, "img-unidad").start();
    }

    /** Marca (tag de img_unidad) de que ya se muestra la foto real y no la ilustración. */
    private static final Object FOTO_REAL = new Object();

    /** Tamaño máximo (px) al que se reduce la foto para no gastar memoria de más. */
    private static final int IMG_MAX_PX = 1080;

    /**
     * Convierte una liga de Google Drive en una liga DIRECTA y PERMANENTE a la imagen. La liga de
     * "Compartir" (drive.google.com/file/d/ID/view…) es una página, no una imagen; y las que salen al
     * abrir la foto en el visor (lh3.google.com/u/0/d/ID…, drive-viewer/…) piden sesión o caducan en
     * horas. Con el ID del archivo (compartido como «Cualquier persona con el enlace») se arma
     * lh3.googleusercontent.com/d/ID, que es pública y no caduca. Cualquier otra liga se deja igual.
     */
    static String urlDirecta(String url) {
        if (url == null) return null;
        String u = url.trim();
        if (!u.contains("google.com") && !u.contains("googleusercontent.com")) return u;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?:/file/d/|/d/|[?&]id=)([-\\w]{20,})").matcher(u);
        if (!m.find()) return u;   // p. ej. drive-viewer/…: no trae el ID, no se puede arreglar
        return "https://lh3.googleusercontent.com/d/" + m.group(1) + "=w" + IMG_MAX_PX;
    }

    /** Respaldo de la anterior: la descarga directa de Drive (drive.google.com/uc). */
    static String urlDriveUc(String directa) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^https://lh3\\.googleusercontent\\.com/d/([-\\w]{20,})").matcher(directa);
        return m.find() ? "https://drive.google.com/uc?export=view&id=" + m.group(1) : null;
    }

    /**
     * Foto de la unidad guardada en el teléfono: la primera vez se descarga y se guarda; después se
     * lee de ahí (sin datos y aunque la liga original deje de funcionar). Se vuelve a intentar bajar
     * cada 7 días por si cambió la foto en el catálogo.
     */
    private static Bitmap fotoConCache(Context ctx, String url) {
        String directa = urlDirecta(url);
        java.io.File dir = new java.io.File(ctx.getFilesDir(), "fotos_unidades");
        java.io.File f = new java.io.File(dir, Integer.toHexString(url.trim().hashCode()) + ".img");
        boolean fresca = f.exists() && System.currentTimeMillis() - f.lastModified() < 7L * 24 * 3600 * 1000;
        if (fresca) { Bitmap b = decodificar(leer(f)); if (b != null) return b; }
        byte[] datos = descargar(directa);
        if (datos == null) { String uc = urlDriveUc(directa); if (uc != null) datos = descargar(uc); }
        Bitmap bmp = decodificar(datos);
        if (bmp != null) {
            try {
                if (dir.isDirectory() || dir.mkdirs())
                    try (java.io.FileOutputStream fo = new java.io.FileOutputStream(f)) { fo.write(datos); }
            } catch (Exception ignore) {}
            return bmp;
        }
        return f.exists() ? decodificar(leer(f)) : null;   // sin red o liga caída: la última guardada
    }

    private static byte[] leer(java.io.File f) {
        try (InputStream is = new java.io.FileInputStream(f); ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192]; int n;
            while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Exception e) { return null; }
    }

    private static Bitmap decodificar(byte[] datos) {
        if (datos == null || datos.length == 0) return null;
        // 1) Lee solo las dimensiones. 2) Decodifica reducido (downsampling).
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(datos, 0, datos.length, o);
        if (o.outWidth <= 0 || o.outHeight <= 0) return null;   // no es imagen (p. ej. una página HTML)
        int s = 1;
        while (o.outWidth / s > IMG_MAX_PX || o.outHeight / s > IMG_MAX_PX) s *= 2;
        o.inSampleSize = s;
        o.inJustDecodeBounds = false;
        return BitmapFactory.decodeByteArray(datos, 0, datos.length, o);
    }

    private static byte[] descargar(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(15000);
            c.setInstanceFollowRedirects(true);
            if (c.getResponseCode() / 100 != 2) return null;

            byte[] datos;
            try (InputStream is = c.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) bos.write(buf, 0, n);
                datos = bos.toByteArray();
            }
            return datos;
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
