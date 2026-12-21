package com.memegrados.GeoMB;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Qué servicios para en una estación y con qué líneas tiene correspondencia. Lo usan la carta de
 * estación ({@link CartaEstacion}) y los recuadros de servicio sobre el ícono del mapa.
 * <ul>
 *   <li>Mexibús: ordinario (su línea 10X/11X), exprés (la 12X de su línea) y rosa (en las 4 troncales es
 *       exprés: solo donde para su exprés -- servicio rosa propio o "_prefijos: Rosa" del exprés;
 *       L2 y L4 además tienen rosa ordinario: su servicio ordinario trae "color_rosa"). Si los servicios traen "color" (los del letrero oficial: L3 verde/morado/naranja/azul/
 *       rojo), cada uno tiene su propio recuadro con ese color.</li>
 *   <li>Metrobús: no tiene exprés ni rosa; sus "servicios" son las rutas de Horarios que pasan por la
 *       estación (p. ej. "Indios Verdes – Insurgentes").</li>
 *   <li>Mexicable: un solo servicio.</li>
 * </ul>
 */
final class ServiciosEstacion {

    /** Colores de RESPALDO si servicios_mexibus.json no trae color (los oficiales de cada línea vienen ahí). */
    static final int COLOR_EXPRES = 0xFF6B1894;   // Exprés 1 (manual MOVIMEX)
    static final int COLOR_ROSA = 0xFFE275A4;     // Servicio Rosa (manual MOVIMEX)

    /** Un recuadro de servicio: su nombre visible (o null = "Ordinario"/"Exprés"/"Rosa") y color. */
    static final class Marca {
        final int tipo;          // ORDINARIO / EXPRES / ROSA
        final String nombre;     // "Express 1" o null (usar el genérico del tipo)
        final int color;
        Marca(int tipo, String nombre, int color) { this.tipo = tipo; this.nombre = nombre; this.color = color; }
    }
    static final int ORDINARIO = 0, EXPRES = 1, ROSA = 2;
    /** Nombres de las 2 marcas rosas cuando la línea tiene ambas (L2, L4). */
    static final String ROSA_ORDINARIO = "rosa_ordinario", ROSA_EXPRES = "rosa_expres";

