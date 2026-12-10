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
    for (rid, sentido), c in uso.items():
        sid, n = c.most_common(1)[0]
        if sid in shapes and len(shapes[sid]) >= 2:
            r = routes.get(rid, {})
            candidatas.append({'route_id': rid, 'sentido': sentido, 'shape_id': sid, 'viajes': n,
                               'nombre': (r.get('route_short_name', '') + ' ' + r.get('route_long_name', '')).strip(),
                               'puntos': shapes[sid]})
    return candidatas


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


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('gtfs')
    ap.add_argument('--aplicar', action='store_true')
    ap.add_argument('--tolerancia', type=float, default=60.0, help='m máx. de una estación al trazo (default 60)')
    ap.add_argument('--json', default=APP_JSON)
    ap.add_argument('--incluir-l1', action='store_true', help='también reemplaza L1, L1A y L1 Exprés')
    a = ap.parse_args()

    cands = cargar_gtfs(a.gtfs)
    print(f'GTFS: {len(cands)} trazos (route_id × sentido)')
    for c in sorted(cands, key=lambda c: (c['route_id'], c['sentido'])):
        print(f"  {c['route_id']:>10} dir {c['sentido']} shape {c['shape_id']:<14} {len(c['puntos']):5} pts "
              f"{longitud(c['puntos'])/1000:6.1f} km  {c['viajes']:4} viajes  {c['nombre']}")

    datos = json.load(open(a.json, encoding='utf-8'))
    cambios = 0
    print('\nEmparejado con mexibus.json:')
    for l in datos['lineas']:
        if l['numero'] not in LINEAS_MEXIBUS:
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
                clave = (round(peor), -orden, prom)   # 1) pasa cerca de todas, 2) sentido de las estaciones
                if mejor is None or clave < mejor[0]:
                    mejor = (clave, peor, prom, c, inv, pts)
        if mejor is None:
            print(f"  {l['numero']} {l['nombre']}: el GTFS no trae trazos → se queda el KML")
            continue
        _, peor, prom, c, inv, pts = mejor
        ok = peor <= a.tolerancia
        actual_peor, _, _ = evaluar(est, [tuple(p) for p in l['ruta']])
        print(f"  {l['numero']} {l['nombre']}: route {c['route_id']} dir {c['sentido']}{' (invertido)' if inv else ''} "
              f"peor {peor:.0f} m, prom {prom:.0f} m (KML actual: peor {actual_peor:.0f} m) → {'USAR' if ok else 'NO (excede tolerancia)'}")
        if not ok:
            continue
        # el otro sentido del mismo route_id, si va por otra calle
        vuelta = None
        for c2 in cands:
            if c2['route_id'] == c['route_id'] and c2['sentido'] != c['sentido']:
                v = c2['puntos']
                sep = separacion_max(v, pts)
                print(f"      otro sentido (dir {c2['sentido']}): separación máx {sep:.0f} m → "
                      f"{'ruta_vuelta propia' if sep > 15 else 'misma calle, sin ruta_vuelta'}")
                if sep > 15:
                    vuelta = v
        if a.aplicar:
            l['ruta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(pts)]
            if vuelta:
                l['ruta_vuelta'] = [[round(p[0], 6), round(p[1], 6)] for p in simplificar(vuelta)]
            else:
                l.pop('ruta_vuelta', None)
            cambios += 1

    if a.aplicar:
        with open(a.json, 'w', encoding='utf-8') as f:
            json.dump(datos, f, ensure_ascii=False, separators=(', ', ': '))
        print(f'\nmexibus.json actualizado: {cambios} líneas con trazo del GTFS.')
    else:
        print('\n(solo reporte; usa --aplicar para escribir mexibus.json)')


if __name__ == '__main__':
    main()
