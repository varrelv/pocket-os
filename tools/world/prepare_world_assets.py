#!/usr/bin/env python3
"""
Builds the Growth world sprite set from the licensed packs (kept in the private pocket-assets repo, never in this repo).

  python3 tools/world/prepare_world_assets.py <packs-dir> <out-dir>

<packs-dir> holds Seedgrown_free_v1.zip, fish_aquarium_pack.zip and Pixel_Farm_Animals_Sprites_v1.0.zip.
<out-dir> (app/src/main/assets/world, git-ignored) receives:
  manifest.json            sprite id -> image, source rect, anchor; shared by the S4 and Pocket Hub renderers
  color/...                original full-colour pixel art (Pocket Hub, recap stories)
  eink/...                 the same sprites converted for the S4's E-Ink panel (16 grey levels, stretched contrast)
Pixel art is only ever copied or cropped, never resampled.
Backgrounds and small props (fence, hay, barn, pond, flowers, mushrooms) are drawn here by Pocket OS itself.
"""
import io, json, os, random, sys, zipfile
from PIL import Image, ImageDraw

W, H = 240, 180  # logical world size (S4 draws it at 2x = 480x360)
SEASONS = ['spring', 'summer', 'autumn', 'winter']
packs, out = sys.argv[1], sys.argv[2]
manifest = {'version': 1, 'size': [W, H], 'sprites': {}, 'backgrounds': {}}


def find_zip(prefix):
    for n in sorted(os.listdir(packs)):
        if n.lower().startswith(prefix.lower()) and n.lower().endswith('.zip'):
            return zipfile.ZipFile(os.path.join(packs, n))
    raise SystemExit('missing pack: ' + prefix)


def load(z, name):
    return Image.open(io.BytesIO(z.read(name))).convert('RGBA')