    static int oscurecer(int c) {
        int r = (int) (((c >> 16) & 0xFF) * 0.72), g = (int) (((c >> 8) & 0xFF) * 0.72), b = (int) ((c & 0xFF) * 0.72);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    final boolean ordinario, expres, rosa;
    /** Recuadros en orden: ordinario, exprés (uno por servicio con color propio), rosa. */
    final List<Marca> marcas;
    /** Nombres de servicios/rutas concretos que paran ahí ("TR3", "Indios Verdes – Insurgentes"...). */
    final List<String> rutas;
    /** Color de la ruta cuando NO es el de la línea de la estación: recorridos mixtos que pertenecen a
     *  otra línea (RutasMixtas.lineaDuena: C3 en Nápoles va en morado de L2). Sin entrada = color de la línea. */
    final java.util.Map<String, Integer> colorRuta = new java.util.HashMap<>();

    private ServiciosEstacion(List<Marca> marcas, List<String> rutas) {
        boolean o = false, x = false, r = false;
        for (Marca m : marcas) { o |= m.tipo == ORDINARIO; x |= m.tipo == EXPRES; r |= m.tipo == ROSA; }
        this.ordinario = o; this.expres = x; this.rosa = r; this.marcas = marcas; this.rutas = rutas;
    }

    static ServiciosEstacion de(Context ctx, int linea, String nombre) {
        List<Marca> marcas = new ArrayList<>();
        List<String> rutas = new ArrayList<>();
        int colorLinea = colorDe(ctx, linea);
        if (linea >= 100 && linea < 200) {
            boolean esExpres = linea >= 121 && linea <= 124;
            boolean esRamal = linea >= 111 && linea <= 113;
            int ord = esExpres ? linea - 20 : linea;
            boolean ordinario = esRamal || enLinea(ctx, ord, nombre);
            boolean expres = !esRamal && enLinea(ctx, (esExpres ? linea : linea + 20), nombre);
            // Andén propio del exprés (Lechería L2: otro lugar y otro pictograma que el ordinario): ahí
            // solo para el exprés, y en el andén del ordinario no para el exprés.
            if (!esRamal && andenPropioExpres(ctx, ord, nombre)) {
                if (esExpres) ordinario = false; else expres = false;
            }
            int colorOrd = esExpres ? colorDe(ctx, ord) : colorLinea;
            String codigoOrd = null;   // "TR1" en L1
            boolean rosaOrd = false, rosaExp = false, lineaConRosaOrd = false;
            int colorRosa = 0;
            List<Marca> expresCol = new ArrayList<>();
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, esRamal ? 0 : ord)) {
                boolean exp = "express".equals(s.tipo);
                if (exp ? !expres : !ordinario) continue;
                if (!s.paraEn(nombre)) continue;
                if (!exp && s.color != 0) colorOrd = s.color;
                if (!exp && s.codigo != null && !s.codigo.isEmpty()) codigoOrd = s.codigo;
                // Rosa: L3 solo lo tiene EXPRÉS (se marca donde para el exprés); L1 solo ORDINARIO
                // (todas las estaciones, color_rosa del TR1); L2 y L4 tienen los dos.
                if (!exp && s.prefijoRosa && s.colorRosa != 0) {
                    rosaOrd = true;
                    lineaConRosaOrd = true;
                    if (colorRosa == 0) colorRosa = s.colorRosa;
                }
                if (exp && (s.rosa || s.prefijoRosa)) {
                    rosaExp = true;
                    if (s.rosa && s.color != 0) colorRosa = s.color;
                    else if (s.prefijoRosa && s.colorRosa != 0 && colorRosa == 0) colorRosa = s.colorRosa;
                }
                if (exp && !s.rosa && s.color != 0) expresCol.add(new Marca(EXPRES, s.codigo, s.color));
                if (s.codigo != null && !s.codigo.isEmpty() && !rutas.contains(s.codigo)) rutas.add(s.codigo);
            }
            if (ordinario) marcas.add(new Marca(ORDINARIO, codigoOrd, colorOrd));
            if (!expresCol.isEmpty()) marcas.addAll(expresCol);
            else if (expres && !soloRosaExpres(ctx, ord, nombre)) marcas.add(new Marca(EXPRES, null, COLOR_EXPRES));
            int cRosa = colorRosa != 0 ? colorRosa : COLOR_ROSA;
            boolean lineaConRosaExp = false;
            for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, esRamal ? 0 : ord))
                if ("express".equals(s.tipo) && (s.rosa || s.prefijoRosa)) lineaConRosaExp = true;
            if (lineaConRosaOrd && !lineaConRosaExp) {
                if (rosaOrd) marcas.add(new Marca(ROSA, null, cRosa));   // L1: un solo rosa, el ordinario
            } else if (lineaConRosaOrd) {
                // L2 y L4: rosa ORDINARIO (todas) y rosa EXPRÉS (paradas exprés), cada uno con su
                // recuadro; el exprés un tono más oscuro para distinguirlos en el mapa.
                if (rosaOrd) marcas.add(new Marca(ROSA, ROSA_ORDINARIO, cRosa));
                if (rosaExp) marcas.add(new Marca(ROSA, ROSA_EXPRES, oscurecer(cRosa)));
            } else if (rosaExp) {
                marcas.add(new Marca(ROSA, null, cRosa));   // L3: el rosa solo es exprés
            }
            return new ServiciosEstacion(marcas, rutas);
        }
        java.util.Map<String, Integer> colores = new java.util.HashMap<>();
        if (linea < 100) {
            for (Horarios.Ruta r : Horarios.quePasanPor(ctx, linea, nombre)) {
                String t = r.origen + " – " + r.destino + (r.variante != null && !r.variante.isEmpty() ? " (" + r.variante + ")" : "");
                if (!rutas.contains(t)) rutas.add(t);
                int duena = r.mixta ? RutasMixtas.lineaDuena(r.origen, r.destino) : 0;
                if (duena > 0 && duena != linea) colores.put(t, colorDe(ctx, duena));
            }
        }
        marcas.add(new Marca(ORDINARIO, null, colorLinea));
        ServiciosEstacion res = new ServiciosEstacion(marcas, rutas);
        res.colorRuta.putAll(colores);
        return res;
    }

    /** ¿En esta estación el ÚNICO exprés con paradas propias es el rosa? (L3 Calle 6: el exprés
     *  que para ahí es Exprés 3 y el Rosa; si solo parara el rosa, no se marca un exprés general). */
    private static boolean soloRosaExpres(Context ctx, int base, String nombre) {
        boolean hayLista = false, otro = false;
        for (ServiciosMexibus.Svc s : ServiciosMexibus.deLinea(ctx, base)) {
            if (!"express".equals(s.tipo) || s.estaciones.isEmpty()) continue;
            hayLista = true;
            if (!s.rosa && s.paraEn(nombre)) otro = true;
        }
        return hayLista && !otro;
    }

    private static int colorDe(Context ctx, int linea) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        return l != null ? l.color : 0xFF757575;
    }

    private static boolean enLinea(Context ctx, int linea, String nombre) {
        Linea l = GtfsRepository.porNumero(ctx, linea);
        if (l == null) return false;
        String q = clave(nombre);
        for (Estacion e : l.estaciones)
            if (!e.soloMapa && clave(e.nombre).equals(q)) return true;
        return false;
    }

    /** ¿La estación del exprés (12X) con ese nombre es un andén APARTE del ordinario? Se reconoce por su
     *  pictograma: el del exprés no es ninguno de los del ordinario (hoy solo Lechería del L2). */
    static boolean andenPropioExpres(Context ctx, int ord, String nombre) {
        Linea x = GtfsRepository.porNumero(ctx, ord + 20), o = GtfsRepository.porNumero(ctx, ord);
        if (x == null || o == null) return false;
        String q = clave(nombre), icono = null;
        for (Estacion e : x.estaciones) if (clave(e.nombre).equals(q)) { icono = e.icono; break; }
        if (icono == null || icono.isEmpty()) return false;
        for (Estacion e : o.estaciones) if (icono.equals(e.icono)) return false;
        return true;
    }

    /** Nombre comparable entre líneas: sin "MXB ", sin el paréntesis de conexión, normalizado
     *  ("Pantitlán (conexión Metrobús L4)" = "Pantitlán"). */
    static String clave(String nombre) {
        String s = Planificador.sinMxb(nombre == null ? "" : nombre);
        int par = s.indexOf('(');
        return Planificador.norm(par >= 0 ? s.substring(0, par) : s);
    }
}
