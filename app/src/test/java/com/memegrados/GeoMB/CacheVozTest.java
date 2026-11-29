package com.memegrados.GeoMB;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public class CacheVozTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    private static void escribir(File f) throws IOException {
        f.getParentFile().mkdirs();
        try (FileOutputStream o = new FileOutputStream(f)) { o.write(new byte[]{'I', 'D', '3', 1}); }
    }

    @Test public void faltaDeVerdad_devuelveNull() {
        assertNull(CacheVoz.existente(tmp.getRoot(), "Mia", Fragmento.comun("Próxima estación:"), 1));
    }

    @Test public void comunDelEsquemaAnterior_seMueveAGenerales() throws IOException {
        Fragmento f = Fragmento.comun("Próxima estación:");
        File viejo = new File(tmp.getRoot(), "Mia/_comunes/" + f.nombreArchivo());
        escribir(viejo);
        File r = CacheVoz.existente(tmp.getRoot(), "Mia", f, 1);
        assertNotNull(r);
        assertEquals(new File(tmp.getRoot(), "Mia/_generales/" + f.nombreArchivo()), r);
        assertFalse(viejo.exists());
    }

    @Test public void estacionEnOtraLinea_seCopiaSinBorrarLaOriginal() throws IOException {
        Fragmento f = Fragmento.estacion("Indios Verdes");
        File enL1 = CacheVoz.archivo(tmp.getRoot(), "Mia", f, 1);
        escribir(enL1);
        File r = CacheVoz.existente(tmp.getRoot(), "Mia", f, 7);
        assertEquals(CacheVoz.archivo(tmp.getRoot(), "Mia", f, 7), r);
        assertTrue(CacheVoz.valido(r));
        assertTrue(enL1.exists());
    }

    @Test public void estacionGlobalAnterior_seRecupera() throws IOException {
        Fragmento f = Fragmento.estacion("Hidalgo");
        escribir(new File(tmp.getRoot(), "Mia/_estaciones/" + f.nombreArchivo()));
        assertNotNull(CacheVoz.existente(tmp.getRoot(), "Mia", f, 3));
    }

    @Test public void ramalEnCarpetaDeSuTroncal_seRecupera() throws IOException {
        Fragmento f = Fragmento.legacy("Llegando a estación: Ojo de Agua", 111, "Ojo de Agua");
        escribir(new File(tmp.getRoot(), "Mia/Mexibus/L1/Ojo de Agua/" + f.nombreArchivo()));
        File r = CacheVoz.existente(tmp.getRoot(), "Mia", f, 111);
        assertNotNull(r);
        assertTrue(r.getPath().contains("Mexibus" + File.separator + "L1A"));
    }

    @Test public void otraVoz_noCuenta() throws IOException {
        Fragmento f = Fragmento.estacion("Hidalgo");
        escribir(CacheVoz.archivo(tmp.getRoot(), "Ximena", f, 3));
        assertNull(CacheVoz.existente(tmp.getRoot(), "Mia", f, 3));
    }
}
