package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Línea a la que pertenece cada recorrido mixto (decisión del usuario: A31=L1; C2, C3, C21=L2; H72=L7). */
public class RutasMixtasDuenaTest {
    @Test public void porIdDeSecuencia() {
        assertEquals(1, RutasMixtas.lineaDuena("A31"));
        assertEquals(1, RutasMixtas.lineaDuena("A31<"));
        assertEquals(2, RutasMixtas.lineaDuena("C2"));
        assertEquals(2, RutasMixtas.lineaDuena("C3<"));
        assertEquals(2, RutasMixtas.lineaDuena("C21"));
        assertEquals(7, RutasMixtas.lineaDuena("H72"));
        assertEquals(0, RutasMixtas.lineaDuena("L4N"));
        assertEquals(0, RutasMixtas.lineaDuena((String) null));
    }

    @Test public void porTerminales() {
        assertEquals(2, RutasMixtas.lineaDuena("Tepalcates", "Colonia del Valle"));
        assertEquals(2, RutasMixtas.lineaDuena("Rojo Gómez", "Dr. Gálvez"));
        assertEquals(1, RutasMixtas.lineaDuena("Indios Verdes", "Pueblo Sta. Cruz Atoyac"));
        assertEquals(7, RutasMixtas.lineaDuena("Alameda Tacubaya", "Glorieta Cuitláhuac"));
        assertEquals(0, RutasMixtas.lineaDuena("Indios Verdes", "Insurgentes"));
    }
}
