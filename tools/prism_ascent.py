"""星霓穹仪 · regenerate the mod template and the portable 1.21.1 pack with Python + nbtlib."""
from collections import Counter
import gzip
from io import BytesIO
import json
from math import atan2, cos, hypot, pi, sin, tau
from pathlib import Path
from random import Random
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

import nbtlib as nbt

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'art/prism_ascent'
DATA = ROOT / 'src/main/resources/data/ae2_lunyi'
WORK = ROOT / 'build/prism_ascent'
LENS, SKY = 16, 116
gold, dark, metal = 'gold_block', 'polished_blackstone', 'polished_deepslate'
white, aqua, rose, mint, honey = ('quartz_block', 'sea_lantern', 'pearlescent_froglight',
                                 'verdant_froglight', 'ochre_froglight')
violet, lavender, ice = 'amethyst_block', 'purpur_block', 'blue_ice'
cells = {}


def glass(color):
    return color + '_stained_glass'


def put(x, y, h, block):
    # Work in east, north, up. Convert to Minecraft axes only on export.
    cells[round(x), round(y), round(h)] = block


def polar(r, a, h, block):
    put(r*cos(a), r*sin(a), h, block)


def disk(radius):
    for x in range(-radius, radius+1):
        for y in range(-radius, radius+1):
            r = hypot(x, y)
            if r <= radius+.5:
                yield x, y, r, atan2(y, x)


def emitter():
    # Offset circular arcs form a concave, four-point silhouette. Hollow shell, stepped trim.
    for x, y, r, theta in disk(55):
        u, v = sorted((abs(x), abs(y)))
        edge = min(hypot(56-u, 56-v) - 54, 56-v-u)
        if edge < 0:
            continue
        color = ('light_blue_concrete', ice, 'blue_concrete', violet, lavender,
                 'magenta_concrete', 'pink_concrete')[max(0, min(6, int(3.5+(x-y)/9)))]
        for h, offset, block in ((0, 2.5, dark), (1, 1.6, metal), (2, 1, gold),
                                 (3, .4, dark), (4, 0, white), (5, 0, color),
                                 (6, 0, color), (7, .4, white), (8, 1, dark)):
            if edge >= offset and (h == 0 or edge < offset+2.2):
                put(x, y, h, aqua if h in (5, 6) and (v % 8 == 0 or u == 0) else block)
        if edge < .4:
            continue
        deck = (gold if edge < 1.45 else aqua if edge < 2.35 else color if edge < 6
                else dark if edge < 7 else white)
        if r > 16 and u == 0:
            deck = rose if v % 7 == 0 else aqua
        if r > 22 and u == 1 and edge > 2:
            deck = gold
        put(x, y, 8, deck)
        if 18 < r < 43 and 2.7 < edge < 4.3:
            put(x, y, 9, glass('pink' if x > y else 'light_blue'))

    # Recessed light well, alternating metal fins, lens and raised focusing teeth.
    for x, y, r, a in disk(19):
        spoke = abs(sin(8*a))
        for h, radius, trim in ((9, 18.5, dark), (10, 17.5, gold), (11, 16.5, metal),
                                (12, 16.5, violet), (13, 15.5, dark), (14, 14.5, white),
                                (15, 12.5, gold), (16, 11.5, dark)):
            if radius-2.2 < r <= radius:
                put(x, y, h, aqua if spoke < .27 and h in (11, 12, 14) else trim)
        if r <= 10.5:
            put(x, y, 15, aqua if r < 8 else rose)
            put(x, y, LENS, aqua if r < 3 else glass('light_blue') if r < 7
                else mint if r < 8 else ice if r < 9 else rose)
        if 12 <= r < 18 and abs(sin(4*a))*r < 8:
            top = 18 - round(abs(r-15)) - int(abs(sin(4*a))*r/3)
            for h in range(10, top+1):
                put(x, y, h, gold if h == top-1 else (rose if r < 15 else white)
                    if h == top else aqua if h in (12, 15) else dark)


def sparkle(x, y, h, n, color, rim):
    # Three axes make a four-point sparkle visible from each cardinal direction.
    for i in range(-n, n+1):
        for j in range(-n, n+1):
            if abs(i)+abs(j) > n or abs(i*j) > n*.65:
                continue
            b = rim if abs(i)+abs(j) == n else color
            put(x+i, y, h+j, b)
            put(x, y+i, h+j, b)
    for i in range(1-n, n):
        put(x+i, y, h, color)
        put(x, y+i, h, color)
    put(x, y, h, honey)


