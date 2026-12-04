package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public class VozPcmTest {

    private static short[] leer(byte[] b) {
        short[] s = new short[b.length / 2];
        ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(s);
        return s;
    }

    @Test
    public void monoA44EstereoConGanancia() {
        // 1 s de mono a 22050 Hz con valor constante 10000 → 44100 cuadros estéreo a 10000 × 0.5.
        short[] m = new short[22050];
        java.util.Arrays.fill(m, (short) 10000);
        short[] out = leer(VozPcm.estereo44(new VozPcm.Pcm(m, 1, 22050), 0.5f));
        assertEquals(44100 * 2, out.length);
        assertEquals(5000, out[0]);
        assertEquals(5000, out[1]);
        assertEquals(5000, out[out.length - 1]);
    }

    @Test
    public void gananciaMinimaCasiSilencio() {
        short[] m = {32767, -32768, 32767, -32768};
        short[] out = leer(VozPcm.estereo44(new VozPcm.Pcm(m, 1, 44100), 0.0025f));
        for (short v : out) assertEquals(0, v, 82);
    }

    @Test
    public void estereoConservaCanales() {
        short[] m = {1000, -1000, 1000, -1000};
        short[] out = leer(VozPcm.estereo44(new VozPcm.Pcm(m, 2, 44100), 1f));
        assertEquals(1000, out[0]);
        assertEquals(-1000, out[1]);
    }

    @Test
    public void encabezadoWav() {
        byte[] h = VozPcm.encabezado(44100, 2, 400);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(44, h.length);
        assertEquals(436, b.getInt(4));
        assertEquals(2, b.getShort(22));
        assertEquals(44100, b.getInt(24));
        assertEquals(44100 * 4, b.getInt(28));
        assertEquals(400, b.getInt(40));
    }
}
