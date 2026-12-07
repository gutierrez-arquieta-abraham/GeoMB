package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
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
}
