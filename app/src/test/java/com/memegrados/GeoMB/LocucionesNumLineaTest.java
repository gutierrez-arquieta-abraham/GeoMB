package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Número de línea que dice la voz en las listas de correspondencia ("Mexibús Líneas 2 y 2A"). */
public class LocucionesNumLineaTest {

    @Test
    public void ramalesMexibusSeDicenConA() {
        assertEquals("1A", Locuciones.numLinea(111));
        assertEquals("2A", Locuciones.numLinea(112));   // antes "12": "correspondencia con Línea 12"
        assertEquals("3A", Locuciones.numLinea(113));
    }

    @Test
    public void troncalesMetrobusYMexicableSinCambio() {
        assertEquals("2", Locuciones.numLinea(102));
        assertEquals("4", Locuciones.numLinea(104));
        assertEquals("7", Locuciones.numLinea(7));
        assertEquals("2", Locuciones.numLinea(202));
    }

    private static final String[] ES = {"cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve"};

    @Test
    public void numeroDichoConPalabras() {
        // Con dígito al final, Fish Audio (Ximena) se comía el número: "…correspondencia con… Línea".
        assertEquals("cuatro", Locuciones.numHablado("4", ES));
        assertEquals("uno A", Locuciones.numHablado("1A", ES));
        assertEquals("tres A", Locuciones.numHablado(Locuciones.numLinea(113), ES));
        assertEquals("dos", Locuciones.numHablado(Locuciones.numLinea(202), ES));
        assertEquals("Norte", Locuciones.numHablado("Norte", ES));
        assertEquals("12", Locuciones.numHablado("12", ES));   // fuera de 0..9: se deja igual
    }

    @Test
    public void transferenciaComoFragmentoSuelto() {
        assertEquals("Correspondencia con Línea cuatro", Locuciones.tfFragmento(", correspondencia con Línea cuatro"));
        assertEquals("Transbordo con Líneas uno y dos. Conexión con Meksibús Línea cuatro",
                Locuciones.tfFragmento(", transbordo con Líneas uno y dos. Conexión con Meksibús Línea cuatro"));
        assertEquals("", Locuciones.tfFragmento(""));
    }

    @Test
    public void terminalUmbSeDiceUmbTecamac() {
        assertEquals("U eme be Tecámac", Locuciones.nom("MXB Universidad Mexiquense del Bicentenario"));
        assertEquals("U eme be Tecámac", Locuciones.nom("Universidad Mexiquense del Bicentenario"));   // horarios.json
        assertEquals("Circuito Mejiquense", Locuciones.nom("Circuito Mexiquense"));   // x = "j"
        assertEquals("U eme be Tecámac", Locuciones.nom(Locuciones.nom("MXB Universidad Mexiquense del Bicentenario")));
    }
}
