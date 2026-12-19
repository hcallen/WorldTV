"""
Makes app/src/main/assets/timezones.json: the time zones inside the countries that span several, for the globe.

    python3 -I tools/globe_timezones.py <folder with shapely> <folder with Natural Earth's files> <countries.json> <out> [<timezones-now.geojson zip> [US,CA,...]]

From Natural Earth (public domain, github.com/nvkelso/natural-earth-vector, geojson/): ne_10m_admin_1_states_provinces
and, for states and provinces that lie in two zones, ne_10m_time_zones. With the last argument the result is compared
with timezone-boundary-builder's zones (OpenStreetMap's); nothing of those goes into the file. Countries given
after it are the only ones made and compared: give /dev/null as <out> then. Needs time zone data from 2026f on.

Each country: its zones, the main one (which the whole country is filled with first) first and without rings, the others
with theirs, a number for a whole ring of the country's in countries.json; x, y and r are where a time is written and how
large the zone is, in degrees; l are the borders between zones, each after the numbers of the two it is
between. Coordinates are in hundredths of a degree, as there.
A zone with no summer time is given by its hours (GMT-07:00), so that it is right on a TV that doesn't know of the latest
changes to the rules; the others by name, those with the same clock all year as one.
"""
import sys
sys.path.insert(0, sys.argv[1])
import json, math, zipfile, datetime
from zoneinfo import ZoneInfo
import shapely
from shapely.geometry import shape, Polygon, MultiPolygon, Point, box
from shapely.ops import unary_union, linemerge

NE, COUNTRIES, OUT = sys.argv[2], sys.argv[3], sys.argv[4]
NY, CH, DN, LA = 'America/New_York', 'America/Chicago', 'America/Denver', 'America/Los_Angeles'
TO, HX = 'America/Toronto', 'America/Halifax'
YA, VL, MG = 'Asia/Yakutsk', 'Asia/Vladivostok', 'Asia/Magadan'

def many(table):
    return {code: zone for zone, codes in table.items() for code in codes.split()}

US = {-5: NY, -6: CH, -7: DN, -8: LA}
# The main zone, then states and provinces in others: a zone, or {Natural Earth's hours from UTC: zone} for one in two.
PLAN = {
    'US': (NY, {**many({CH: 'AL AR IA IL LA MN MO MS OK WI', DN: 'CO MT NM UT WY', LA: 'CA WA NV', 'America/Phoenix': 'AZ',
                        'Pacific/Honolulu': 'HI'}),
                **{s: US for s in 'FL IN KY MI TN KS ND NE SD TX ID OR'.split()}, 'AK': {-9: 'America/Anchorage', -10: 'America/Adak'}}),
    # In 2026 Alberta, Manitoba and their neighbours that keep their time gave up changing their clocks; Nunavut didn't.
    'CA': (TO, {**many({HX: 'NS NB PE', 'America/Winnipeg': 'MB', 'America/Regina': 'SK', 'America/Edmonton': 'AB NT', 'America/Whitehorse': 'YT',
                        'America/Vancouver': 'BC'}),
                'NL': {-3.5: 'America/St_Johns', -4: HX}, 'QC': {-5: TO, -4: 'America/Puerto_Rico'}, 'ON': {-5: TO, -6: 'America/Winnipeg'},
                'NU': {-5: TO, -6: CH, -7: DN}}),
    'MX': ('America/Mexico_City', many({'America/Tijuana': 'BCN', 'America/Hermosillo': 'SON', 'America/Mazatlan': 'BCS SIN NAY', 'America/Cancun': 'ROO'})),
    'BR': ('America/Sao_Paulo', many({'America/Manaus': 'MT MS RO RR AM', 'America/Rio_Branco': 'AC'})),
    # Natural Earth's hours are those of 2012, one more than since.
    'RU': ('Europe/Moscow', {**many({'Europe/Kaliningrad': 'KGD', 'Europe/Samara': 'SAM AST ULY SAR UD', 'Asia/Yekaterinburg': 'BA CHE KGN KHM ORE PER SVE TYU YAN',
                                     'Asia/Omsk': 'OMS', 'Asia/Krasnoyarsk': 'AL ALT KEM KK KYA NVS TOM TY', 'Asia/Irkutsk': 'BU IRK', YA: 'AMU ZAB',
                                     VL: 'KHA PRI YEV', MG: 'MAG SAK', 'Asia/Kamchatka': 'CHU KAM'}), 'SA': {10: YA, 11: VL, 12: MG}}),
    'AU': ('Australia/Sydney', many({'Australia/Perth': 'WA', 'Australia/Darwin': 'NT', 'Australia/Adelaide': 'SA', 'Australia/Brisbane': 'QLD'})),
    'ID': ('Asia/Jakarta', many({'Asia/Makassar': 'BA NB NT KI KS SA ST SN SG SR GO', 'Asia/Jayapura': 'MA MU PA PB'})),
    'MN': ('Asia/Ulaanbaatar', many({'Asia/Hovd': '043 046 071'})),
    'CD': ('Africa/Kinshasa', many({'Africa/Lubumbashi': 'KA KE KW MA NK OR SK'})),
    'CL': ('America/Santiago', many({'America/Punta_Arenas': 'MA AI'})),
    'EC': ('America/Guayaquil', many({'Pacific/Galapagos': 'W'})),
    'ES': ('Europe/Madrid', many({'Atlantic/Canary': 'GC TF'})),
    'PT': ('Europe/Lisbon', many({'Atlantic/Azores': '20'})),
    'GL': ('America/Godthab', many({'America/Thule': 'Pituffik'})),
    'NZ': ('Pacific/Auckland', many({'Pacific/Chatham': 'CIT'})),
    'PG': ('Pacific/Port_Moresby', many({'Pacific/Bougainville': 'NSB'})),
}
SIMPLER = 0.08  # degrees
LEAST = 0.02    # square degrees: smaller crumbs of a zone are left out, but for islands, which are whole rings

