package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Marca/modelo tal como vienen en el catálogo real (con sus erratas) -> ilustración frontal. */
public class FrontalesTest {

    private static void es(String clave, String marca, String modelo) {
        assertEquals(marca + " " + modelo, clave, Frontales.clave(marca, modelo));
        assertTrue(clave, Frontales.existe(clave));
    }

    @Test public void modelosDelCatalogo() {
        es("mp60_express", "Mercedes-Benz", "MP 60 Express");
        es("enviro500", "Alexander Dennis", "Enviro 500");
        es("volvo_7300_upgrade", "Volvo", "7300 UpGrade Biarticulado");
        es("volvo_7300_upgrade", "Volvo", "7300 Upgrade Ventura Articulado");
        es("volvo_7300_upgrade", "Volvo", "7367 UpGrade Biarticulado");   // errata del catálogo
        es("volvo_7300_g1", "Volvo", "7300 G1 Articulado");
        es("volvo_7300_g1", "Volvo", "7300 G1 Biarticulado");
        es("yutong_zk6180", "Yutong", "ZK6180BEVG");
        es("yutong_zk6180", "Yutong", "ZK6260BEVG");   // biarticulado: mismo frente que el ZK6180
        es("gran_viale", "Mercedes-Benz", "Marcopolo Gran Viale BRT");
        es("volvo_7700", "Volvo", "7700 Diesel");
        es("volvo_7700", "Volvo", "7700 Hybrid");
        es("byd_b15e01", "BYD", "eBus B15 6x2");
        es("byd_b15e01", "BYD", "B15E01");
        es("byd_b12s01", "BYB", "B12S");                                 // errata
        es("byd_b27s01", "BYD", "B27S01");
        es("caio_access", "Volvo", "CAIO Access");
        es("caio_mondego", "Volvo", "CAIO Mondego");
        es("caio_luminus", "Volvo", "CIAO Luminus");                      // errata
        es("scania_neobus", "Scania", "Neobus Mega BRT Articulado");
        es("scania_neobus", "Scania", "Neobus Mega BRT Cama Baja");
        es("busscar_urbanuss", "Mercedes-Benz", "Busscar Urbanuss Pluss S5");
        es("zhongtong_lck6180", "Zhongthong", "LCK6180EVG");              // errata
        es("zhongtong_lck6270", "Zhongtong", "LCK6270EVG");
        es("dina_brighter", "Dina", "Brighter");
        es("volvo_7800", "Volvo", "7800 Electric Biarticulado");
        es("sunwin_iev18_27", "Sunwin", "iEV18HF");
        es("sunwin_iev18_27", "Sunwin", "iEV27HF");
        es("volvo_b12m", "Volvo", "B12M");
        es("sunwin_iev8", "Sunwin", "iEV8");
        es("volvo_7900", "Volvo", "7900 Electric");
        es("karsan_jest", "Karsan", "Jest Electric");
        es("yutong_zk6120", "Yutong", "ZK6120BEVG");
        es("scania_san_marino", "Scania", "Mega San Marino");
        es("scania_comil_doppio", "Scania", "Comil Doppio");
        es("byd_b87s01", "BYD", "B87S01");
        es("kinglong_xmq6601", "King Long", "XMQ6601");
        es("kinglong_xmq6601", "KingLong", "XMQ6601GEV");
        es("zhongtong_n12", "Zhongtong ", "N12 Electric");
        es("zhongtong_n12", "Zhongtong ", "N10");
        es("sunwin_swb6808", "Sunwin ", "SWB6808BEV27 ");
        es("busscar_optimuss_epluss", "Busscar ", "Electric/Optimuss E-Pluss");
        es("scania_citywide", "Scania", "CityWide");
        es("iusa_balam", "IUSA", "BALAM ");
        es("yutong_zk6120", "Yutong", "ZK6120BEVG ");
        es("yutong_zk6120", "Yutong", "ZK6126BEVG");
        es("sunwin_iev18_27", "Sunwin", "SWB6188BEV66G");
    }

    @Test public void sinIlustracion() {
        assertNull(Frontales.clave("Desconocido", "Desconocido"));
        assertNull(Frontales.clave("", ""));
    }

    /** Toda ilustración tiene medido su letrero de ruta, para encender el destino del GTFS. */
    @Test public void todasTienenLetrero() {
        String[] claves = {"busscar_optimuss_epluss", "busscar_urbanuss", "byd_b12s01", "byd_b15e01", "byd_b27s01",
                "byd_b87s01", "caio_access", "caio_luminus", "caio_mondego", "dina_brighter", "enviro500", "gran_viale",
                "iusa_balam", "karsan_jest", "kinglong_xmq6601", "mp60_express", "scania_citywide",
                "scania_comil_doppio", "scania_neobus", "scania_san_marino", "sunwin_iev18_27", "sunwin_iev8",
                "sunwin_swb6107", "sunwin_swb6808", "volvo_7300_g1", "volvo_7300_upgrade", "volvo_7700", "volvo_7800",
                "volvo_7900", "volvo_b12m", "yutong_zk6120", "yutong_zk6180", "yutong_zk6180_le",
                "zhongtong_lck6180", "zhongtong_lck6270", "zhongtong_n12"};
        for (String k : claves) {
            assertTrue(k, Frontales.existe(k));
            assertTrue(k, Frontales.tieneLetrero(k));
        }
    }