def crown():
    # A true pentagram drawn as five crossing chords. Both sides carry luminous inlays.
    angles = [pi/2 + i*tau/5 for i in range(5)]
    points = [(48*cos(a), 48*sin(a)) for a in angles]
    for x, y, r, a in disk(58):
        tick = abs(sin(a*30))
        arch = abs(sin((a-pi/2)*5))
        if 48.6 <= r < 51.6:
            put(x, y, SKY, gold if r < 49.6 or r >= 50.6 else rose)
            if 49.6 <= r < 50.6:
                for dz in (-1, 1):
                    put(x, y, SKY+dz, rose)
        if 52 < r < 55 and tick < (.22 if r < 54 else .15):
            put(x, y, SKY, aqua if abs(sin(a*10)) < .1 else gold)
        if 55.1 < r < 56.4 and arch > .24:
            put(x, y, SKY, ice if arch > .45 else aqua)
        if 57 < r < 58.4 and arch > .77:
            put(x, y, SKY, lavender)
        if 9 < r < 11.3:
            put(x, y, SKY, gold if r > 10.3 else aqua)
        if r < 8.5:
            put(x, y, SKY, rose if r < 3.6 else glass('light_blue') if r < 7 else violet)
        distance = 100
        for i, (px, py) in enumerate(points):
            qx, qy = points[(i+2) % 5]
            dx, dy = qx-px, qy-py
            t = min(1, max(0, ((x-px)*dx+(y-py)*dy)/(dx*dx+dy*dy)))
            distance = min(distance, hypot(x-px-t*dx, y-py-t*dy))
        if distance < 2.55:
            put(x, y, SKY, gold if distance > 1.55 else honey)
            for dz in (-1, 1):
                if distance < 1.65:
                    put(x, y, SKY+dz, honey if distance <= .8 else gold)
    for i in range(10):
        a = pi/2 + i*pi/5
        for radius in range(55, 59):
            polar(radius, a, SKY, aqua if radius == 58 else gold)
    for a in angles:
        for radius, angle, size in ((50, a, 5), (54, a+pi/5, 3), (18.3, a+pi/5, 2)):
            x, y = radius*cos(angle), radius*sin(angle)
            sparkle(x, y, SKY, size, aqua if size == 5 else rose, gold)
        for offset in (-1, 1):
            # Each adjacent pair of arms forms one lozenge between two star tips.
            b = a + offset*pi/5
            for j in range(17):
                polar(34+j, b+offset*min(j, 16-j)*.017, SKY, rose if j % 8 == 0 else lavender)