def read(name):
    return json.load(open(f'{NE}/{name}.geojson'))['features']

def polygons(g):
    if g.is_empty: return []
    if g.geom_type == 'Polygon': return [g]
    return [p for x in getattr(g, 'geoms', []) for p in polygons(x)]

def whole(gs):
    return MultiPolygon(polygons(unary_union([p for g in gs for p in polygons(shapely.make_valid(g))])))

countries = json.load(open(COUNTRIES))
order = [c['c'] for c in countries]
def ring(p): return Polygon([(p[i] / 100, p[i + 1] / 100) for i in range(0, len(p), 2)])
land = {c['c']: whole([ring(p) for p in c['p'] if len(p) >= 6]) for c in countries}
entry_rings = {c['c']: [ring(p) if len(p) >= 6 else Polygon() for p in c['p']] for c in countries}
states = {}
for f in read('ne_10m_admin_1_states_provinces'):
    p = f['properties']
    country, _, code = (p['iso_3166_2'] or '').partition('-')
    if p['iso_a2'] not in PLAN or f['geometry'] is None: continue
    if p['iso_a2'] == 'GL' and code == 'UO': code = p['name']
    if country != p['iso_a2']: code = '?'
    states.setdefault(p['iso_a2'], []).append((code, shape(f['geometry'])))
hours = {}
for f in read('ne_10m_time_zones'): hours.setdefault(f['properties']['zone'], []).append(shape(f['geometry']))
hours = {h: whole(g) for h, g in hours.items()}

DAYS = [datetime.datetime(2026, m, 15, 12, tzinfo=datetime.timezone.utc) for m in (12, 7)]
def clock(zone):
    if zone.startswith('GMT'): return (int(zone[3:6]) + int(zone[3] + zone[7:]) / 60,) * 2
    return tuple(d.astimezone(ZoneInfo(zone)).utcoffset().total_seconds() / 3600 for d in DAYS)
def fixed(hours):
    return 'GMT%s%02d:%02d' % ('-' if hours < 0 else '+', abs(hours), abs(hours) * 60 % 60)

if clock('America/Winnipeg')[0] != clock('America/Winnipeg')[1]: sys.exit('Time zone data from before 2026f: pip install -U tzdata')

