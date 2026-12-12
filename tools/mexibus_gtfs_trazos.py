#!/usr/bin/env python3
"""Trazos de Mexibús desde un GTFS estático (en lugar de los KML).

Uso:
    python3 tools/mexibus_gtfs_trazos.py GTFS.zip                 # solo reporte, no escribe nada
    python3 tools/mexibus_gtfs_trazos.py GTFS.zip --aplicar       # reescribe ruta/ruta_vuelta en mexibus.json

Qué hace:
  1. Lee routes/trips/shapes (y stops/stop_times si están) del GTFS.
  2. Por cada route_id y direction_id toma el shape más usado por sus viajes.
  3. Empareja cada línea de la app (101–104, 111–113, 121–124; Mexicable 20X NO se toca) con el shape que
     mejor pasa por TODAS sus estaciones (distancia perpendicular de cada estación al trazo).
  4. Con --aplicar: "ruta" = shape en el sentido de las estaciones (de la primera a la última);
     "ruta_vuelta" = el shape del otro sentido SOLO si va por una calle distinta (>15 m en algún tramo).
     Si ninguna candidata deja todas las estaciones a <= --tolerancia m del trazo, esa línea NO se cambia
     y se queda con su trazo actual (KML).

Solo biblioteca estándar. Los números de estación/orden de mexibus.json no se modifican: solo la geometría.
"""
import argparse, csv, io, json, math, os, sys, zipfile
from collections import Counter, defaultdict

APP_JSON = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'assets', 'mexibus.json')
LINEAS_MEXIBUS = {101, 102, 103, 104, 111, 112, 113, 121, 122, 123, 124}
# L1, L1A y L1 Exprés ya traen trazo por SENTIDO (ida/vuelta por calles distintas, también en sublineas.json
# como L101-/L111-/L121-ida|vuelta, que usa el Planificador). No se tocan salvo --incluir-l1.
YA_POR_SENTIDO = {101, 111, 121}
EXPRES = {121, 122, 123, 124}
# Se dibuja el trazo del contraflujo (ruta_vuelta) si el otro sentido se separa más que esto en algún
# punto: L1/L1A van por calles distintas, y en L2/L4 cada sentido va por su propio carril de la avenida.
SEP_VUELTA_M = 15


# ---------- geometría ----------
def _xy(p, lat0):
    return (math.radians(p[1]) * 6371000 * math.cos(math.radians(lat0)), math.radians(p[0]) * 6371000)


def dist_m(a, b):
    lat0 = (a[0] + b[0]) / 2
    ax, ay = _xy(a, lat0); bx, by = _xy(b, lat0)
    return math.hypot(ax - bx, ay - by)


def proyectar(p, linea):
    """(distancia perpendicular m, avance m sobre la línea) del punto p al trazo."""
    lat0 = p[0]
    px, py = _xy(p, lat0)
    mejor, avance, acum = float('inf'), 0.0, 0.0
    for a, b in zip(linea, linea[1:]):
        ax, ay = _xy(a, lat0); bx, by = _xy(b, lat0)
        dx, dy = bx - ax, by - ay
        l2 = dx * dx + dy * dy
        t = 0.0 if l2 == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / l2))
        d = math.hypot(px - (ax + t * dx), py - (ay + t * dy))
        if d < mejor:
            mejor, avance = d, acum + t * math.sqrt(l2)
        acum += math.sqrt(l2)
    return mejor, avance


def longitud(linea):
    return sum(dist_m(a, b) for a, b in zip(linea, linea[1:]))


def simplificar(pts, tol=2.0):
    """Douglas-Peucker en metros (tol pequeño: solo quita puntos colineales del GTFS)."""
    if len(pts) < 3:
        return pts
    keep = [False] * len(pts); keep[0] = keep[-1] = True
    pila = [(0, len(pts) - 1)]
    while pila:
        i, j = pila.pop()
        dmax, k = 0.0, -1
        for m in range(i + 1, j):
            d, _ = proyectar(pts[m], [pts[i], pts[j]])
            if d > dmax:
                dmax, k = d, m
        if dmax > tol:
            keep[k] = True
            pila += [(i, k), (k, j)]
    return [p for p, q in zip(pts, keep) if q]


