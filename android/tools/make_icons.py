"""Cut the Magpie logo into Android icon layers.

Usage (inside android/): python tools/make_icons.py art/magpie-logo.webp app/src/main/res art
The crop box below is measured for art/magpie-logo.webp; re-measure it for a new logo.
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageChops

src_path, res_dir, out_dir = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
out_dir.mkdir(parents=True, exist_ok=True)
src = Image.open(src_path).convert("RGB")
W, H = src.size
lum = src.convert("L")

# --- find the tile (dark) and the M (bright rim) -------------------------------------
tile = lum.point(lambda v: 255 if v < 120 else 0).getbbox()          # black tile on white
tx0, ty0, tx1, ty1 = tile
# the M sits at about (278,320)-(975,898); keep ~60px of tile around it, clear of the round corners
inner = (210, 255, 1045, 965)
crop = src.crop(inner)
clum = crop.convert("L")

# the M: its glossy rim is bright; flood the outside from the crop's corners, the rest is M
rim = clum.point(lambda v: 255 if v > 42 else 0).filter(ImageFilter.MaxFilter(3))
flood = rim.copy()
seeds = [(0, 0), (flood.width - 1, 0), (0, flood.height - 1), (flood.width - 1, flood.height - 1)]
# the holes beside the arrow are near-pure black pockets, darker than the tile; seed from them too
for y in range(0, clum.height, 6):
    for x in range(0, clum.width, 6):
        if clum.getpixel((x, y)) <= 4:
            seeds.append((x, y))
for c in seeds:
    if flood.getpixel(c) == 0:
        ImageDraw.floodfill(flood, c, 128)
mask = flood.point(lambda v: 0 if v == 128 else 255)                   # outside -> 0, M -> 255
mask = mask.filter(ImageFilter.MinFilter(3))                          # undo the rim dilation
mask = mask.filter(ImageFilter.GaussianBlur(1.2)).point(lambda v: 255 if v > 127 else 0)
mbox = mask.getbbox()
print("tile", tile, "inner", inner, "M box in crop", mbox)
mx0, my0, mx1, my1 = mbox
mcx, mcy = (mx0 + mx1) / 2, (my0 + my1) / 2
mw, mh = mx1 - mx0, my1 - my0

# --- adaptive foreground: full-bleed, M inside the 66dp safe circle of a 108dp canvas ---
# M's rounded corners let it sit a little past the circle; 60/108 of the width reads well
canvas_px = round(mw * 108 / 50)   # M 50dp wide: its corners stay inside the 66dp safe circle
bg = tuple(int(v) for v in crop.resize((1, 1), Image.Resampling.BOX).getpixel((0, 0)))
edge = [crop.getpixel((x, y)) for x, y in [(4, 4), (crop.width - 5, 4), (4, crop.height - 5), (crop.width - 5, crop.height - 5)]]
fill = tuple(sum(p[i] for p in edge) // len(edge) for i in range(3))
print("fill colour", fill, "canvas", canvas_px)

big = Image.new("RGB", (canvas_px, canvas_px), fill)
feather = Image.new("L", crop.size, 0)
f = 36
ImageDraw.Draw(feather).rounded_rectangle((f // 2, f // 2, crop.width - f // 2, crop.height - f // 2), radius=f, fill=255)
feather = feather.filter(ImageFilter.GaussianBlur(f / 2.5))
ox, oy = round(canvas_px / 2 - mcx), round(canvas_px / 2 - mcy)
big.paste(crop, (ox, oy), feather)

# silhouette on the same canvas, for monochrome + notification icons.
# the slits beside the arrow are thin, so thin the strokes a little or they close up when small
sil = Image.new("L", (canvas_px, canvas_px), 0)
sil.paste(mask.filter(ImageFilter.MinFilter(9)), (ox, oy))
sil_small = Image.new("L", (canvas_px, canvas_px), 0)
sil_small.paste(mask.filter(ImageFilter.MinFilter(27)), (ox, oy))

hex_fill = "#FF%02X%02X%02X" % fill
dens = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
for d, k in dens.items():
    n = round(108 * k)
    folder = res_dir / f"mipmap-{d}"
    folder.mkdir(parents=True, exist_ok=True)
    big.resize((n, n), Image.Resampling.LANCZOS).save(folder / "ic_launcher_foreground.png", optimize=True)
    mono = Image.new("RGBA", (n, n), (255, 255, 255, 0))
    mono.putalpha(sil.resize((n, n), Image.Resampling.LANCZOS))
    # monochrome layer: slightly smaller so themed icons look balanced
    m2 = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    small = mono.resize((round(n * 0.86), round(n * 0.86)), Image.Resampling.LANCZOS)
    m2.paste(small, ((n - small.width) // 2, (n - small.height) // 2))
    m2.save(folder / "ic_launcher_monochrome.png", optimize=True)

    # notification icon: 24dp, white silhouette, 2dp padding
    s = round(24 * k)
    pad = round(2 * k)
    box = sil_small.crop(sil_small.getbbox())
    inner_px = s - 2 * pad
    scale = min(inner_px / box.width, inner_px / box.height)
    sm = box.resize((max(1, round(box.width * scale)), max(1, round(box.height * scale))), Image.Resampling.LANCZOS)
    note = Image.new("RGBA", (s, s), (255, 255, 255, 0))
    a = Image.new("L", (s, s), 0)
    a.paste(sm, ((s - sm.width) // 2, (s - sm.height) // 2))
    note.putalpha(a)
    dfolder = res_dir / f"drawable-{d}"
    dfolder.mkdir(parents=True, exist_ok=True)
    note.save(dfolder / "ic_stat_magpie.png", optimize=True)

# 512 px store icon (square) and a rounded one for the README
store = big.resize((512, 512), Image.Resampling.LANCZOS)
store.save(out_dir / "icon-512.png", optimize=True)
r = Image.new("L", (512 * 4, 512 * 4), 0)
ImageDraw.Draw(r).rounded_rectangle((0, 0, r.width - 1, r.height - 1), radius=int(r.width * 0.225), fill=255)
rounded = store.convert("RGBA")
rounded.putalpha(r.resize((512, 512), Image.Resampling.LANCZOS))
rounded.save(out_dir / "icon-rounded.png", optimize=True)

# previews: circle, squircle and square masks, plus silhouette
prev = Image.new("RGB", (4 * 230, 230), (236, 238, 243))
# launchers show the middle 72dp of the 108dp canvas
c0 = round(canvas_px * 18 / 108)
visible = big.crop((c0, c0, canvas_px - c0, canvas_px - c0))
sil_vis = sil.crop((c0, c0, canvas_px - c0, canvas_px - c0))
for i, shape in enumerate(["circle", "squircle", "square", "mono"]):
    tile_img = visible.resize((200, 200), Image.Resampling.LANCZOS).convert("RGBA")
    m = Image.new("L", (800, 800), 0)
    dr = ImageDraw.Draw(m)
    if shape == "circle":
        dr.ellipse((0, 0, 799, 799), fill=255)
    elif shape == "squircle":
        dr.rounded_rectangle((0, 0, 799, 799), radius=260, fill=255)
    else:
        dr.rounded_rectangle((0, 0, 799, 799), radius=60, fill=255)
    if shape == "mono":
        t = Image.new("RGBA", (200, 200), (32, 58, 66, 255))
        glyph = Image.new("RGBA", (200, 200), (190, 236, 245, 255))
        s2 = sil_vis.resize((200, 200), Image.Resampling.LANCZOS).resize((172, 172), Image.Resampling.LANCZOS)
        ga = Image.new("L", (200, 200), 0); ga.paste(s2, (14, 14))
        t.paste(glyph, (0, 0), ga)
        tile_img = t
        m = Image.new("L", (800, 800), 0); ImageDraw.Draw(m).ellipse((0, 0, 799, 799), fill=255)
    tile_img.putalpha(ImageChops.multiply(tile_img.getchannel("A"), m.resize((200, 200), Image.Resampling.LANCZOS)))
    prev.paste(tile_img, (15 + i * 230, 15), tile_img)
prev.save(out_dir / "preview.png")
print("fill", hex_fill)