def nebula():
    rng = Random(72814)
    # A narrow, bright central axis stays readable through the translucent clouds.
    for h in range(LENS+1, SKY):
        for x, y, r, a in disk(3):
            if r <= 1.5:
                put(x, y, h, aqua if (h//7) % 3 else rose)
            elif r <= 2.5:
                put(x, y, h, glass('white' if (x+y) % 2 else 'light_blue'))

    # Fanned groups of fine filaments, each following its own curved path.
    pastels = ['pink', 'magenta', 'purple', 'light_blue', 'cyan']
    rainbow = ['pink', 'orange', 'yellow', 'lime', 'light_blue', 'blue', 'purple']
    for k in range(10):
        colors = rainbow if k in (2, 7) else pastels
        for j, color in enumerate(colors):
            for step in range(1, 399):
                t = step/400
                width = sin(pi*t)**1.5 * min(1, (1-t)*2.4)
                angle = k*tau/10 + (.83 if k%2 else -.51)*pi*t + .18*sin(t*tau+k)
                angle += (j-(len(colors)-1)/2)*(.053+.032*width)
                radius = 8 - 4*t + (17+5*sin(k*7)+3*sin(t*tau+k))*width
                if k in (2, 7):
                    radius += 9*width
                polar(radius, angle, LENS+100*t, glass(color))

    # Irregular wisps of colored glass and luminous dust. Keep the upper star unobstructed.
    for strand in range(3):
        for i in range(74):
            t = .055+.73*(i+rng.random())/74
            a = strand*tau/3 + 4.7*t + .23*sin(13*t+strand)
            r = 7 + 22*sin(pi*t)**1.5 + 5*sin(14*t+strand)
            x, y, h = r*cos(a), r*sin(a), LENS+100*t
            color = ['pink', 'magenta', 'light_blue', 'purple', 'pink', 'white'][int(t*6+strand*2)%6]
            spread = rng.uniform(1.5, 3.5)
            for _ in range(rng.randint(8, 31)):
                px, py, ph = (rng.gauss(c, spread) for c in (x, y, h))
                if not LENS+3 < ph < SKY-20 or not 8 < hypot(px, py) < 45:
                    continue
                b = glass(rng.choice([color, color, color, 'white', 'pink', 'light_blue']))
                if rng.random() < .027:
                    b = rng.choice([rose, aqua, mint])
                put(px, py, ph, b)
    for i in range(420):
        t = rng.uniform(.05, .84)
        a = rng.random()*tau
        r = rng.uniform(6, 32+16*sin(pi*t))
        polar(r, a, LENS+100*t, rng.choice([rose, aqua, glass('white'), glass('pink')]))
    stars = []
    for n, count in [(4, 9), (3, 17), (2, 38), (1, 92)]:
        while count:
            t = rng.uniform(.10, .78)
            a = rng.random()*tau
            r = rng.uniform(21 if n > 2 else 9, 33+12*sin(pi*t))
            x, y, h = r*cos(a), r*sin(a), LENS+100*t
            if any((x-p)**2+(y-q)**2+(h-z)**2 < (n+s+3)**2 for p, q, z, s in stars):
                continue
            sparkle(x, y, h, n, rng.choice([rose, aqua, honey]), rng.choice([gold, rose, mint]))
            stars.append((x, y, h, n))
            count -= 1


def export():
    for folder in (OUT, WORK, DATA/'structure'):
        folder.mkdir(exist_ok=True, parents=True)
    extent = max(max(abs(x), abs(y)) for x, y, _ in cells)
    height = max(h for x, y, h in cells)+1
    size = (extent*2+1, height, extent*2+1)
    assert min(h for x, y, h in cells) == 0 and SKY-LENS == 100
    palette = sorted(set(cells.values()))
    ids = {name: i for i, name in enumerate(palette)}
    ints = nbt.List[nbt.Int]
    compounds = nbt.List[nbt.Compound]
    entries = sorted(cells.items(), key=lambda e: (e[0][2], e[0][0], e[0][1]))
    template = nbt.File({
        'DataVersion': nbt.Int(3955), 'size': ints(size),
        'palette': compounds(nbt.Compound(Name=nbt.String('minecraft:'+s)) for s in palette),
        'blocks': compounds(nbt.Compound(pos=ints([x+extent, h, extent-y]), state=nbt.Int(ids[s]))
                            for (x, y, h), s in entries),
        'entities': compounds(),
    })
    buf = BytesIO()
    template.write(buf)
    vanilla = gzip.compress(buf.getvalue(), mtime=0)
    # Keep the portable data pack vanilla. The mod variant has a single rotatable controller.
    core = nbt.Compound(Name=nbt.String('ae2_lunyi:prism_core'), Properties=nbt.Compound(
        facing=nbt.String('north'), phase=nbt.String('0')))
    template['palette'].append(core)
    index = next(i for i, (p, _) in enumerate(entries) if p == (0, 0, LENS))
    template['blocks'][index]['state'] = nbt.Int(len(palette))
    buf = BytesIO()
    template.write(buf)
    encoded = gzip.compress(buf.getvalue(), mtime=0)
    # A sparse template has no air entries, entities, or automatic world generation.
    (DATA/'structure/prism_ascent.nbt').write_bytes(encoded)
    (OUT/'prism_ascent.nbt').write_bytes(encoded)
    with ZipFile(OUT/'prism_ascent-1.21.1.zip', 'w') as pack:
        def add(path, data):
            pack.writestr(ZipInfo(path), data, compress_type=ZIP_DEFLATED)
        add('pack.mcmeta', json.dumps({'pack': {'pack_format': 48, 'description': '星霓穹仪 · Prism Ascent'}}))
        add('data/ae2_lunyi/structure/prism_ascent.nbt', vanilla)
    (WORK/'layout.json').write_text(json.dumps([[*p, s] for p, s in entries]), encoding='utf8')
    print(size, len(cells), 'blocks,', len(ids), 'materials')
    print(Counter(cells.values()))


if __name__ == '__main__':
    emitter()
    nebula()
    crown()
    export()