def separacion_max(a, b, paso=25):
    """Máxima distancia de puntos de 'a' (cada ~paso m) al trazo 'b' (Hausdorff dirigido aprox.)."""
    peor = 0.0
    for p in a[::max(1, len(a) // 400)]:
        peor = max(peor, proyectar(p, b)[0])
    return peor


# ---------- GTFS ----------
def leer_csv(z, nombre):
    try:
        with z.open(nombre) as f:
            return list(csv.DictReader(io.TextIOWrapper(f, encoding='utf-8-sig')))
    except KeyError:
        return []


def cargar_gtfs(ruta_zip):
    z = zipfile.ZipFile(ruta_zip)
    routes = {r['route_id']: r for r in leer_csv(z, 'routes.txt')}
    trips = leer_csv(z, 'trips.txt')
    shapes = defaultdict(list)
    for r in leer_csv(z, 'shapes.txt'):
        shapes[r['shape_id']].append((int(r['shape_pt_sequence']), float(r['shape_pt_lat']), float(r['shape_pt_lon'])))
    shapes = {k: [(la, lo) for _, la, lo in sorted(v)] for k, v in shapes.items()}
    uso = defaultdict(Counter)   # (route_id, direction) -> Counter(shape_id)
    for t in trips:
        if t.get('shape_id'):
            uso[(t['route_id'], t.get('direction_id', '') or '0')][t['shape_id']] += 1
    candidatas = []
    if not trips:
        # GTFS sin trips.txt (exportado solo con trazos): cada shape es una candidata; su "route_id"
        # es el propio shape y el sentido de vuelta se busca por cercanía a las estaciones (ver main).
        for sid, pts in shapes.items():
            if len(pts) >= 2:
                candidatas.append({'route_id': sid, 'sentido': '-', 'shape_id': sid, 'viajes': 0,
                                   'nombre': '(sin trips.txt)', 'puntos': pts, 'suelto': True})
        return candidatas
    for (rid, sentido), c in uso.items():
        sid, n = c.most_common(1)[0]
        if sid in shapes and len(shapes[sid]) >= 2:
            r = routes.get(rid, {})
            candidatas.append({'route_id': rid, 'sentido': sentido, 'shape_id': sid, 'viajes': n,
                               'nombre': (r.get('route_short_name', '') + ' ' + r.get('route_long_name', '')).strip(),
                               'puntos': shapes[sid]})
    return candidatas


def tramo(linea, a0, a1):
    """Pedazo de 'linea' entre los avances a0 < a1 (m), con los puntos de corte interpolados."""
    out, acum = [], 0.0
    for p, q in zip(linea, linea[1:]):
        l = dist_m(p, q)
        if l > 0 and acum + l >= a0 and acum <= a1:
            t0, t1 = max(0.0, (a0 - acum) / l), min(1.0, (a1 - acum) / l)
            for t in (t0, t1):
                pt = (p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t)
                if not out or dist_m(out[-1], pt) > 0.01:
                    out.append(pt)
        acum += l
    return out


def armar_con_ramales(est, troncal, cands, radio=40.0, largo_max=600.0):
    """Trazo de un exprés que comparte la troncal del ordinario pero tiene andenes propios en sus
    terminales (L2 Exprés: Ecatepec y Lechería). Toma la troncal SOLO entre donde empiezan y terminan
    sus ramales cortos del GTFS (shapes de < largo_max m que pasan a < radio m de la terminal), y los
    pega en sus extremos. Sin ramal en una terminal, corta la troncal en la proyección de la estación."""
    ini, fin = (est[0]['lat'], est[0]['lon']), (est[-1]['lat'], est[-1]['lon'])
    if proyectar(ini, troncal)[1] > proyectar(fin, troncal)[1]:
        troncal = troncal[::-1]
    av = lambda p: proyectar(p, troncal)[1]
    cortos = [c['puntos'] for c in cands if longitud(c['puntos']) < largo_max]
    def ramales(terminal):
        return [r for r in cortos if proyectar(terminal, r)[0] <= radio]
    # Los ramales se quedan en su sentido de viaje del GTFS (no se invierten) y se encadenan primero el
    # que SALE de la troncal y luego el que regresa a ella (Lechería: entrada al andén + salida).
    def cadena(rs):
        return [p for r in sorted(rs, key=lambda r: proyectar(r[0], troncal)[0]) for p in r]
    cabeza = cadena(ramales(ini))
    a0 = av(cabeza[-1]) if cabeza else av(ini)
    # fin: primero el que SALE de la troncal (su inicio está sobre ella), luego el que regresa
    cola = cadena(ramales(fin))
    a1 = av(cola[0]) if cola else av(fin)
    return cabeza + tramo(troncal, a0, a1) + cola


# Ramales del exprés asignados A MANO por sentido (confirmado por el usuario, dic-2026). Cada pieza es
# (shape_id, desde, hasta) = slice de los puntos del shape; hasta=None llega al final. "inicio" va antes
# de la troncal y "fin" después. En L2 Exprés el retorno de Ecatepec (corto 1) es UN solo shape que se
# reparte: la primera mitad (puntos 0-6, hasta la vuelta en 19.61098,-99.05882) cierra el sentido
# Lechería → Ecatepec y la segunda (6-14) abre Ecatepec → Lechería. En Lechería, corto 2 es la llegada
# (Ecatepec → Lechería) y corto 3 la salida (Lechería → Ecatepec).
RAMALES_POR_SENTIDO = {
    122: {
        'ida':    {'inicio': [('shape-mxigrthy-2', 6, None)], 'fin': [('shape-mxigtx3z-5', 0, None)]},
        'vuelta': {'inicio': [('shape-mxigut99-6', 0, None)], 'fin': [('shape-mxigrthy-2', 0, 7)]},
    },
}


def armar_explicito(est, troncal, cands, cfg):
    """Como armar_con_ramales, pero con los ramales de cada extremo fijados en RAMALES_POR_SENTIDO.
    'est' va en el orden del sentido que se arma (ida: tal cual; vuelta: invertidas)."""
    por_id = {c['shape_id']: c['puntos'] for c in cands}
    def piezas(lst):
        out = []
        for sid, a, b in lst:
            if sid not in por_id:
                return None
            out += por_id[sid][a:b]
        return out
    cabeza, cola = piezas(cfg['inicio']), piezas(cfg['fin'])
    if cabeza is None or cola is None:
        return None
    ini, fin = (est[0]['lat'], est[0]['lon']), (est[-1]['lat'], est[-1]['lon'])
    if proyectar(ini, troncal)[1] > proyectar(fin, troncal)[1]:
        troncal = troncal[::-1]
    av = lambda q: proyectar(q, troncal)[1]
    return cabeza + tramo(troncal, av(cabeza[-1]), av(cola[0])) + cola


# ---------- emparejar ----------
def evaluar(estaciones, puntos):
    """(peor distancia, promedio, pares en orden) de las estaciones contra un shape. Los circuitos
    (L2A, L3A: ida y vuelta por la misma calle o lazo) no avanzan siempre hacia adelante, así que el
    orden solo decide el SENTIDO del trazo, no si la candidata sirve."""
    ds, av = [], []
    for e in estaciones:
        d, a = proyectar((e['lat'], e['lon']), puntos)
        ds.append(d); av.append(a)
    crec = sum(1 for x, y in zip(av, av[1:]) if y >= x)
    return max(ds), sum(ds) / len(ds), crec


CORTOS = {'Universidad Mexiquense del Bicentenario': 'UMB Tecámac', 'Terminal de Pasajeros': 'AIFA'}
CIRCUITOS = {112, 113}

# Trazos fijos por línea (shape de ida, shape de vuelta), confirmados a mano. L3 y L3 Exprés: el
# sentido Pantitlán → Chimalhuacán no entra a Acuitlapilco (lo hace el retorno de abajo), así que
# la búsqueda normal lo descartaría. L3A es un circuito: sus dos shapes se unen en uno solo.
TRAZOS_FIJOS = {
    103: ('shape-mxiln73e-8', 'shape-mxjm65rg-4'),
    123: ('shape-mxiln73e-8', 'shape-mxjm65rg-4'),
    113: ('shape-mxjq4c9j-8+shape-mxjqe1mz-9', None),
}

# Retornos de servicios que terminan a media línea (Linea.retornos en la app): solo se dibujan.
RETORNOS = {
    103: [(None, 'Acuitlapilco', 'shape-mxjm8vmh-5')],
    123: [('Express 1', 'Acuitlapilco', 'shape-mxjm8vmh-5'), ('Express 3', 'Rayito de Sol', 'shape-mxjmb54p-6')],
    121: [('TR4', 'Central de Abastos', 'shape-mxjqvb00-10')],
}


def aplicar_fijos(datos, cands, solo):
    """Pone TRAZOS_FIJOS y RETORNOS de las líneas en `solo` (todas si está vacío) cuyos shapes
    vengan en el GTFS. Devuelve las líneas tocadas."""
    sh = {c['shape_id']: [list(p) for p in c['puntos']] for c in cands}
    def armar(clave):
        partes = [sh.get(k) for k in clave.split('+')]
        if any(x is None for x in partes):
            return None
        res = list(partes[0])
        for x in partes[1:]:
            res += x
        return res
    tocadas = []
    for l in datos['lineas']:
        n = l['numero']
        if solo and n not in solo:
            continue
        if n in TRAZOS_FIJOS:
            ida, vta = TRAZOS_FIJOS[n]
            r = armar(ida)
            if r:
                l['ruta'] = r
                v = armar(vta) if vta else None
                if v:
                    l['ruta_vuelta'] = v
                else:
                    l.pop('ruta_vuelta', None)
                tocadas.append(n)
        if n in RETORNOS:
            ret = []
            for svc, parada, k in RETORNOS[n]:
                if k in sh:
                    x = {'parada': parada, 'ruta': sh[k]}
                    if svc:
                        x = {'servicio': svc, **x}
                    ret.append(x)
            if ret:
                l['retornos'] = ret
                if n not in tocadas:
                    tocadas.append(n)
    return tocadas


def nombre_corto(n):
    n = n.replace('MXB ', '').replace('MXC ', '').split(' (')[0].strip()
    return CORTOS.get(n, n)


def normalizar_sentidos(datos):
    """Deja cada trazo en el orden de su sentido de viaje y le pone nombre ("La Raza → UMB Tecámac").

    - "ruta" va de la primera a la última estación de la línea (no se toca si ya es así).
    - "ruta_vuelta" va al revés: de la última a la primera. Si quedó guardada en el mismo orden que
      "ruta" (pasó en L2), se invierte. El Planificador elige entre las dos según el sentido del viaje.
    - "sentido" / "sentido_vuelta": nombre de cada sentido (solo informativo; la app los ignora).
    Devuelve la lista de líneas cuyo trazo de vuelta se invirtió.
    """
    invertidas = []
    for l in datos['lineas']:
        if l['numero'] >= 200 or len(l.get('ruta') or []) < 2 or len(l['estaciones']) < 2:
            continue
        e0, e1 = l['estaciones'][0], l['estaciones'][-1]
        p0, p1 = (e0['lat'], e0['lon']), (e1['lat'], e1['lon'])
        ruta = [tuple(q) for q in l['ruta']]
        if l['numero'] not in CIRCUITOS and proyectar(p0, ruta)[1] > proyectar(p1, ruta)[1]:
            l['ruta'] = l['ruta'][::-1]
        a, b = nombre_corto(e0['n']), nombre_corto(e1['n'])
        orden = {}
        for k, v in l.items():
            if k == 'ruta':
                orden['sentido'] = f'{a} → {b}' + (' (circuito)' if l['numero'] in CIRCUITOS else '')
                if l.get('ruta_vuelta'):
                    orden['sentido_vuelta'] = f'{b} → {a}'
            if k not in ('sentido', 'sentido_vuelta'):
                orden[k] = v
        rv = orden.get('ruta_vuelta')
        if rv:
            rvt = [tuple(q) for q in rv]
            if proyectar(p1, rvt)[1] > proyectar(p0, rvt)[1]:
                orden['ruta_vuelta'] = rv[::-1]
                invertidas.append(l['numero'])
        l.clear(); l.update(orden)
    return invertidas


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('gtfs', nargs='?', help='zip del GTFS (no hace falta con --sentidos)')
    ap.add_argument('--aplicar', action='store_true')
    ap.add_argument('--tolerancia', type=float, default=60.0, help='m máx. de una estación al trazo (default 60)')
    ap.add_argument('--json', default=APP_JSON)
    ap.add_argument('--incluir-l1', action='store_true', help='también reemplaza L1, L1A y L1 Exprés')
    ap.add_argument('--solo', default='', help='números de línea a tocar, p. ej. 101,111,102,112,104 '
                    '(sus exprés 12X entran con su ordinaria); vacío = todas')
    ap.add_argument('--sentidos', action='store_true',
                    help='solo ordena y nombra los sentidos de los trazos que ya tiene mexibus.json')
    a = ap.parse_args()

    if a.sentidos:
        with open(a.json, encoding='utf-8') as f:
            datos = json.load(f)
        inv = normalizar_sentidos(datos)
        for l in datos['lineas']:
            if 'sentido' in l:
                print(f"  {l['numero']}: {l['sentido']}" + (f"  |  {l['sentido_vuelta']}" if 'sentido_vuelta' in l else ''))
        print('vuelta invertida en:', inv or 'ninguna')
        with open(a.json, 'w', encoding='utf-8') as f:
            json.dump(datos, f, ensure_ascii=False, separators=(', ', ': '))
        return
    if not a.gtfs:
        ap.error('falta el zip del GTFS')

    solo = {int(x) for x in a.solo.split(',') if x.strip()}
    cands = cargar_gtfs(a.gtfs)
    print(f'GTFS: {len(cands)} trazos (route_id × sentido)')
    for c in sorted(cands, key=lambda c: (c['route_id'], c['sentido'])):
        print(f"  {c['route_id']:>10} dir {c['sentido']} shape {c['shape_id']:<14} {len(c['puntos']):5} pts "
              f"{longitud(c['puntos'])/1000:6.1f} km  {c['viajes']:4} viajes  {c['nombre']}")

    datos = json.load(open(a.json, encoding='utf-8'))
    sub_path = os.path.join(os.path.dirname(os.path.abspath(a.json)), 'sublineas.json')
    subs = json.load(open(sub_path, encoding='utf-8')) if os.path.exists(sub_path) else []
    cambios = 0
    vueltas = {}     # número → trazo del otro sentido (en su sentido de viaje)
    troncales = {}   # número → trazo ya elegido (orientado a sus estaciones), para armar el exprés
    print('\nEmparejado con mexibus.json:')
    for l in datos['lineas']:
        if l['numero'] not in LINEAS_MEXIBUS:
            continue
        if solo and l['numero'] not in solo and (l['numero'] - 20) not in solo:
            continue
        if l['numero'] in YA_POR_SENTIDO and not a.incluir_l1:
            print(f"  {l['numero']} {l['nombre']}: ya tiene trazo por sentido → no se toca (usa --incluir-l1)")
            continue
        est = l['estaciones']
        mejor = None
        for c in cands:
            for inv in (False, True):
                pts = c['puntos'][::-1] if inv else c['puntos']
                peor, prom, orden = evaluar(est, pts)
                # 1) pasa cerca de todas las estaciones; 2) el shape YA va en el sentido de las estaciones
                # (sin invertirlo): cada sentido circula por su propio carril, así que invertir el del
                # otro sentido lo dejaría sobre el carril contrario (pasó en L2 sobre la López Portillo);
                # 3) orden de las estaciones; 4) distancia promedio.
                clave = (0 if peor <= a.tolerancia else round(peor), inv, -orden, prom)
                if mejor is None or clave < mejor[0]:
                    mejor = (clave, peor, prom, c, inv, pts)
        if mejor is None:
            print(f"  {l['numero']} {l['nombre']}: el GTFS no trae trazos → se queda el KML")
            continue
        circuito = False
        if mejor[1] > a.tolerancia and len(cands) <= 40:
            # Circuito partido en 2 shapes (L2A: cada mitad del lazo es un shape): prueba la unión de 2.
            for c1 in cands:
                for c2 in cands:
                    if c1 is c2:
                        continue
                    for i1 in (False, True):
                        for i2 in (False, True):
                            p1 = c1['puntos'][::-1] if i1 else c1['puntos']
                            p2 = c2['puntos'][::-1] if i2 else c2['puntos']
                            if dist_m(p1[-1], p2[0]) > 150:
                                continue          # las mitades deben tocarse
                            pts = p1 + p2
                            peor, prom, orden = evaluar(est, pts)
                            clave = (round(peor), -orden, prom)
                            if clave < mejor[0]:
                                mejor = (clave, peor, prom, {**c1, 'shape_id': c1['shape_id'] + '+' + c2['shape_id'],
                                                             'suelto': False, 'route_id': c1['route_id'] + '+' + c2['route_id']},
                                         False, pts)
                                circuito = True
        _, peor, prom, c, inv, pts = mejor
        ok = peor <= a.tolerancia
        actual_peor, _, _ = evaluar(est, [tuple(p) for p in l['ruta']])
        print(f"  {l['numero']} {l['nombre']}: route {c['route_id']} dir {c['sentido']}{' (invertido)' if inv else ''} "
              f"peor {peor:.0f} m, prom {prom:.0f} m (KML actual: peor {actual_peor:.0f} m) → {'USAR' if ok else 'NO (excede tolerancia)'}")
        if not ok and l['numero'] in EXPRES and (l['numero'] - 20) in troncales:
            cfg = RAMALES_POR_SENTIDO.get(l['numero'])
            pts = (cfg and armar_explicito(est, troncales[l['numero'] - 20], cands, cfg['ida'])) \
                or armar_con_ramales(est, troncales[l['numero'] - 20], cands)
            peor, prom, _ = evaluar(est, pts)
            ok = peor <= a.tolerancia
            c, inv, circuito = {'suelto': False, 'shape_id': 'troncal-ramales', 'route_id': '-'}, False, True
            print(f"      troncal del ordinario + ramales en sus terminales: peor {peor:.0f} m, prom {prom:.0f} m "
                  f"→ {'USAR' if ok else 'NO'}")
        if not ok:
            continue
        troncales[l['numero']] = pts
        es_ramales = c.get('shape_id') == 'troncal-ramales'
        # el otro sentido del mismo route_id, si va por otra calle
        vuelta = None
        vuelta_sentido = None   # el otro sentido tal cual (orientado en su sentido de viaje)
        if es_ramales and vueltas.get(l['numero'] - 20):
            # contraflujo del exprés: la vuelta del ordinario, también cortada y con los ramales pegados
            cfg = RAMALES_POR_SENTIDO.get(l['numero'])
            vuelta = (cfg and armar_explicito(est[::-1], vueltas[l['numero'] - 20], cands, cfg['vuelta'])) \
                or armar_con_ramales(est[::-1], vueltas[l['numero'] - 20], cands)
            pv, _, _ = evaluar(est[::-1], vuelta)
            print(f"      contraflujo: troncal de vuelta del ordinario + ramales, peor {pv:.0f} m")
        elif circuito:
            if '+' in c['shape_id']:
                print('      circuito de 2 shapes unidos (sin ruta_vuelta)')
        elif c.get('suelto'):
            # sin trips.txt: la vuelta es el OTRO shape que mejor pasa por las estaciones en orden inverso
            mv = None
            for c2 in cands:
                if c2 is c:
                    continue
                pv, prv, ov = evaluar(est[::-1], c2['puntos'])
                k = (round(pv), -ov, prv)
                if mv is None or k < mv[0]:
                    mv = (k, pv, c2)
            if mv and mv[1] <= a.tolerancia:
                v = mv[2]['puntos']; sep = separacion_max(v, pts)
                print(f"      vuelta: shape {mv[2]['shape_id']} peor {mv[1]:.0f} m, separación máx {sep:.0f} m → "
                      f"{'ruta_vuelta propia' if sep > SEP_VUELTA_M else 'misma calle, sin ruta_vuelta'}")
                if sep > SEP_VUELTA_M:
                    vuelta = v
                vuelta_sentido = v
            else:
                print('      vuelta: ningún otro shape pasa por todas las estaciones → sin ruta_vuelta')
        for c2 in ([] if c.get('suelto') else cands):
            if c2['route_id'] == c['route_id'] and c2['sentido'] != c['sentido']:
                v = c2['puntos']
                sep = separacion_max(v, pts)
                print(f"      otro sentido (dir {c2['sentido']}): separación máx {sep:.0f} m → "
                      f"{'ruta_vuelta propia' if sep > SEP_VUELTA_M else 'misma calle, sin ruta_vuelta'}")
                if sep > SEP_VUELTA_M:
                    vuelta = v
        if vuelta_sentido is not None:
            vueltas[l['numero']] = vuelta_sentido
        if a.aplicar:
            l['ruta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(pts)]
            if vuelta:
                l['ruta_vuelta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(vuelta)]
            else:
                l.pop('ruta_vuelta', None)
            cambios += 1
            # Líneas con trazo por sentido en sublineas.json (L101/L111/L121-ida|vuelta, las usa el
            # Planificador): se reemplazan por los 2 shapes del GTFS, cada uno en su sentido de viaje.
            if l['numero'] in YA_POR_SENTIDO and vuelta_sentido is not None:
                ida_gtfs = pts[::-1] if inv else pts      # el shape tal como viene (sentido de viaje)
                sub = {x['clave']: x for x in subs}
                k_ida, k_vta = f"L{l['numero']}-ida", f"L{l['numero']}-vuelta"
                if k_ida in sub and k_vta in sub:
                    a0 = sub[k_ida]['ruta'][0]
                    par = (ida_gtfs, vuelta_sentido)
                    if dist_m(vuelta_sentido[0], a0) < dist_m(ida_gtfs[0], a0):
                        par = (vuelta_sentido, ida_gtfs)   # conserva la convención de qué sentido es "ida"
                    sub[k_ida]['ruta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(par[0])]
                    sub[k_vta]['ruta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(par[1])]
                    print(f"      sublineas.json: {k_ida}/{k_vta} actualizados")

    if a.aplicar:
        fijas = aplicar_fijos(datos, cands, solo)
        if fijas:
            print('trazos fijos / retornos puestos en:', fijas)
        inv = normalizar_sentidos(datos)
        if inv:
            print('vuelta puesta en su sentido de viaje en:', inv)
        with open(a.json, 'w', encoding='utf-8') as f:
            json.dump(datos, f, ensure_ascii=False, separators=(', ', ': '))
        if subs:
            with open(sub_path, 'w', encoding='utf-8') as f:
                json.dump(subs, f, ensure_ascii=False, separators=(', ', ': '))
        print(f'\nmexibus.json actualizado: {cambios} líneas con trazo del GTFS.')
    else:
        print('\n(solo reporte; usa --aplicar para escribir mexibus.json)')


if __name__ == '__main__':
    main()