def split(country):
    """The country's own land, as countries.json has it, shared out among its zones."""
    main, plan = PLAN[country]
    shares = {}
    for code, g in states[country]:
        g = shapely.make_valid(g)
        zone = plan.get(code, main)
        if isinstance(zone, str):
            shares.setdefault(zone, []).append(g)
            continue
        rest = g
        for h, z in zone.items():
            part = g.intersection(hours[h])
            shares.setdefault(z, []).append(part)
            rest = rest.difference(part)
        for p in polygons(rest):  # where its coast and the zones' differ
            shares[min(zone.items(), key=lambda hz: hours[hz[0]].distance(p.representative_point()))[1]].append(p)
    for zone, where in BESIDES.get(country, {}).items():  # parts of states that Natural Earth has no line for
        for z in list(shares): shares[z] = [whole(shares[z]).difference(where)]
        shares.setdefault(zone, []).append(whole([g for _, g in states[country]]).intersection(where))
    same = {}
    shares = {main: shares.pop(main, []), **shares}  # the main one's name is kept
    for z, g in list(shares.items()):  # zones with the same clock all year are one
        known = same.setdefault(clock(z), z if clock(z)[0] != clock(z)[1] else fixed(clock(z)[0]))
        shares[z] = []
        shares.setdefault(known, [])
        shares[known] = shares[known] + g
    shares = {z: g for z, g in shares.items() if g}
    main = same[clock(main)]
    zones = [z for z in shares]
    flat = shapely.coverage_simplify([whole(shares[z]) for z in zones], SIMPLER)
    shares = {z: whole([g]) for z, g in zip(zones, flat)}
    out, rings = {z: [] for z in zones}, {z: [] for z in zones}
    left = []
    for k, p in enumerate(entry_rings[country]):  # an island, or a mainland, all in one zone is that whole ring
        g = whole([p])
        if g.is_empty: continue
        size = {z: g.intersection(shares[z]).area for z in zones}
        z = max(size, key=size.get)
        if size[z] == 0: z = min(zones, key=lambda z: shares[z].distance(g))
        if size[z] >= 0.995 * sum(size.values()):
            out[z].append(g)
            rings[z].append(k)
        else:
            left.append(g)
    left = whole(left)
    cut = {z: [] for z in zones}
    for z in zones:
        cut[z].append(left.intersection(shares[z]))
        left = left.difference(shares[z])
    for reach in (0.03, 0.06, 0.12, 0.25, 0.5, 1, 2, 4):  # what no state covers goes to the nearest
        for z in zones:
            near = left.intersection(shares[z].buffer(reach))
            cut[z].append(near)
            left = left.difference(near)
    cut = {z: whole(g) for z, g in cut.items()}
    return main, {z: whole(out[z] + [cut[z]]) for z in zones}, cut, rings

US_LAND = land['US']
BESIDES = {
    'AU': {'Australia/Adelaide': box(140.9, -32.4, 142.1, -31.4)},  # Broken Hill
    'BR': {'America/Rio_Branco': Polygon([(-69.94, -4.23), (-67.53, -9.59), (-67.53, -12), (-75, -12), (-75, -4.23)])},  # west of Tabatinga to Porto Acre
    'CA': {'America/Panama': box(-88, 61.8, -79.8, 66),  # Southampton Island
           'America/Edmonton': whole([g for c, g in states['CA'] if c == 'BC']).intersection(hours[-7]).intersection(box(-120, 48, -110, 54))},  # the Kootenays
    'CL': {'Pacific/Easter': box(-115, -30, -100, -20)},
    'MX': {DN: US_LAND.buffer(0.8).intersection(box(-109.1, 30, -104.9, 32)), CH: US_LAND.buffer(0.7).intersection(box(-104.9, 25, -97, 30.5))},
}

def hundredths(coords):
    out = []
    for x, y in coords:
        p = [round(x * 100), round(y * 100)]
        if out[-2:] != p: out += p
    return out

def middle(g):
    """Where a time is written: the middle of its largest circle, as wide there as it is high; and the zone's size."""
    best = max(polygons(g), key=lambda p: p.area * math.cos(math.radians(p.centroid.y)))
    k = math.cos(math.radians(best.centroid.y))
    flat = shapely.transform(best, lambda a: a * [k, 1])
    at = shapely.maximum_inscribed_circle(flat, 0.05).coords[0]
    return round(at[0] / k, 2), round(at[1], 2), round(math.sqrt(flat.area / math.pi), 2)

