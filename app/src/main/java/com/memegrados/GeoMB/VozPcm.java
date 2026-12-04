package com.memegrados.GeoMB;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Convierte un mp3 de voz a WAV (PCM) para reproducirlo. En algunos teléfonos (Xiaomi) Android manda
 * los mp3 al decodificador de hardware ("offload") y ahí el aviso no seguía el volumen de la app ni
 * el multimedia, mientras que la voz de respaldo de Android (que ya se graba a WAV) sí. Reproduciendo
 * PCM todos los avisos pasan por el mismo camino. Los WAV se guardan en cacheDir/voz_pcm (Android
 * los puede borrar cuando falte espacio; se regeneran solos).
 */
final class VozPcm {

    private VozPcm() {}

    private static final String CARPETA = "voz_pcm";
    private static final long TIMEOUT_US = 10_000;

    /** WAV equivalente al mp3 (lo crea si falta o si el mp3 cambió). Null si no se pudo decodificar. */
    static File wav(Context ctx, File mp3) {
        File dir = new File(ctx.getCacheDir(), CARPETA);
        if (!dir.exists() && !dir.mkdirs()) return null;
        String clave = Integer.toHexString(mp3.getAbsolutePath().hashCode()) + "_" + mp3.length() + "_"
                + Long.toHexString(mp3.lastModified());
        File out = new File(dir, clave + ".wav");
        if (out.exists() && out.length() > 44) return out;
        File tmp = new File(dir, clave + ".wav.parcial" + Thread.currentThread().getId());
        try {
            if (!decodificar(mp3, tmp) || !tmp.renameTo(out)) return null;
            return out;
        } catch (Exception e) {
            return null;
        } finally {
            if (tmp.exists()) //noinspection ResultOfMethodCallIgnored
                tmp.delete();
        }
    }

    private static boolean decodificar(File mp3, File destino) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec codec = null;
        try (FileOutputStream fo = new FileOutputStream(destino)) {
            ex.setDataSource(mp3.getAbsolutePath());
            int pista = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) { pista = i; fmt = f; break; }
            }
            if (pista < 0) return false;
            ex.selectTrack(pista);
            codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            codec.configure(fmt, null, null, 0);
            codec.start();

            int tasa = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int canales = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            fo.write(new byte[44]);   // encabezado WAV: se escribe al final con los tamaños reales
            long datos = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean finEntrada = false, finSalida = false;
            byte[] chunk = new byte[0];
            long limite = System.currentTimeMillis() + 5000;   // nunca colgar un aviso: se usa el mp3
            while (!finSalida) {
                if (System.currentTimeMillis() > limite) return false;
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
                        return false;   // solo 16 bits (lo normal en los decodificadores de mp3)
                    }
                } else if (o >= 0) {
                    ByteBuffer b = codec.getOutputBuffer(o);
                    if (b != null && info.size > 0) {
                        if (chunk.length < info.size) chunk = new byte[info.size];
                        b.position(info.offset);
                        b.get(chunk, 0, info.size);
                        fo.write(chunk, 0, info.size);
                        datos += info.size;
                    }
                    codec.releaseOutputBuffer(o, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) finSalida = true;
                }
            }
            if (datos == 0) return false;
            fo.flush();
            escribirEncabezado(destino, tasa, canales, datos);
            return true;
        } finally {
            if (codec != null) {
                try { codec.stop(); } catch (Exception ignore) {}
                try { codec.release(); } catch (Exception ignore) {}
            }
            ex.release();
        }
    }

    private static void escribirEncabezado(File f, int tasa, int canales, long datos) throws IOException {
        ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        h.put(new byte[]{'R', 'I', 'F', 'F'}).putInt((int) (36 + datos)).put(new byte[]{'W', 'A', 'V', 'E'});
        h.put(new byte[]{'f', 'm', 't', ' '}).putInt(16).putShort((short) 1).putShort((short) canales)
                .putInt(tasa).putInt(tasa * canales * 2).putShort((short) (canales * 2)).putShort((short) 16);
        h.put(new byte[]{'d', 'a', 't', 'a'}).putInt((int) datos);
        try (RandomAccessFile r = new RandomAccessFile(f, "rw")) {
            r.seek(0);
            r.write(h.array());
        }
    }

    /** Borra los WAV generados (p. ej. al borrar los audios descargados). */
    static void borrar(Context ctx) {
        File[] fs = new File(ctx.getCacheDir(), CARPETA).listFiles();
        if (fs != null) for (File f : fs) //noinspection ResultOfMethodCallIgnored
            f.delete();
    }
}
