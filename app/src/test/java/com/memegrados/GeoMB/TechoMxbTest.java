package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.google.android.gms.maps.model.LatLng;

import org.junit.Test;

/** Aviso de llegada de Mexibús: solo entre las dos puntas del techo del andén de tu sentido. */
public class TechoMxbTest {
    // Quinto Sol (L1): sentido A, techo de 19.5393379,-99.0251845 a 19.5395888,-99.0250575;
    // sentido B, techo de 19.5398174,-99.0256710 a 19.5395396,-99.0257861.
    private static Planificador.Parada quintoSol(int lado) {
        return new Planificador.Parada("MXB Quinto Sol", 101, 0, false, false,
                new LatLng(19.539590, -99.025438), "", lado);
    }

    @Test public void dentroDelTecho() {
        double d = Planificador.distanciaTechoMxb(quintoSol(1), 19.5394630, -99.0251210);
        assertTrue("a la mitad del techo cuenta: " + d, d < 5);
    }

    @Test public void unosMetrosAntesDelTechoYaCuenta() {
        // 15 m antes de la punta sur del techo, sobre el mismo eje: dentro de los 30 m extra.
        double d = Planificador.distanciaTechoMxb(quintoSol(1), 19.5392030, -99.0252530);
        assertTrue("15 m antes de la punta ya avisa: " + d, d < 5);
    }

    @Test public void lejosAntesDelTechoNoCuenta() {
        // 45 m antes de la punta sur, sobre el eje: fuera de los 30 m extra.
        double d = Planificador.distanciaTechoMxb(quintoSol(1), 19.5389725, -99.0253695);
        assertEquals(9999.0, d, 0.0);
    }

    @Test public void despuesDelTechoDentroDelExtra() {
        double d = Planificador.distanciaTechoMxb(quintoSol(1), 19.5397200, -99.0249900);
        assertTrue("15 m después de la punta: " + d, d < 5);
    }

    // Martín Carrera (L4): plataformas escalonadas, el techo hacia UMB (A) al noreste y el de hacia
    // La Raza (B) al suroeste, con un hueco entre ellos.
    private static Planificador.Parada martinCarrera(int lado) {
        return new Planificador.Parada("MXB Martín Carrera", 104, 0, false, false,
                new LatLng(19.520977, -99.092839), "", lado);
    }

    @Test public void cubreDeTechoATechoConElHuecoEntrePlataformas() {
        // Sentido A, 45 m antes de su techo (a la altura del hueco), sobre su carril: ya cuenta.
        double d = Planificador.distanciaTechoMxb(martinCarrera(1), 19.5207823, -99.0930745);
        assertTrue("sentido A a la altura del hueco: " + d, d < 5);
        // Sentido B, 40 m antes de su techo (a la altura del techo A), sobre su carril: ya cuenta.
        double d2 = Planificador.distanciaTechoMxb(martinCarrera(2), 19.5210898, -99.0926839);
        assertTrue("sentido B a la altura del techo A: " + d2, d2 < 5);
    }

    @Test public void masAllaDeTodaLaEstacionNoCuenta() {
        // Sentido A, 130 m antes de su techo: más allá del techo B (el extremo suroeste) + 30 m.
        double d = Planificador.distanciaTechoMxb(martinCarrera(1), 19.5203702, -99.0937565);
        assertEquals(9999.0, d, 0.0);
    }

    @Test public void elTechoDeEnfrenteNoCuenta() {
        // A la mitad del techo del sentido B, viajando en el sentido A: no es tu andén.
        double d = Planificador.distanciaTechoMxb(quintoSol(1), 19.5396785, -99.0257285);
        assertTrue("el andén del otro sentido no cuenta: " + d, d > 20);
    }

    @Test public void estacionSinAndenMedido() {
        Planificador.Parada mb = new Planificador.Parada("Insurgentes", 1, 0, false, new LatLng(19.4234, -99.1631), "");
        assertEquals(-1.0, Planificador.distanciaTechoMxb(mb, 19.4234, -99.1631), 0.0);
    }

    @Test public void centroDelAndenDeTuSentido() {
        LatLng a = Planificador.centroAndenMxb(quintoSol(1));
        LatLng b = Planificador.centroAndenMxb(quintoSol(2));
        // Sentido A: promedio de sus 3 vértices; sentido B: de sus 2.
        assertEquals(19.5394659, a.latitude, 1e-6);
        assertEquals(19.5396785, b.latitude, 1e-6);
    }

    @Test public void rumbos() {
        LatLng o = new LatLng(19.5, -99.1);
        assertEquals(0, RecorridoService.rumbo(o, new LatLng(19.501, -99.1)), 0.5);
        assertEquals(90, RecorridoService.rumbo(o, new LatLng(19.5, -99.099)), 0.5);
        assertEquals(180, RecorridoService.rumbo(o, new LatLng(19.499, -99.1)), 0.5);
        assertEquals(270, RecorridoService.rumbo(o, new LatLng(19.5, -99.101)), 0.5);
    }
}
