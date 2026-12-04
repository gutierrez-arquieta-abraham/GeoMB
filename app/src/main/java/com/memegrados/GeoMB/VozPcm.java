package com.memegrados.GeoMB;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Prepara un audio de voz (mp3 descargado o WAV de la voz del teléfono) para reproducirlo: lo decodifica,
 * le APLICA EL VOLUMEN a las muestras y lo deja en estéreo 44.1 kHz, 16 bits (igual que el jingle).
 *
 * Por qué: en Xiaomi (diagnóstico en Configuración, dic 2026) el jingle (estéreo 44.1 kHz) respetaba
 * la ganancia del reproductor y el volumen, pero TODA la voz (mono 22–24 kHz: mp3 de Mia/Ximena, su
 * WAV y la voz del teléfono) sonaba fuerte aun con ganancia 0.0025. Con la ganancia ya metida en las
 * muestras no depende de que el teléfono respete MediaPlayer.setVolume, y con el formato del jingle
 * va por el mismo camino de audio que sí funciona. Los WAV viven en cacheDir/voz_pcm.
 */
final class VozPcm {

    private VozPcm() {}

    private static final String CARPETA = "voz_pcm";
    private static final long TIMEOUT_US = 10_000;
    static final int TASA = 44100;
    private static final int MAX_SEGUNDOS = 60;

    /** WAV listo para sonar con la ganancia ya aplicada. Null si no se pudo convertir. */
    static File wav(Context ctx, File fuente, float ganancia) {
        File dir = new File(ctx.getCacheDir(), CARPETA);
        if (!dir.exists() && !dir.mkdirs()) return null;
        String prefijo = Integer.toHexString(fuente.getAbsolutePath().hashCode()) + "_" + fuente.length() + "_"
                + Long.toHexString(fuente.lastModified()) + "_";
        int g = Math.round(Math.max(0f, Math.min(1f, ganancia)) * 100000);
        File out = new File(dir, prefijo + g + ".wav");
        if (out.exists() && out.length() > 44) return out;
        // Versiones del mismo audio con otro volumen: ya no sirven.
        File[] viejos = dir.listFiles((d, n) -> n.startsWith(prefijo) && n.endsWith(".wav"));
        if (viejos != null) for (File v : viejos) //noinspection ResultOfMethodCallIgnored
            v.delete();
        File tmp = new File(dir, prefijo + g + ".parcial" + Thread.currentThread().getId());
        try {
            Pcm pcm = decodificar(fuente);
            if (pcm == null) return null;
            byte[] datos = estereo44(pcm, g / 100000f);
            try (FileOutputStream fo = new FileOutputStream(tmp)) {
                fo.write(encabezado(TASA, 2, datos.length));
                fo.write(datos);
            }
            return tmp.renameTo(out) ? out : null;
        } catch (Throwable e) {
            return null;
        } finally {
            if (tmp.exists()) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        }
    }

    static final class Pcm {
        final short[] muestras;   // intercaladas
        final int canales, tasa;
        Pcm(short[] m, int c, int t) { muestras = m; canales = c; tasa = t; }
    }

    /** Remuestrea (lineal) a 44.1 kHz, pasa a estéreo y multiplica por la ganancia. Puro (testeable). */
    static byte[] estereo44(Pcm p, float ganancia) {
        int c = Math.max(1, p.canales);
        int n = p.muestras.length / c;   // cuadros de entrada
        if (n == 0) return new byte[0];
        long m = Math.max(1, (long) n * TASA / Math.max(1, p.tasa));
        ByteBuffer out = ByteBuffer.allocate((int) (m * 4)).order(ByteOrder.LITTLE_ENDIAN);
        double paso = (double) p.tasa / TASA;
        for (long j = 0; j < m; j++) {
            double x = j * paso;
            int i = (int) x;
            double fr = x - i;
            int i2 = Math.min(i + 1, n - 1);
            i = Math.min(i, n - 1);
            for (int canal = 0; canal < 2; canal++) {
                int ci = Math.min(canal, c - 1);
                double a = p.muestras[i * c + ci], b = p.muestras[i2 * c + ci];
                double v = (a + (b - a) * fr) * ganancia;
                if (v > 32767) v = 32767; else if (v < -32768) v = -32768;
                out.putShort((short) Math.round(v));
            }
        }
        return out.array();
    }

    static byte[] encabezado(int tasa, int canales, int datos) {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put(new byte[]{'R', 'I', 'F', 'F'}).putInt(36 + datos).put(new byte[]{'W', 'A', 'V', 'E'});
        h.put(new byte[]{'f', 'm', 't', ' '}).putInt(16).putShort((short) 1).putShort((short) canales)
                .putInt(tasa).putInt(tasa * canales * 2).putShort((short) (canales * 2)).putShort((short) 16);
        h.put(new byte[]{'d', 'a', 't', 'a'}).putInt(datos);
        return h.array();
    }

    /** Decodifica mp3 o WAV a PCM de 16 bits con MediaExtractor/MediaCodec. */
    private static Pcm decodificar(File fuente) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try {
            ex.setDataSource(fuente.getAbsolutePath());
            int pista = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { pista = i; fmt = f; break; }
            }
            if (pista < 0) return null;
            ex.selectTrack(pista);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();

            int tasa = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int canales = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            ByteArrayOutputStream pcm = new ByteArrayOutputStream(1 << 16);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean finEntrada = false, finSalida = false;
            byte[] chunk = new byte[0];
            long limite = System.currentTimeMillis() + 5000;   // nunca colgar un aviso
            while (!finSalida) {
                if (System.currentTimeMillis() > limite) return null;
                if (!finEntrada) {
                    int in = codec.dequeueInputBuffer(TIMEOUT_US);
                    if (in >= 0) {
                        ByteBuffer b = codec.getInputBuffer(in);
                        int n = b == null ? -1 : ex.readSampleData(b, 0);
                        if (n < 0) {
                            codec.queueInputBuffer(in, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            finEntrada = true;
                        } else {
                            codec.queueInputBuffer(in, 0, n, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int o = codec.dequeueOutputBuffer(info, TIMEOUT_US);
                if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) tasa = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) canales = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            && of.getInteger(MediaFormat.KEY_PCM_ENCODING) != android.media.AudioFormat.ENCODING_PCM_16BIT) {
                        return null;
                    }
                } else if (o >= 0) {
                    ByteBuffer b = codec.getOutputBuffer(o);
                    if (b != null && info.size > 0) {
                        if (chunk.length < info.size) chunk = new byte[info.size];
                        b.position(info.offset);
                        b.get(chunk, 0, info.size);
                        pcm.write(chunk, 0, info.size);
                        if (pcm.size() > (long) MAX_SEGUNDOS * tasa * canales * 2) return null;
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) finSalida = true;
                }
            }
            byte[] bytes = pcm.toByteArray();
            if (bytes.length < 2) return null;
            short[] s = new short[bytes.length / 2];
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
            return new Pcm(s, canales, tasa);
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignore) {}
                try { codec.release(); } catch (Exception ignore) {}
            }
            ex.release();
        }
    }

    /** Borra los WAV generados (p. ej. al borrar los audios descargados). */
    static void borrar(Context ctx) {
        File[] fs = new File(ctx.getCacheDir(), CARPETA).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }
}