result, shared = [], {}
for code in (sys.argv[6].split(',') if len(sys.argv) > 6 else PLAN):
    main, zones, cut, rings = split(code)
    after = whole([land[c] for c in order[order.index(code) + 1:] if land[c].intersects(land[code])])
    pieces = {z: [p for p in polygons(cut[z].difference(after)) if p.area >= LEAST] for z in zones}
    zones = {z: g for z, g in zones.items() if z == main or rings[z] or pieces[z]}
    if len(zones) < 2:
        print(code, 'has one zone on the globe')
        continue
    shared[code] = zones
    entry, edges, coast = {'c': code, 'z': []}, [], land[code].boundary.buffer(0.015)
    for z in [main] + [z for z in zones if z != main]:
        x, y, r = middle(zones[z])
        e = {'z': z, 'x': x, 'y': y, 'r': r}
        if z != main:
            e['p'] = list(rings[z])
            for p in pieces[z]:
                holes = [h for h in p.interiors if Polygon(h).area > LEAST]
                if holes: print(code, z, 'has', len(holes), 'holes', [Polygon(h).representative_point().coords[0] for h in holes])
                e['p'].append(hundredths(p.exterior.coords[:-1]))
            edge = unary_union([p.exterior for p in polygons(cut[z]) if p.area >= LEAST] or [Polygon()]).difference(coast)
            edges.append(edge)
        entry['z'].append(e)
    lines = []
    for i, edge in enumerate(edges):  # with each zone after it, then what is left with the main one; those before have theirs
        for j in [*range(len(edges)), -1]:
            if j == i: continue
            part = edge if j < 0 else edge.intersection(edges[j].buffer(0.01))
            edge = edge.difference(part if j < 0 else edges[j].buffer(0.01))
            if 0 <= j < i: continue
            part = linemerge(part) if part.geom_type == 'MultiLineString' else part
            lines += [[i + 1, j + 1] + hundredths(l.coords) for l in getattr(part, 'geoms', [part]) if l.geom_type == 'LineString' and l.length > 0.1]
    entry['l'] = lines
    result.append(entry)
    print(code, {e['z']: (e['x'], e['y'], e['r'], len(e.get('p', []))) for e in entry['z']}, sum(len(p) // 2 for e in entry['z'] for p in e.get('p', []) if isinstance(p, list)), 'points', sum(len(l) // 2 - 1 for l in lines), 'in borders')
text = '[' + ',\n'.join(json.dumps(e, separators=(',', ':')) for e in result) + ']\n'
open(OUT, 'w').write(text)
print(len(text), 'bytes')

if len(sys.argv) > 5:
    with zipfile.ZipFile(sys.argv[5]) as f: now = json.load(f.open(f.namelist()[0]))['features']
    names, shapes = [f['properties']['tzid'] for f in now], [shape(f['geometry']) for f in now]
    del now
    tree = shapely.STRtree(shapes)
    for g in shapes: shapely.prepare(g)
    for code, zones in shared.items():
        wrong, looked = {}, 0
        west, south, east, north = land[code].bounds
        step = 0.5 if land[code].area > 50 else 0.1
        for i in range(int((east - west) / step) + 1):
            for j in range(int((north - south) / step) + 1):
                at = Point(west + i * step, south + j * step)
                mine = [z for z, g in zones.items() if g.contains(at)]
                theirs = [names[k] for k in tree.query(at, predicate='within')]
                if not mine or not theirs: continue
                looked += 1
                if not any(clock(mine[0]) == clock(t) for t in theirs): wrong.setdefault((mine[0], theirs[0]), []).append((round(at.x, 1), round(at.y, 1)))
        print(code, looked, 'places,', sum(map(len, wrong.values())), 'differ', {f'{a} is {b} {clock(a)} {clock(b)}': (len(v), v[:: max(1, len(v) // 4)]) for (a, b), v in wrong.items()})