def eink(im):
    """E-Ink version: luminance stretched per sprite, posterised to 5 clear tones, and a 1 px black edge
    around the silhouette so every tree, fish and animal separates from its neighbours at 2x on the S4."""
    px = im.load(); w, h = im.size
    lums = [0.299 * px[x, y][0] + 0.587 * px[x, y][1] + 0.114 * px[x, y][2] for y in range(h) for x in range(w) if px[x, y][3] > 96]
    if not lums: return im.copy()
    lums.sort()
    lo, hi = lums[len(lums) // 50], lums[-1 - len(lums) // 50]
    span = max(hi - lo, 40)
    tones = (0, 85, 150, 205, 245)
    o = Image.new('RGBA', im.size)
    op = o.load()
    solid = lambda x, y: 0 <= x < w and 0 <= y < h and px[x, y][3] > 96
    for y in range(h):
        for x in range(w):
            r, g, b, a = px[x, y]
            if a <= 96:
                continue
            edge = not (solid(x - 1, y) and solid(x + 1, y) and solid(x, y - 1) and solid(x, y + 1))
            if edge:
                op[x, y] = (0, 0, 0, 255); continue
            l = max(0.0, min(1.0, (0.299 * r + 0.587 * g + 0.114 * b - lo) / span))
            t = tones[min(4, int(l * 5))]
            op[x, y] = (t, t, t, 255)
    return o


def save(rel, im, ein=None):
    for root, img in (('color', im), ('eink', ein if ein is not None else eink(im))):
        p = os.path.join(out, root, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        img.save(p, optimize=True)


def bbox_anchor(cell):
    bb = cell.getbbox() or (0, 0, cell.width, cell.height)
    return bb


def add(sid, rel, rect, anchor):
    x, y, w, h = rect
    manifest['sprites'][sid] = {'img': rel, 'x': x, 'y': y, 'w': w, 'h': h, 'ax': anchor[0], 'ay': anchor[1]}


# ---------- Forest: Seedgrown 48 px (colour with soft shadow, E-Ink without) ----------
sg = find_zip('Seedgrown')
C = 48
for kind in ('oak', 'pine', 'bush', 'rock'):
    for season in SEASONS:
        col = load(sg, f'Seedgrown/Seedgrown_48px/with_shadow/{kind}_{season}_48px.png')
        flat = load(sg, f'Seedgrown/Seedgrown_48px/no_shadow/{kind}_{season}_48px.png')
        rel = f'forest/{kind}_{season}.png'
        save(rel, col, eink(flat))
        for stage in range(3):
            for v in range(10):
                cell = flat.crop((v * C, stage * C, v * C + C, stage * C + C))
                bb = bbox_anchor(cell)
                # anchor = bottom centre of the trunk/base, so every stage of a variant stands on the same spot
                add(f'{kind}.{v + 1}.{stage + 1}.{season}', rel, (v * C, stage * C, C, C), (C // 2, min(C, bb[3])))

# ---------- Aquarium: 16 px sprites ----------
aq = find_zip('fish')
for n in aq.namelist():
    if not n.lower().endswith('.png'): continue
    base = os.path.basename(n)[:-4]
    im = load(aq, n)
    rel = f'aquarium/{base}.png'
    save(rel, im)
    bb = bbox_anchor(im)
    add('aq.' + base.lower(), rel, (0, 0, im.width, im.height), (im.width // 2, bb[3]))
    manifest['sprites']['aq.' + base.lower()]['scale'] = 2  # 16 px art shown at 2x so fish read at world size

# ---------- Farm: 32 px sprites, facing right and left ----------
fz = find_zip('Pixel_Farm')
for n in fz.namelist():
    parts = n.split('/')
    if len(parts) < 4 or not n.endswith('.png') or parts[-3] not in ('32x32', '32x32_flipped_left'): continue
    left = parts[-3].endswith('left')
    base = parts[-1][:-4]
    im = load(fz, n)
    rel = f'farm/{"l" if left else "r"}/{base}.png'
    save(rel, im)
    bb = bbox_anchor(im)
    add(('farm.' + base) + ('.l' if left else ''), rel, (0, 0, im.width, im.height), (im.width // 2, bb[3]))


# ---------- Pocket OS's own art: backgrounds and props ----------
def bg_forest(e):
    im = Image.new('RGBA', (W, H)); d = ImageDraw.Draw(im); rnd = random.Random(7)
    if e:
        d.rectangle((0, 0, W, H), fill=(255, 255, 255, 255))
        d.line((0, 62, W, 62), fill=(120, 120, 120, 255))
        for i in range(70):
            x, y = rnd.randrange(W), rnd.randrange(70, H)
            d.line((x, y, x + 1, y - 2), fill=(170, 170, 170, 255))
        return im
    for y in range(62):
        t = y / 62; d.line((0, y, W, y), fill=(int(206 + 30 * t), int(228 + 14 * t), int(240 - 10 * t), 255))
    pts = [(0, 62)] + [(x, 62 - int(8 + 6 * ((x * 37 % 23) / 23))) for x in range(0, W + 1, 12)] + [(W, 62)]
    d.polygon(pts, fill=(158, 190, 140, 255))
    for y in range(62, H):
        t = (y - 62) / (H - 62); d.line((0, y, W, y), fill=(int(150 - 30 * t), int(196 - 22 * t), int(110 - 25 * t), 255))
    for i in range(260):
        x, y = rnd.randrange(W), rnd.randrange(64, H)
        d.point((x, y), fill=(110, 160, 80, 255) if i % 2 else (176, 214, 128, 255))
    return im


def bg_aquarium(e):
    im = Image.new('RGBA', (W, H)); d = ImageDraw.Draw(im); rnd = random.Random(11)
    if e:
        d.rectangle((0, 0, W, H), fill=(255, 255, 255, 255))
        for i in range(0, W, 3): d.point((i, 4), fill=(150, 150, 150, 255))
        d.line((0, 156, W, 156), fill=(110, 110, 110, 255))
        for i in range(120):
            x, y = rnd.randrange(W), rnd.randrange(158, H)
            d.point((x, y), fill=(140, 140, 140, 255))
        return im
    for y in range(H):
        t = y / H; d.line((0, y, W, y), fill=(int(150 - 90 * t), int(206 - 80 * t), int(222 - 60 * t), 255))
    rays = Image.new('RGBA', (W, H)); rd = ImageDraw.Draw(rays)
    for k in range(4):  # light rays, blended over the water
        x0 = 30 + k * 60
        rd.polygon([(x0, 0), (x0 + 14, 0), (x0 + 40, 150), (x0 + 22, 150)], fill=(255, 255, 255, 22))
    im.alpha_composite(rays); d = ImageDraw.Draw(im)
    d.rectangle((0, 156, W, H), fill=(214, 190, 140, 255))
    for i in range(300):
        x, y = rnd.randrange(W), rnd.randrange(156, H)
        d.point((x, y), fill=(186, 160, 112, 255) if i % 3 else (236, 220, 180, 255))
    d.line((0, 156, W, 156), fill=(190, 166, 118, 255))
    return im


def bg_farm(e):
    im = Image.new('RGBA', (W, H)); d = ImageDraw.Draw(im); rnd = random.Random(5)
    if e:
        d.rectangle((0, 0, W, H), fill=(255, 255, 255, 255))
        d.line((0, 70, W, 70), fill=(120, 120, 120, 255))
        for i in range(60):
            x, y = rnd.randrange(W), rnd.randrange(76, H)
            d.line((x, y, x + 1, y - 2), fill=(170, 170, 170, 255))
        return im
    for y in range(70):
        t = y / 70; d.line((0, y, W, y), fill=(int(196 + 50 * t), int(224 + 20 * t), int(246 - 6 * t), 255))
    d.ellipse((190, 10, 214, 34), fill=(255, 236, 160, 255))
    d.polygon([(0, 70), (0, 52), (50, 44), (110, 56), (170, 46), (240, 54), (240, 70)], fill=(150, 196, 120, 255))
    for y in range(70, H):
        t = (y - 70) / (H - 70); d.line((0, y, W, y), fill=(int(160 - 30 * t), int(206 - 20 * t), int(112 - 20 * t), 255))
    for i in range(240):
        x, y = rnd.randrange(W), rnd.randrange(72, H)
        d.point((x, y), fill=(120, 170, 86, 255) if i % 2 else (188, 224, 140, 255))
    return im


for theme, fn in (('forest', bg_forest), ('aquarium', bg_aquarium), ('farm', bg_farm)):
    rel = f'bg/{theme}.png'
    save(rel, fn(False), fn(True))
    manifest['backgrounds'][theme] = rel


def prop(sid, w, h, draw, anchor=None):
    """A small Pocket OS prop drawn pixel by pixel; colour and E-Ink versions come from the same drawing."""
    im = Image.new('RGBA', (w, h)); d = ImageDraw.Draw(im); draw(d)
    rel = f'props/{sid}.png'
    save(rel, im)
    add('prop.' + sid, rel, (0, 0, w, h), anchor or (w // 2, h))


K = (40, 30, 24, 255)
prop('fence', 32, 14, lambda d: [d.rectangle((x, 2, x + 2, 13), fill=(196, 150, 96, 255), outline=K) for x in (1, 15, 29)] +
     [d.rectangle((0, 4, 31, 6), fill=(214, 170, 110, 255), outline=K), d.rectangle((0, 9, 31, 11), fill=(214, 170, 110, 255), outline=K)])
prop('hay', 18, 13, lambda d: [d.rectangle((0, 1, 17, 12), fill=(232, 196, 96, 255), outline=K)] +
     [d.line((x, 3, x, 10), fill=(196, 156, 64, 255)) for x in (4, 8, 12)])


def barn(d):
    d.polygon([(2, 16), (24, 2), (46, 16)], fill=(150, 52, 44, 255), outline=K)
    d.rectangle((5, 16, 43, 39), fill=(186, 64, 52, 255), outline=K)
    d.rectangle((17, 24, 31, 39), fill=(236, 226, 206, 255), outline=K)
    d.line((17, 24, 31, 39), fill=K); d.line((31, 24, 17, 39), fill=K)
    d.rectangle((21, 9, 27, 14), fill=(236, 226, 206, 255), outline=K)


prop('barn', 48, 40, barn)
prop('pond', 46, 14, lambda d: [d.ellipse((0, 0, 45, 13), fill=(112, 170, 214, 255), outline=K), d.line((10, 5, 18, 5), fill=(220, 240, 255, 255))])


def flower(color):
    return lambda d: [d.line((3, 4, 3, 9), fill=(70, 130, 60, 255)), d.rectangle((2, 1, 4, 3), fill=color, outline=K), d.point((3, 2), fill=(255, 230, 120, 255))]


prop('flower1', 7, 10, flower((236, 110, 120, 255)))
prop('flower2', 7, 10, flower((250, 250, 250, 255)))
prop('flower3', 7, 10, flower((150, 130, 230, 255)))
prop('mushroom', 9, 9, lambda d: [d.rectangle((3, 4, 5, 8), fill=(240, 232, 214, 255), outline=K), d.pieslice((0, 0, 8, 8), 180, 360, fill=(206, 64, 52, 255), outline=K), d.point((3, 2), fill=(255, 255, 255, 255))])
prop('tuft', 9, 6, lambda d: [d.line((1, 5, 0, 1), fill=(70, 130, 60, 255)), d.line((4, 5, 4, 0), fill=(80, 150, 66, 255)), d.line((7, 5, 8, 1), fill=(70, 130, 60, 255))])

with open(os.path.join(out, 'manifest.json'), 'w') as f:
    json.dump(manifest, f, separators=(',', ':'))
with open(os.path.join(out, 'CREDITS.txt'), 'w') as f:
    f.write('Seedgrown by Kestrelworks; Pixel Farm Animals Sprites by reodesuxz; fish aquarium pack (licensed). Used in Pocket OS under their licences; not for redistribution.\n')
print('world assets:', len(manifest['sprites']), 'sprites')
