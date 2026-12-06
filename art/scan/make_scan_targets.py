"""
Builds the pictures the Evidence lab's "Scan evidence" mode recognises (app/src/main/assets/scan).
Each is printed on the scan card sheet (ScanSheet) and matched by ImageScanner with ORB features,
so every picture must be busy and irregular (no repeating patterns) and differ from the others.

    python art/scan/make_scan_targets.py
"""
import math
import os
import random

from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageOps

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "..", "app", "src", "main", "assets", "scan")
FONTS = "C:/Windows/Fonts"
W, H = 600, 800  # 3:4 portrait, printed 9 x 12 cm


def font(name, size):
    return ImageFont.truetype(os.path.join(FONTS, name), size)


def save(img, key):
    img.convert("L").save(os.path.join(OUT, key + ".png"), optimize=True)
    print("wrote", key)


def fingerprint():
    src = Image.open(os.path.join(HERE, "fingerprint_source.png")).convert("L")
    src = ImageOps.autocontrast(src)
    scale = min((W - 60) / src.width, (H - 60) / src.height)
    big = src.resize((int(src.width * scale), int(src.height * scale)), Image.LANCZOS)
    big = big.filter(ImageFilter.UnsharpMask(radius=2, percent=160))
    img = Image.new("L", (W, H), 255)
    img.paste(big, ((W - big.width) // 2, (H - big.height) // 2))
    return img


def drop(d, x, y, a, size, elong, shade):
    """One blood drop: a round body stretched along its travel, a tapering tail ahead of it."""
    ux, uy = math.cos(a), math.sin(a)
    # Body: overlapping circles along the travel direction.
    for k in range(6):
        t = k / 5 * (elong - 1) * size
        r = size * (1 - 0.08 * k)
        d.ellipse((x + ux * t - r, y + uy * t - r, x + ux * t + r, y + uy * t + r), fill=shade)
    # Tail: shrinking circles further along.
    tail = size * elong * 1.2
    for k in range(10):
        t = (elong - 1) * size + k / 9 * tail
        r = size * 0.55 * (1 - k / 10)
        d.ellipse((x + ux * t - r, y + uy * t - r, x + ux * t + r, y + uy * t + r), fill=shade)
    return x + ux * ((elong - 1) * size + tail), y + uy * ((elong - 1) * size + tail)


def blood_spatter(rng):
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    cx, cy = W * 0.44, H * 0.38
    # Parent stain: a lumpy pool made of overlapping circles.
    for _ in range(26):
        a = rng.uniform(0, 2 * math.pi)
        rr = rng.uniform(0, 45)
        r = rng.uniform(28, 52)
        x, y = cx + math.cos(a) * rr, cy + math.sin(a) * rr
        d.ellipse((x - r, y - r, x + r, y + r), fill=28)
    # Drops thrown outward: longer and thinner the further (and lower the angle) they flew.
    for _ in range(150):
        a = rng.uniform(0, 2 * math.pi)
        dist = rng.uniform(95, 400)
        x, y = cx + math.cos(a) * dist, cy + math.sin(a) * dist * 1.2
        if not (20 < x < W - 20 and 20 < y < H - 20):
            continue
        size = max(2.5, rng.gauss(8, 4) * (1.35 - dist / 450))
        elong = 1.2 + dist / 170 * rng.uniform(0.5, 1.3)
        shade = rng.randint(20, 55)
        ex, ey = drop(d, x, y, a + rng.uniform(-0.15, 0.15), size, elong, shade)
        if rng.random() < 0.4:  # satellite droplet beyond the tail
            r2 = size * rng.uniform(0.3, 0.5)
            sx, sy = ex + math.cos(a) * size * 1.5, ey + math.sin(a) * size * 1.5
            d.ellipse((sx - r2, sy - r2, sx + r2, sy + r2), fill=shade)
    # Drips running down from the pool, each ending in a bead.
    for _ in range(5):
        x = cx + rng.uniform(-50, 50)
        y = cy + 30
        length = rng.uniform(90, 300)
        w0 = rng.uniform(6, 12)
        for k in range(int(length)):
            wk = w0 * (1 - 0.35 * k / length) + rng.uniform(-0.6, 0.6)
            d.ellipse((x - wk / 2, y + k - 1, x + wk / 2, y + k + 1), fill=30)
        d.ellipse((x - w0 * 0.8, y + length - w0 * 0.6, x + w0 * 0.8, y + length + w0), fill=30)
    return img.filter(ImageFilter.GaussianBlur(0.9))


def sole_outline():
    """A right shoe's sole, toe at the top: a smooth curve (Catmull-Rom) through hand-placed points."""
    ctrl = [(300, 48), (375, 66), (435, 130), (458, 230), (450, 330), (418, 420), (398, 500), (402, 585), (408, 665),
            (382, 728), (305, 756), (232, 736), (204, 672), (206, 585), (208, 500), (186, 420), (156, 330), (146, 232),
            (166, 136), (222, 72)]
    pts = []
    n = len(ctrl)
    for i in range(n):
        p0, p1, p2, p3 = ctrl[i - 1], ctrl[i], ctrl[(i + 1) % n], ctrl[(i + 2) % n]
        for k in range(8):
            t = k / 8
            t2, t3 = t * t, t * t * t
            pts.append(tuple(0.5 * (2 * p1[j] + (-p0[j] + p2[j]) * t + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * t2
                                    + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * t3) for j in range(2)))
    return pts


def shoe_print(rng):
    img = Image.new("L", (W, H), 245)
    sole = Image.new("L", (W, H), 0)
    ImageDraw.Draw(sole).polygon(sole_outline(), fill=255)
    tread = Image.new("L", (W, H), 245)
    td = ImageDraw.Draw(tread)
    # Forefoot and waist: zig-zag lugs, each a little different, offset row to row.
    for row in range(24):
        y = 60 + row * 19 + rng.uniform(-3, 3)
        for col in range(-1, 9):
            x = 105 + col * 48 + (row % 2) * 24 + rng.uniform(-4, 4)
            w2 = rng.uniform(15, 22)
            td.polygon([(x - w2, y), (x, y + 10), (x + w2, y), (x + w2, y + 7), (x, y + 17), (x - w2, y + 7)], fill=rng.randint(20, 70))
    # Heel: a grid of rounded blocks.
    for k in range(12):
        x0 = 185 + (k % 4) * 60 + rng.uniform(-4, 4)
        y0 = 560 + (k // 4) * 58 + rng.uniform(-4, 4)
        td.rounded_rectangle((x0, y0, x0 + 48, y0 + 46), 9, fill=rng.randint(25, 60))
    # Wear: worn-smooth patches and cuts, which make a shoe identifiable.
    for _ in range(45):
        x, y = rng.uniform(110, 490), rng.uniform(60, 740)
        r = rng.uniform(3, 13)
        td.ellipse((x - r, y - r * 0.6, x + r, y + r * 0.6), fill=245)
    for _ in range(7):
        x, y = rng.uniform(150, 450), rng.uniform(90, 700)
        td.line((x, y, x + rng.uniform(-60, 60), y + rng.uniform(-30, 30)), fill=245, width=3)
    # Brand lettering across the waist, on a smooth band.
    td.rectangle((200, 500, 400, 548), fill=245)
    td.text((215, 500), "TRK-9", font=font("arialbd.ttf", 42), fill=35)
    img.paste(tread, (0, 0), sole)
    ImageDraw.Draw(img).line(sole_outline() + [sole_outline()[0]], fill=60, width=3)
    return img.filter(ImageFilter.GaussianBlur(0.5))


def ransom_note(rng):
    img = Image.new("L", (W, H), 252)
    d = ImageDraw.Draw(img)
    lines = ["Leave the money", "at the old pier", "Friday 11 PM", "NO police", "or you will", "never see it", "again"]
    faces = ["arialbd.ttf", "comicbd.ttf", "consolab.ttf", "Inkfree.ttf", "LHANDW.TTF", "comic.ttf"]
    y = 60
    for line in lines:
        x = 50 + rng.uniform(-10, 20)
        for ch in line:
            if ch == " ":
                x += 18
                continue
            f = font(rng.choice(faces), rng.randint(42, 64))
            # Each letter cut out of a different "magazine": a grey box behind it.
            bbox = d.textbbox((x, y), ch, font=f)
            if rng.random() < 0.6:
                d.rectangle((bbox[0] - 4, bbox[1] - 4, bbox[2] + 4, bbox[3] + 4), fill=rng.randint(170, 225))
            d.text((x, y + rng.uniform(-6, 6)), ch, font=f, fill=rng.randint(0, 50))
            x = bbox[2] + rng.uniform(4, 9)
        y += rng.randint(88, 100)
    # A scrawled signature mark.
    pts = [(380 + t * 3, 735 + 18 * math.sin(t / 5.0) + rng.uniform(-3, 3)) for t in range(60)]
    d.line(pts, fill=20, width=3)
    return img


def cartridge_headstamp(rng):
    img = Image.new("L", (W, H), 240)
    d = ImageDraw.Draw(img)
    cx, cy, r = W / 2, H / 2 - 40, 250
    d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=170, outline=40, width=6)
    d.ellipse((cx - r + 30, cy - r + 30, cx + r - 30, cy + r - 30), outline=90, width=4)
    # Primer with an off-centre firing pin impression and a drag mark.
    pr = 70
    d.ellipse((cx - pr, cy - pr, cx + pr, cy + pr), fill=205, outline=50, width=5)
    d.ellipse((cx - 22 + 9, cy - 22 - 6, cx + 22 + 9, cy + 22 - 6), fill=60)
    d.line((cx + 9, cy - 6, cx + 48, cy + 30), fill=70, width=7)
    # Stamped text round the rim, letters turned to follow the circle.
    text = "9mm LUGER  *  FNX  *  21  *  "
    f = font("arialbd.ttf", 46)
    n = len(text)
    for i, ch in enumerate(text):
        a = -math.pi / 2 + 2 * math.pi * i / n
        x = cx + math.cos(a) * (r - 85)
        y = cy + math.sin(a) * (r - 85)
        tile = Image.new("L", (60, 60), 0)
        ImageDraw.Draw(tile).text((10, 2), ch, font=f, fill=255)
        tile = tile.rotate(-math.degrees(a) - 90, resample=Image.BICUBIC)
        img.paste(Image.new("L", tile.size, 35), (int(x - 30), int(y - 30)), tile)
    # Extractor and ejector marks, plus scratches.
    d.rectangle((cx + r - 40, cy - 12, cx + r - 6, cy + 12), fill=80)
    d.polygon([(cx - r + 20, cy + 60), (cx - r + 55, cy + 50), (cx - r + 50, cy + 90)], fill=70)
    for _ in range(40):
        a = rng.uniform(0, 2 * math.pi)
        rr = rng.uniform(80, r - 10)
        x, y = cx + math.cos(a) * rr, cy + math.sin(a) * rr
        d.line((x, y, x + rng.uniform(-25, 25), y + rng.uniform(-25, 25)), fill=rng.randint(90, 140), width=2)
    d.text((cx - 150, H - 110), "CASE No. 24-117  ITEM 3", font=font("consolab.ttf", 30), fill=40)
    return img.filter(ImageFilter.GaussianBlur(0.4))


# ---------------------------------------------------------------- syllabus subjects 1 to 6

def label(d, xy, text, size=26, face="arialbd.ttf", fill=20, bg=None):
    f = font(face, size)
    if bg is not None:
        b = d.textbbox(xy, text, font=f)
        d.rectangle((b[0] - 4, b[1] - 3, b[2] + 4, b[3] + 3), fill=bg)
    d.text(xy, text, font=f, fill=fill)


def leader(d, a, b, fill=30):
    d.line((a, b), fill=fill, width=2)
    d.ellipse((a[0] - 4, a[1] - 4, a[0] + 4, a[1] + 4), fill=fill)


def photo_scale(rng):
    """Subject 1: a close-up evidence photograph with an L-shaped scale and a marker."""
    img = Image.new("L", (W, H), 150)
    d = ImageDraw.Draw(img)
    # Concrete floor: random blotches and grit.
    for _ in range(900):
        x, y, r = rng.uniform(0, W), rng.uniform(0, H), rng.uniform(1, 9)
        d.ellipse((x - r, y - r, x + r, y + r), fill=rng.randint(90, 210))
    for _ in range(14):
        x, y = rng.uniform(0, W), rng.uniform(0, H)
        d.line((x, y, x + rng.uniform(-120, 120), y + rng.uniform(-60, 60)), fill=rng.randint(60, 100), width=2)
    img = img.filter(ImageFilter.GaussianBlur(1.2))
    d = ImageDraw.Draw(img)
    # A knife lying diagonally.
    d.polygon([(150, 520), (420, 250), (445, 262), (190, 548)], fill=225, outline=40)
    d.polygon([(110, 560), (150, 520), (190, 548), (150, 600)], fill=35)
    d.line((150, 520, 420, 250), fill=120, width=2)
    # L-shaped scale with mm ticks and numbers.
    d.rectangle((60, 640, 560, 700), fill=245, outline=0, width=2)
    d.rectangle((60, 380, 120, 700), fill=245, outline=0, width=2)
    for i in range(0, 50):
        x = 120 + i * 9
        d.line((x, 640, x, 640 + (22 if i % 10 == 0 else 14 if i % 5 == 0 else 8)), fill=0, width=2)
        if i % 10 == 0:
            label(d, (x - 6, 670), str(i // 10), 20)
    for i in range(0, 28):
        y = 640 - i * 9
        d.line((60, y, 60 + (22 if i % 10 == 0 else 14 if i % 5 == 0 else 8), y), fill=0, width=2)
    for cx, cy in [(90, 410), (530, 670)]:
        d.ellipse((cx - 14, cy - 14, cx + 14, cy + 14), outline=0, width=3)
        d.ellipse((cx - 5, cy - 5, cx + 5, cy + 5), fill=0)
    label(d, (330, 708), "cm  SCALE 1:1", 22, "consolab.ttf")
    # Evidence marker tent.
    d.polygon([(430, 430), (560, 430), (530, 560), (460, 560)], fill=235, outline=0)
    label(d, (468, 445), "7", 90)
    label(d, (30, 30), "CASE 24-117  PHOTO 31  CLOSE-UP WITH SCALE", 22, "consolab.ttf", 250)
    return img


def lens_fstops(rng):
    """Subject 1: a camera lens seen from the front, with its aperture and focus scales."""
    img = Image.new("L", (W, H), 235)
    d = ImageDraw.Draw(img)
    cx, cy = W / 2, 360
    for r, f in [(270, 40), (240, 70), (205, 30), (150, 15)]:
        d.ellipse((cx - r, cy - r, cx + r, cy + r), fill=f)
    # Aperture blades: an irregular heptagon opening.
    pts = []
    for k in range(7):
        a = 2 * math.pi * k / 7 + 0.2
        r = 70 + rng.uniform(-6, 6)
        pts.append((cx + math.cos(a) * r, cy + math.sin(a) * r))
    d.polygon(pts, fill=200)
    for k in range(7):
        a = 2 * math.pi * k / 7 + 0.2
        d.line((pts[k], (cx + math.cos(a + 0.6) * 148, cy + math.sin(a + 0.6) * 148)), fill=60, width=2)
    d.ellipse((cx - 30 + 20, cy - 30 - 25, cx + 30 + 20, cy + 30 - 25), fill=245)  # reflection
    # Scales on the rings: f-numbers and focus distances.
    for text, r, start, size in [("1.8  2  2.8  4  5.6  8  11  16  22", 222, -150, 24), ("0.45  0.7  1  1.5  3  10  inf m", 255, 20, 20)]:
        f = font("arialbd.ttf", size)
        ang = math.radians(start)
        for ch in text:
            tile = Image.new("L", (40, 40), 0)
            ImageDraw.Draw(tile).text((8, 4), ch, font=f, fill=255)
            tile = tile.rotate(-math.degrees(ang) - 90, resample=Image.BICUBIC)
            x, y = cx + math.cos(ang) * r, cy + math.sin(ang) * r
            img.paste(Image.new("L", tile.size, 245), (int(x - 20), int(y - 20)), tile)
            ang += math.radians(size * 0.36 if ch != " " else size * 0.2)
    d = ImageDraw.Draw(img)
    label(d, (cx - 95, cy + 165), "50mm 1:1.8", 30, "arialbd.ttf", 230)
    label(d, (60, 670), "APERTURE  f/2  wide open: more light, shallow focus", 20)
    label(d, (60, 700), "f/16  small opening: less light, deep focus", 20)
    label(d, (60, 740), "NORMAL LENS 50 mm  ~ human eye", 22, "consolab.ttf")
    return img


def ridge_lines(d, paths, rng, width=4):
    """Draws ridge paths with random breaks (ridge endings) and dots, like real minutiae."""
    for path in paths:
        i = 0
        while i < len(path) - 1:
            run = rng.randint(8, 40)
            seg = path[i:i + run]
            if len(seg) > 1:
                d.line(seg, fill=20, width=width, joint="curve")
            i += run + rng.choice([0, 0, 0, 2, 3])
        if rng.random() < 0.15:
            x, y = path[len(path) // 2]
            d.ellipse((x - 3, y - 3, x + 3, y + 3), fill=20)


def fingerprint_patterns(rng):
    """Subject 2: the three basic patterns, drawn: arch, loop, whorl."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    boxes = [(30, 60, 290, 360, "ARCH ~5%"), (310, 60, 570, 360, "LOOP ~60-65%"), (170, 430, 430, 730, "WHORL ~30-35%")]
    for x0, y0, x1, y1, name in boxes:
        d.rectangle((x0, y0, x1, y1), outline=60, width=2)
        label(d, (x0 + 6, y1 + 8), name, 24)
    # Arch: ridges flowing across with a rise in the centre.
    paths = []
    for k in range(18):
        y = 90 + k * 15
        amp = 60 * math.exp(-((k - 9) / 7.0) ** 2)
        paths.append([(x, y - amp * math.exp(-((x - 160) / 55.0) ** 2) + rng.uniform(-1, 1)) for x in range(40, 282, 4)])
    ridge_lines(d, paths, rng)
    # Loop: hairpins round a core, opening to the right, with outer ridges flowing over.
    cx, cy = 400, 215
    paths = []
    for k in range(9):
        r = 10 + k * 13
        top = [(x, cy - r) for x in range(560, cx, -4)]
        arc = [(cx - r * math.sin(t / 20 * math.pi), cy - r * math.cos(t / 20 * math.pi)) for t in range(21)]
        bottom = [(x, cy + r) for x in range(cx, 562, 4)]
        paths.append(top + arc + bottom)
    for k in range(5):
        y = 82 + k * 9
        paths.append([(x, y + 8 * math.sin(x / 60)) for x in range(318, 562, 4)])
    ridge_lines(d, paths, rng)
    d.ellipse((cx - 8, cy - 8, cx + 8, cy + 8), outline=0, width=3)
    label(d, (cx - 60, cy - 30), "core", 18, "arial.ttf")
    # Whorl: a spiral round the centre.
    cx, cy = 300, 580
    pts = [(cx + (6 + t * 0.55) * math.cos(t * 0.11) * 1.1, cy + (6 + t * 0.55) * math.sin(t * 0.11)) for t in range(0, 230)]
    ridge_lines(d, [pts], rng)
    for k in range(3):
        y = 445 + k * 12
        ridge_lines(d, [[(x, y + 6 * math.sin(x / 30)) for x in range(176, 426, 4)]], rng)
    for dx in (-110, 110):
        d.polygon([(cx + dx, 680), (cx + dx - 12, 700), (cx + dx + 12, 700)], outline=0)
    label(d, (cx - 150, 700), "delta", 16, "arial.ttf")
    label(d, (cx + 80, 700), "delta", 16, "arial.ttf")
    label(d, (30, 15), "FINGERPRINT PATTERNS  (Henry classification)", 22, "consolab.ttf")
    return img


def dna_profile(rng):
    """Subject 2: an STR DNA profile (electropherogram), four dye lanes with loci and alleles."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    lanes = [["D8S1179", "D21S11", "D7S820", "CSF1PO"], ["D3S1358", "TH01", "D13S317", "D16S539"],
             ["D2S1338", "D19S433", "vWA", "TPOX"], ["D18S51", "AMEL", "D5S818", "FGA"]]
    label(d, (30, 20), "STR PROFILE  SAMPLE Q-07  (PCR, 16 loci)", 22, "consolab.ttf")
    for li, loci in enumerate(lanes):
        y0 = 70 + li * 180
        base = y0 + 140
        d.line((40, base, 570, base), fill=60, width=2)
        d.line((40, y0 + 20, 40, base), fill=60, width=2)
        for k, name in enumerate(loci):
            x0 = 50 + k * 130
            d.rectangle((x0, y0, x0 + 120, y0 + 18), fill=210)
            label(d, (x0 + 4, y0), name, 14, "arialbd.ttf")
            alleles = sorted(rng.sample(range(6, 30), 1 if rng.random() < 0.25 else 2))
            if name == "AMEL":
                alleles = ["X", "Y"]
            for ai, al in enumerate(alleles):
                px = x0 + 25 + ai * 55 + rng.uniform(-8, 8)
                hgt = rng.uniform(60, 115)
                pts = [(px + t, base - hgt * math.exp(-(t / 5.0) ** 2)) for t in range(-18, 19)]
                d.line(pts, fill=10, width=2)
                d.rectangle((px - 14, base + 6, px + 14, base + 26), outline=40)
                label(d, (px - 10, base + 6), str(al), 16, "arialbd.ttf")
        # Baseline noise.
        for x in range(42, 570, 3):
            if rng.random() < 0.3:
                d.line((x, base, x, base - rng.uniform(1, 7)), fill=90)
    return img


def tlc_plate(rng):
    """Subject 3: a thin-layer chromatography plate comparing questioned samples with standards.
    Drawn crisp (outlined spots, pencil lines, handwriting): blurry blobs alone look like any clutter."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    # Developing tank behind the plate: glass outline and solvent level.
    d.rectangle((40, 90, 560, 770), outline=120, width=3)
    d.rectangle((40, 700, 560, 770), fill=225)
    d.line((40, 700, 560, 700), fill=90, width=2)
    label(d, (50, 735), "solvent: ethyl acetate / methanol 9:1", 18, "arial.ttf")
    d.rectangle((110, 60, 490, 720), fill=238, outline=20, width=3)
    base, front = 640, 140
    d.line((120, base, 480, base), fill=60, width=2)
    d.line((120, front, 480, front), fill=60, width=2)
    label(d, (380, base - 26), "origin", 18, "LHANDW.TTF")
    label(d, (300, front - 28), "solvent front", 18, "LHANDW.TTF")
    lanes = ["Q1", "StdA", "StdB", "Q2", "Mix"]
    rfs = {"StdA": [0.42], "StdB": [0.71], "Q1": [0.42, 0.18], "Q2": [0.71, 0.88], "Mix": [0.42, 0.71, 0.55]}
    for i, name in enumerate(lanes):
        x = 160 + i * 70
        d.line((x - 6, base - 6, x + 6, base + 6), fill=30, width=2)
        d.line((x - 6, base + 6, x + 6, base - 6), fill=30, width=2)
        label(d, (x - 20, base + 12), name, 18, "LHANDW.TTF")
        for rf in rfs[name]:
            y = base - rf * (base - front)
            w2, h2 = rng.uniform(12, 18), rng.uniform(8, 12)
            d.ellipse((x - w2, y - h2, x + w2, y + h2 * 1.3), fill=rng.randint(60, 130), outline=10, width=2)
            # Pencil ring round the spot and its Rf written beside it, like a student's plate.
            d.ellipse((x - w2 - 5, y - h2 - 5, x + w2 + 5, y + h2 * 1.3 + 5), outline=40, width=1)
            label(d, (x + w2 + 2, y - 8), f".{int(rf * 100):02d}", 14, "LHANDW.TTF", 30)
    # Distance ruler down the plate's side, every 5 mm.
    for k in range(0, 51):
        y = base - k * (base - front) / 50
        d.line((114, y, 114 + (16 if k % 10 == 0 else 9 if k % 5 == 0 else 5), y), fill=20, width=2)
        if k % 10 == 0:
            label(d, (64, y - 9), f"{k // 10 * 2}cm", 14, "arial.ttf")
    label(d, (40, 18), "TLC  silica gel  Rf = spot / solvent front", 22, "consolab.ttf")
    label(d, (130, 688), "Q1 = StdA (+1 unknown)   Q2 = StdB", 18, "LHANDW.TTF")
    return img


def poison_label(rng):
    """Subject 3: a hazard label for a poison (GHS skull and crossbones)."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    d.rectangle((25, 25, 575, 775), outline=0, width=6)
    # Diamond with skull and crossbones.
    cx, cy, r = 170, 210, 125
    d.polygon([(cx, cy - r), (cx + r, cy), (cx, cy + r), (cx - r, cy)], fill=255, outline=0, width=10)
    d.ellipse((cx - 38, cy - 62, cx + 38, cy + 8), fill=0)
    d.rectangle((cx - 20, cy, cx + 20, cy + 22), fill=0)
    d.ellipse((cx - 24, cy - 40, cx - 6, cy - 20), fill=255)
    d.ellipse((cx + 6, cy - 40, cx + 24, cy - 20), fill=255)
    d.polygon([(cx, cy - 16), (cx - 6, cy - 4), (cx + 6, cy - 4)], fill=255)
    d.line((cx - 60, cy + 25, cx + 60, cy + 75), fill=0, width=14)
    d.line((cx + 60, cy + 25, cx - 60, cy + 75), fill=0, width=14)
    # Second diamond: corrosive (drops on a hand and a bar).
    cx2 = 430
    d.polygon([(cx2, cy - r), (cx2 + r, cy), (cx2, cy + r), (cx2 - r, cy)], fill=255, outline=0, width=10)
    d.rectangle((cx2 - 60, cy + 20, cx2 - 10, cy + 40), fill=0)
    d.polygon([(cx2 + 5, cy + 30), (cx2 + 60, cy + 20), (cx2 + 60, cy + 45), (cx2 + 5, cy + 45)], fill=0)
    for dx in (-45, -25, 25, 45):
        d.ellipse((cx2 + dx - 6, cy - 40, cx2 + dx + 6, cy - 22), fill=0)
        d.line((cx2 + dx, cy - 60, cx2 + dx, cy - 40), fill=0, width=4)
    label(d, (60, 360), "DANGER", 80)
    label(d, (60, 455), "SODIUM CYANIDE  NaCN", 34)
    label(d, (60, 500), "UN 1689   CAS 143-33-9", 26, "consolab.ttf")
    for i, line in enumerate(["Fatal if swallowed, inhaled or in contact", "with skin. Contact with acids releases", "very toxic hydrogen cyanide gas.",
                              "Store locked up. Asphyxiant: blocks", "cellular respiration (bitter almond odour)."]):
        label(d, (60, 560 + i * 34), line, 22, "arial.ttf")
    label(d, (60, 740), "EVIDENCE: do not open, do not sniff", 20, "consolab.ttf")
    return img


def handwriting(d, x, y, text, size, rng, tremor=0.0, face="LHANDW.TTF"):
    f = font(face, size)
    for ch in text:
        jitter = rng.uniform(-tremor, tremor)
        d.text((x, y + jitter), ch, font=f, fill=10)
        x = d.textbbox((x, y), ch, font=f)[2] + rng.uniform(-1, 1) * (1 + tremor * 0.3)
    return x


def signature_comparison(rng):
    """Subject 4: known signatures beside a questioned one, with the examiner's notes."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    label(d, (30, 20), "SIGNATURE COMPARISON  CASE QD-22", 24, "consolab.ttf")
    rows = [("K1  known", 0.0), ("K2  known", 0.0), ("Q1  questioned", 4.0)]
    for i, (name, tremor) in enumerate(rows):
        y = 90 + i * 220
        d.rectangle((30, y, 570, y + 190), outline=120, width=2)
        label(d, (40, y + 8), name, 22)
        d.line((60, y + 150, 540, y + 150), fill=170, width=1)
        end = handwriting(d, 60, y + 80, "Maria L. Santos", 44, rng, tremor)
        # Underline stroke: smooth when genuine, broken and shaky when copied.
        pts = [(70 + t * 12, y + 150 + 6 * math.sin(t / 5) + (rng.uniform(-tremor, tremor) if tremor else 0)) for t in range(34)]
        if tremor:
            for k in range(0, len(pts) - 1, 4):
                d.line(pts[k:k + 3], fill=10, width=3)
        else:
            d.line(pts, fill=10, width=3)
    y = 530  # the questioned row
    d.ellipse((48, y + 70, 108, y + 140), outline=0, width=2)
    d.ellipse((300, y + 70, 380, y + 140), outline=0, width=2)
    label(d, (200, y + 8), "blunt start, tremor", 20, "Inkfree.ttf", 0)
    label(d, (430, y + 160), "pen lifts", 20, "Inkfree.ttf", 0)
    label(d, (40, 750), "Simulated forgery?  Compare line quality and pressure.", 20, "arial.ttf")
    return img


def altered_check(rng):
    """Subject 4: a bank check whose amount was raised: 1,500 changed to 7,500."""
    img = Image.new("L", (W, H), 245)
    d = ImageDraw.Draw(img)
    # Security background: irregular wavy lines.
    for k in range(40):
        y = 60 + k * 17
        ph = rng.uniform(0, 6)
        amp = rng.uniform(4, 10)
        d.line([(x, y + amp * math.sin(x / rng.uniform(25, 45) + ph)) for x in range(20, 581, 6)], fill=215, width=1)
    d.rectangle((20, 40, 580, 760), outline=40, width=3)
    label(d, (40, 60), "BANCO NG MAYNILA", 34)
    label(d, (40, 104), "Ermita Branch  Manila", 20, "arial.ttf")
    label(d, (400, 60), "No. 0048213", 22, "consolab.ttf")
    label(d, (330, 160), "DATE  Nov 14, 2026", 22, "arial.ttf")
    label(d, (40, 240), "PAY TO THE", 20)
    label(d, (40, 264), "ORDER OF", 20)
    handwriting(d, 165, 244, "Roberto Villanueva", 28, rng)
    d.line((160, 300, 560, 300), fill=40, width=2)
    d.rectangle((380, 330, 570, 390), outline=0, width=3)
    label(d, (390, 340), "P", 36)
    handwriting(d, 418, 340, "1,500.00", 30, rng)
    # The alteration: a 7 written over the 1, heavier and slightly different ink.
    d.line((420, 348, 438, 348), fill=0, width=5)
    d.line((438, 348, 424, 380), fill=0, width=5)
    handwriting(d, 50, 425, "Seven", 34, rng, face="Inkfree.ttf")
    handwriting(d, 140, 430, "thousand five hundred only", 23, rng)
    d.line((50, 470, 560, 470), fill=40, width=2)
    d.line((340, 640, 560, 640), fill=40, width=2)
    handwriting(d, 360, 590, "A. Reyes", 40, rng)
    label(d, (40, 700), "|: 0123 4567 :|  004821 3 ||' 2026", 26, "consolab.ttf")
    label(d, (40, 520), "QUESTIONED: amount raised (addition / overwriting)", 20, "consolab.ttf", 40)
    return img


def polygraph_chart(rng):
    """Subject 5: a polygraph chart: breathing, skin conductance and cardio, with question marks."""
    img = Image.new("L", (W, H), 250)
    d = ImageDraw.Draw(img)
    label(d, (20, 15), "CHART 2  ZCT   EXAMINEE 0417", 22, "consolab.ttf")
    # Question markers along the time axis.
    marks = [(60, "X"), (120, "1"), (175, "2"), (235, "C3"), (300, "R4"), (360, "C5"), (420, "R6"), (480, "C7"), (545, "XX")]
    for x, q in marks:
        d.line((x, 55, x, 760), fill=200, width=1)
        label(d, (x - 10, 50), q, 18)
        label(d, (x - 6, 735), rng.choice(["+", "-"]) if q[0] in "CR" else "", 22)
    channels = [("PNEUMO T", 140), ("PNEUMO A", 270), ("EDA", 430), ("CARDIO", 610)]
    for name, y in channels:
        label(d, (8, y - 60), name, 16)
        pts = []
        for x in range(20, 590, 2):
            near = min(abs(x - mx) for mx, q in marks if q.startswith("R"))
            react = math.exp(-((near - 15) / 18.0) ** 2) if x > 0 else 0
            if name.startswith("PNEUMO"):
                period = 9.0 + 2.5 * math.sin(x / 47.0) + 1.5 * math.sin(x / 13.0)
                v = 26 * math.sin(x / period + (0.5 if name.endswith("A") else 0)) * (1 - 0.6 * react) * (0.8 + 0.3 * math.sin(x / 71.0)) + rng.uniform(-2, 2)
            elif name == "EDA":
                v = -70 * react - 10 * math.sin(x / 80.0) + rng.uniform(-1.5, 1.5)
            else:
                beat = (x % 14) / 14.0
                v = -30 * react - 18 * (beat if beat < 0.3 else (1 - beat) * 0.43) + rng.uniform(-1, 1)
            pts.append((x, y + v))
        d.line(pts, fill=10, width=2)
    # Examiner's pen notes on the chart, as on a real paper chart.
    for text, at in [("cough", (150, 330)), ("deep breath", (400, 330)), ("move", (250, 520)), ("EDA rise", (310, 360))]:
        label(d, at, text, 18, "Inkfree.ttf", 0)
    d.line((140, 345, 200, 345), fill=0, width=2)
    label(d, (20, 770), "Score: R4 -2  R6 -3   total -7   DI", 20, "LHANDW.TTF", 0)
    return img


def polygraph_instrument(rng):
    """Subject 5: the examinee with the polygraph sensors attached, labelled."""
    img = Image.new("L", (W, H), 248)
    d = ImageDraw.Draw(img)
    # Seated person, front view, simple shapes.
    d.ellipse((240, 60, 360, 190), outline=20, width=4)
    d.polygon([(200, 210), (400, 210), (420, 480), (180, 480)], outline=20, width=4)
    d.line((200, 220, 120, 420), fill=20, width=14)   # right arm
    d.line((400, 220, 480, 420), fill=20, width=14)   # left arm
    d.rectangle((150, 480, 450, 520), outline=20, width=4)  # seat
    d.line((200, 520, 190, 720), fill=20, width=12)
    d.line((400, 520, 410, 720), fill=20, width=12)
    # Sensors.
    d.rectangle((195, 270, 405, 292), fill=60)   # thoracic tube
    d.rectangle((188, 380, 412, 402), fill=60)   # abdominal tube
    d.polygon([(146, 290), (172, 300), (152, 350), (126, 340)], fill=90)  # cuff on the upper arm
    d.ellipse((470, 420, 490, 440), fill=0); d.ellipse((488, 428, 508, 448), fill=0)  # finger plates
    d.rectangle((160, 505, 440, 515), fill=120)  # seat pad
    for text, at, to in [("PNEUMOGRAPH (thoracic)", (330, 230), (300, 280)), ("PNEUMOGRAPH (abdominal)", (300, 420), (300, 392)),
                         ("CARDIOSPHYGMOGRAPH cuff", (20, 200), (150, 310)), ("EDA finger electrodes", (330, 470), (480, 430)),
                         ("MOTION SENSOR seat pad", (40, 560), (200, 510))]:
        leader(d, to, (at[0] + 10, at[1] + 10))
        label(d, at, text, 18, bg=248)
    label(d, (30, 15), "POLYGRAPH: 4 COMPONENTS", 26, "consolab.ttf")
    label(d, (30, 740), "Breathing, blood pressure, skin conductance, movement", 19, "arial.ttf")
    return img


def bullet_striations(rng):
    """Subject 6: a comparison microscope view: questioned and test bullets, striations lining up."""
    img = Image.new("L", (W, H), 245)
    d = ImageDraw.Draw(img)
    cx, cy, r = W / 2, 380, 270
    field = Image.new("L", (W, H), 0)
    fd = ImageDraw.Draw(field)
    fd.ellipse((cx - r, cy - r, cx + r, cy + r), fill=255)
    bullet = Image.new("L", (W, H), 160)
    bd = ImageDraw.Draw(bullet)
    # Land and groove impressions as broad bands, slanted by the twist.
    for k in range(-2, 6):
        x = 60 + k * 110
        bd.polygon([(x, 0), (x + 55, 0), (x + 55 + 60, H), (x + 60, H)], fill=135)
    # Striations: the same random pattern on both halves, the right half nudged down.
    lines = [(rng.uniform(40, 560), rng.uniform(1, 4), rng.randint(60, 220)) for _ in range(90)]
    for x, wdt, shade in lines:
        bd.line((x, 0, x + 60, 400), fill=shade, width=int(wdt))
        bd.line((x + 60 * 1.02, 400, x + 60 * 1.02 + 60 * 0.95, H), fill=shade, width=int(wdt))
    img.paste(bullet.filter(ImageFilter.GaussianBlur(0.7)), (0, 0), field)
    d.ellipse((cx - r, cy - r, cx + r, cy + r), outline=0, width=8)
    d.line((cx, cy - r, cx, cy + r), fill=0, width=4)
    label(d, (cx - 70, cy - r + 40), "Q", 40, fill=0, bg=245)
    label(d, (cx + 30, cy - r + 40), "K", 40, fill=0, bg=245)
    label(d, (30, 680), "COMPARISON MICROSCOPE  Q = questioned  K = test fired", 19, "consolab.ttf")
    label(d, (30, 712), "Striations line up across the dividing line:", 20, "arial.ttf")
    label(d, (30, 740), "fired from the same barrel", 20, "arialbd.ttf")
    return img


def cartridge_anatomy(rng):
    """Subject 6: a cartridge cut in half, its four parts labelled."""
    img = Image.new("L", (W, H), 248)
    d = ImageDraw.Draw(img)
    x0, x1 = 200, 330
    # Bullet (ogive) on top, case below, primer in the base.
    d.polygon([(x0 + 5, 260), (x0 + 15, 170), (x0 + 40, 100), (265, 80), (290, 100), (x1 - 15, 170), (x1 - 5, 260)], fill=110, outline=0)
    d.rectangle((x0, 250, x1, 640), fill=200, outline=0, width=4)
    d.rectangle((x0 + 14, 262, x1 - 14, 610), fill=245)
    for _ in range(260):  # powder grains
        x, y = rng.uniform(x0 + 18, x1 - 18), rng.uniform(268, 600)
        rr = rng.uniform(2, 5)
        d.ellipse((x - rr, y - rr, x + rr, y + rr), fill=rng.randint(30, 90))
    d.rectangle((x0 - 12, 640, x1 + 12, 668), fill=170, outline=0, width=3)   # rim
    d.rectangle((x0 + 6, 620, x1 - 6, 640), fill=120)  # extractor groove
    d.rectangle((248, 640, 282, 668), fill=60)  # primer
    d.line((265, 610, 265, 640), fill=0, width=3)  # flash hole
    for text, at, to in [("1  BULLET", (380, 120), (300, 150)), ("2  CASE (brass)", (380, 300), (x1, 320)),
                         ("3  GUNPOWDER", (380, 450), (300, 460)), ("4  PRIMER", (380, 650), (282, 655)),
                         ("RIM", (40, 690), (x0 - 10, 655)), ("FLASH HOLE", (20, 590), (262, 625))]:
        leader(d, to, (at[0] - 6, at[1] + 12))
        label(d, at, text, 21)
    label(d, (30, 20), "PARTS OF A CARTRIDGE (center-fire)", 24, "consolab.ttf")
    label(d, (30, 740), "Firing pin strikes primer > powder burns > bullet out", 19, "arial.ttf")
    return img


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    save(fingerprint(), "fingerprint")
    save(blood_spatter(random.Random(7)), "blood_spatter")
    save(shoe_print(random.Random(11)), "shoe_print")
    save(ransom_note(random.Random(5)), "ransom_note")
    save(cartridge_headstamp(random.Random(3)), "cartridge_headstamp")
    save(photo_scale(random.Random(21)), "photo_scale")
    save(lens_fstops(random.Random(22)), "lens_fstops")
    save(fingerprint_patterns(random.Random(23)), "fingerprint_patterns")
    save(dna_profile(random.Random(24)), "dna_profile")
    save(tlc_plate(random.Random(25)), "tlc_plate")
    save(poison_label(random.Random(26)), "poison_label")
    save(signature_comparison(random.Random(27)), "signature_comparison")
    save(altered_check(random.Random(28)), "altered_check")
    save(polygraph_chart(random.Random(29)), "polygraph_chart")
    save(polygraph_instrument(random.Random(30)), "polygraph_instrument")
    save(bullet_striations(random.Random(31)), "bullet_striations")
    save(cartridge_anatomy(random.Random(32)), "cartridge_anatomy")
