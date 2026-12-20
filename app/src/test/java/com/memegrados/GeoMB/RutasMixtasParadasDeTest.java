package com.memegrados.GeoMB;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** Paradas exactas de un servicio según RutasMixtas.SECUENCIAS (lo que usa Horarios para decir qué
 *  rutas paran en cada estación). */
public class RutasMixtasParadasDeTest {

    private static boolean para(List<Object[]> p, int linea, String nombre) {
        for (Object[] x : p) if ((Integer) x[0] == linea && nombre.equals(x[1])) return true;
        return false;
    }

    @Test
    public void a31NoParaEnManuelGonzalezYEntraPorTlatelolco() {
        List<Object[]> p = RutasMixtas.paradasDe("Indios Verdes", "Pueblo Sta. Cruz Atoyac", null, new int[]{1, 3});
        assertNotNull(p);
        assertTrue(para(p, 1, "San Simón"));
        assertFalse(para(p, 1, "Manuel González"));
        assertTrue(para(p, 3, "Tlatelolco"));
        assertFalse(para(p, 3, "Tolnáhuac"));
        assertFalse(para(p, 3, "Circuito"));
        assertFalse(para(p, 1, "Buenavista"));
    }

    @Test
    public void rutaNorteNoTomaParadasDeRutaSur() {
        List<Object[]> p = RutasMixtas.paradasDe("Buenavista", "San Lázaro poniente", "Ruta Norte", new int[]{4});
        assertNotNull(p);
        assertTrue(para(p, 4, "Bellas Artes"));
        assertFalse(para(p, 4, "Vocacional 5"));
        List<Object[]> s = RutasMixtas.paradasDe("Buenavista", "San Lázaro oriente", "Ruta Sur", new int[]{4});
        assertNotNull(s);
        assertTrue(para(s, 4, "Vocacional 5"));
        assertFalse(para(s, 4, "Bellas Artes"));
    }

    @Test
    public void aeropuertoCasaConTerminal2() {
        List<Object[]> p = RutasMixtas.paradasDe("Amajac", "Aeropuerto T1 y T2", null, new int[]{4});
        assertNotNull(p);
        assertTrue(para(p, 4, "Terminal 1"));
    }

    @Test
    public void troncalSinSecuencia() {
        assertNull(RutasMixtas.paradasDe("Indios Verdes", "El Caminero", null, new int[]{1}));
        assertNull(RutasMixtas.paradasDe("Tepalcates", "Tacubaya", null, new int[]{2}));
    }
}