    @Test public void destinoEnDosRenglones() {
        assertEquals(10, Frontales.espacioCentral("BUENAVISTA ESTACION"));
        assertEquals(-1, Frontales.espacioCentral("INDIOSVERDES"));
    }
    @Test public void frentePorUnidad() {
        // 9505: Yutong ZK6180BEVG en el catálogo, pero con el frente rojo (ilustración LE)
        assertEquals("yutong_zk6180_le", Frontales.clave("Yutong", Frontales.modeloFrente("9505", "ZK6180BEVG ")));
        assertEquals("yutong_zk6180", Frontales.clave("Yutong", Frontales.modeloFrente("9781", "ZK6180BEVG")));
        assertFalse(Frontales.llevaLogoCdmx("9505"));
    }

    @Test public void bandaSinLogoGobierno() {
        // frentes negros: sin logo de gobierno -> «mi | MB | Soy eléctrico» en tono rojo (variante _banda)
        assertEquals("volvo_7900_banda", Frontales.claveUnidad("Volvo", "7900 Electric", "9501"));
        assertEquals("yutong_zk6180_banda", Frontales.claveUnidad("Yutong", "ZK6180BEVG", "9401"));
        assertEquals("yutong_zk6180", Frontales.claveUnidad("Yutong", "ZK6180BEVG", "9781"));
        assertEquals("yutong_zk6180", Frontales.claveUnidad("Yutong", "ZK6180BEVG", "9304"));
        assertEquals("yutong_zk6180_le", Frontales.claveUnidad("Yutong", "ZK6180BEVG", "9505"));
        assertEquals("zhongtong_n12", Frontales.claveUnidad("Zhongtong", "N12", "9521"));
        assertEquals("zhongtong_n12_banda", Frontales.claveUnidad("Zhongtong", "N12", "9502"));
        assertEquals("byd_b12s01", Frontales.claveUnidad("BYD", "B12S01", "9520"));   // frente rojo: sin variante
        for (String k : new String[]{"volvo_7900", "zhongtong_n12", "karsan_jest", "scania_citywide",
                "sunwin_swb6808", "yutong_zk6180"}) {
            assertTrue(k, Frontales.existe(k + "_banda"));
            assertTrue(k, Frontales.tieneLetrero(k + "_banda"));
        }
    }

    @Test public void logoCdmxPorSerie() {
        assertFalse(Frontales.llevaLogoCdmx("9301"));   // 93xx: solo por unidad confirmada
        assertTrue(Frontales.llevaLogoCdmx("9304"));
        assertFalse(Frontales.llevaLogoCdmx("9380"));
        assertTrue(Frontales.llevaDivisorCdmx("9781"));
        assertTrue(Frontales.llevaDivisorCdmx("9304"));
        assertFalse(Frontales.llevaDivisorCdmx("9519"));
        assertTrue(Frontales.llevaLogoCdmx("9541"));
        assertTrue(Frontales.llevaLogoCdmx("9519"));
        assertFalse(Frontales.llevaLogoCdmx("9501"));   // 95xx: lista por unidad, no toda la serie
        assertFalse(Frontales.llevaLogoCdmx("9522"));
        assertFalse(Frontales.llevaLogoCdmx("9514"));   // sin foto
        assertTrue(Frontales.llevaLogoCdmx("9783"));
        assertFalse(Frontales.llevaLogoCdmx("9401"));
        assertFalse(Frontales.llevaLogoCdmx("930"));
        assertFalse(Frontales.llevaLogoCdmx(null));
        // Modelos de las series 93xx/95xx/97xx (catálogo del servidor): todos tienen el logo dibujado
        // al vuelo, salvo los tres que ya lo traen pintado en la ilustración.
        String[][] modelos = {{"Volvo", "7900 Electric"}, {"Zhongtong", "N12 Electric"}, {"Karsan", "Jest Electric"},
                {"Scania", "CityWide"}, {"Yutong", "ZK6180BEVG"}, {"Yutong", "ZK6120BEVG"},
                {"Busscar", "Electric/Optimuss E-Pluss"}, {"IUSA", "BALAM"}, {"Volvo", "CIAO Luminus"},
                {"King Long", "XMQ6601CGBEVL"}, {"Sunwin", "SWB6808BEV27"}, {"Sunwin", "iEV8"},
                {"Sunwin", "iEV27HF"}, {"Sunwin", "iEV18HF"}, {"Yutong", "ZK6260BEVG"}, {"BYB", "B12S"},
                {"Zhongtong", "N10"}, {"BYD", "B15E01"}, {"BYD", "B27S01"}, {"Sunwin", "SWB6188"}};
        for (String[] m : modelos) {
            String k = Frontales.clave(m[0], m[1]);
            assertTrue(m[1], Frontales.tieneLogoCdmx(k));
        }
        assertFalse(Frontales.tieneLogoCdmx("byd_b87s01"));
    }
}
