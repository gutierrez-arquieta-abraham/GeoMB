package com.memegrados.GeoMB;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

public class NombreIdentificacionTest {

    private static NombreIdentificacion.Renglon r(String t, int izq, int arriba) {
        return new NombreIdentificacion.Renglon(t, izq, arriba, izq + t.length() * 12, arriba + 20);
    }

    @Test
    public void ineTresRenglonesDebajoDeNombre() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                r("INSTITUTO NACIONAL ELECTORAL", 300, 20),
                r("NOMBRE", 300, 100),
                r("SEXO H", 700, 100),
                r("GARCIA", 300, 125),
                r("LÓPEZ", 300, 150),
                r("JUAN CARLOS", 300, 175),
                r("DOMICILIO", 300, 215),
                r("C SOL 12 COL CENTRO", 300, 240));
        assertEquals("Juan Carlos Garcia López", NombreIdentificacion.extraer(rs));
    }

    @Test
    public void inePermiteNombreEnElMismoRenglon() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                r("NOMBRE PEREZ", 300, 100),
                r("DE LA CRUZ", 300, 125),
                r("MARIA", 300, 150),
                r("DOMICILIO", 300, 190));
        assertEquals("Maria Perez de la Cruz", NombreIdentificacion.extraer(rs));
    }

    @Test
    public void pasaporte() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                r("PASAPORTE / PASSPORT", 300, 20),
                r("APELLIDOS / SURNAME", 300, 100),
                r("RAMIREZ SOTO", 300, 125),
                r("NOMBRES / GIVEN NAMES", 300, 160),
                r("ANA SOFIA", 300, 185));
        assertEquals("Ana Sofia Ramirez Soto", NombreIdentificacion.extraer(rs));
    }

    @Test
    public void sinNombreDevuelveNull() {
        assertNull(NombreIdentificacion.extraer(Arrays.asList(r("HOLA MUNDO", 0, 0), r("12345", 0, 30))));
        assertNull(NombreIdentificacion.extraer(Arrays.asList(r("NOMBRE", 0, 0), r("DOMICILIO", 0, 30))));
    }

    @Test
    public void credencialEscolarConEtiquetaEnElMismoRenglon() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                r("INSTITUTO POLITECNICO NACIONAL", 100, 20),
                r("Nombre: Abraham Gutiérrez Arquieta", 100, 120),
                r("Boleta: 2023630123", 100, 150),
                r("Carrera: Ingeniería en Sistemas", 100, 180));
        assertEquals("Abraham Gutiérrez Arquieta", NombreIdentificacion.extraer(rs));
    }

    @Test
    public void credencialDeTrabajoConEtiquetaArriba() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                r("SECRETARIA DE MOVILIDAD", 100, 20),
                r("NOMBRE DEL EMPLEADO", 100, 120),
                r("LAURA MENDEZ RIOS", 100, 145),
                r("PUESTO: ANALISTA", 100, 180));
        assertEquals("Laura Mendez Rios", NombreIdentificacion.extraer(rs));
    }

    @Test
    public void credencialSinEtiquetaTomaElNombreDestacado() {
        List<NombreIdentificacion.Renglon> rs = Arrays.asList(
                new NombreIdentificacion.Renglon("UNIVERSIDAD AUTONOMA METROPOLITANA", 50, 10, 600, 40),
                new NombreIdentificacion.Renglon("JOSE LUIS", 300, 120, 520, 160),        // letra grande
                new NombreIdentificacion.Renglon("HERNANDEZ CRUZ", 300, 165, 600, 205),
                new NombreIdentificacion.Renglon("ALUMNO", 300, 230, 380, 250),
                new NombreIdentificacion.Renglon("MATRICULA 2181234567", 300, 260, 560, 280));
        assertEquals("Jose Luis Hernandez Cruz", NombreIdentificacion.extraer(rs));
    }
}
