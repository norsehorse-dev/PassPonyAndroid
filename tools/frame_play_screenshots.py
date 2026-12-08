#!/usr/bin/env python3
"""Captioned Play screenshots (phone and tablet) and localized feature graphics.

Run from the repo root after tools/play_screenshots.py:

    python3 tools/frame_play_screenshots.py

Reads the raw captures in fastlane/metadata/android/<locale>/images/phoneScreenshots
and writes the Play overlay in fastlane/play/<locale>/images/:
phoneScreenshots (1080x1920), sevenInchScreenshots and tenInchScreenshots
(2560x1440), and featureGraphic.png (1024x500: the app icon, the name and a
translated tagline on the icon's orange gradient).

Headlines live in tools/play_captions.json: per locale a tagline and one
[headline, subline] pair per screen, in the order of SHOTS.

Needs Pillow (pip3 install pillow). Fonts are the ones the iOS set uses:
Inter Display if installed, else the system fonts; Simplified Chinese
needs a CJK font (PingFang, Hiragino Sans GB or STHeiti). Override with
FRAME_FONT_BOLD / FRAME_FONT_REGULAR (and FRAME_FONT_CJK_BOLD /
FRAME_FONT_CJK_REGULAR for zh-CN).
"""
import glob, json, os, sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter, ImageFont

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
CAPS = json.load(open(os.path.join(REPO, "tools", "play_captions.json"), encoding="utf-8"))
SHOTS = ["1_store", "2_entry", "3_sync", "4_backup", "5_generator"]

W, H = 1080, 1920
C1, C2 = (0xFD, 0xA1, 0x32), (0xF4, 0x5A, 0x1C)   # the app icon: amber to red-orange
INK = (0x6B, 0x26, 0x08)

BOLD_FONTS = [
    os.environ.get("FRAME_FONT_BOLD", ""),
    "/usr/share/fonts/opentype/inter/InterDisplay-Bold.otf",
    "/Library/Fonts/InterDisplay-Bold.otf",
    os.path.expanduser("~/Library/Fonts/InterDisplay-Bold.otf"),
    "/System/Library/Fonts/SFNSRounded.ttf",
    "/System/Library/Fonts/Supplemental/Arial Bold.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
]
REGULAR_FONTS = [
    os.environ.get("FRAME_FONT_REGULAR", ""),
    "/usr/share/fonts/opentype/inter/InterDisplay-Medium.otf",
    "/Library/Fonts/InterDisplay-Medium.otf",
    os.path.expanduser("~/Library/Fonts/InterDisplay-Medium.otf"),
    "/System/Library/Fonts/SFNS.ttf",
    "/System/Library/Fonts/Supplemental/Arial.ttf",
    "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
]
# Font collections (.ttc) are searched for a Simplified Chinese face in the
# wanted weight, so the order of faces inside the file doesn't matter.
CJK_BOLD_FONTS = [
    os.environ.get("FRAME_FONT_CJK_BOLD", ""),
    "/System/Library/Fonts/PingFang.ttc",
    "/System/Library/Fonts/Hiragino Sans GB.ttc",
    "/System/Library/Fonts/STHeiti Medium.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Bold.ttc",
]
CJK_REGULAR_FONTS = [
    os.environ.get("FRAME_FONT_CJK_REGULAR", ""),
    "/System/Library/Fonts/PingFang.ttc",
    "/System/Library/Fonts/Hiragino Sans GB.ttc",
    "/System/Library/Fonts/STHeiti Light.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Medium.ttc",
    "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc",
]
CJK_FAMILY_HINTS = ("SC", "GB", "STHeiti", "Heiti")
BOLD_STYLES = ("Semibold", "SemiBold", "Bold", "W6", "Medium")
REGULAR_STYLES = ("Medium", "Regular", "W3", "Light")


def collection_face(path, size, styles):
    """The best face in a .ttc: a Simplified Chinese family in the first
    style of `styles` that the collection has."""
    faces = []
    for index in range(64):
        try:
            f = ImageFont.truetype(path, size, index=index)
        except OSError:
            break
        family, style = f.getname()
        faces.append((family or "", style or "", f))
    if not faces:
        return None
    sc = [x for x in faces if any(h in x[0] for h in CJK_FAMILY_HINTS)] or faces
    for want in styles:
        for family, style, f in sc:
            if style.replace(" ", "") == want:
                return f
    return sc[0][2]


def font(candidates, size):
    """The first candidate that exists. macOS's SF fonts are variable fonts
    that load at their Regular weight, so the bold list asks for Bold and
    the regular list for Medium when the font has those named instances."""
    bold = candidates in (BOLD_FONTS, CJK_BOLD_FONTS)
    for path in candidates:
        if path and Path(path).exists():
            if path.lower().endswith(".ttc"):
                f = collection_face(path, size, BOLD_STYLES if bold else REGULAR_STYLES)
                if f is None:
                    continue
                return f
            f = ImageFont.truetype(path, size)
            for name in (["Bold", "Semibold"] if bold else ["Medium", "Regular"]):
                try:
                    f.set_variation_by_name(name)
                    break
                except Exception:
                    continue
            return f
    sys.exit("No usable font found; set FRAME_FONT_BOLD and FRAME_FONT_REGULAR")


def fonts(locale):
    """(bold, regular) candidate lists for a locale."""
    if locale.startswith("zh"):
        return CJK_BOLD_FONTS, CJK_REGULAR_FONTS
    return BOLD_FONTS, REGULAR_FONTS


def gradient(w, h):
    g = Image.new("RGB", (w, h))
    px = g.load()
    for y in range(h):
        for x in range(w):
            t = (x / w * 0.45 + y / h * 0.55)
            px[x, y] = tuple(int(C1[i] + (C2[i] - C1[i]) * t) for i in range(3))
    return g


BG = None


def wrap(draw, text, f, maxw, cjk):
    if draw.textlength(text, font=f) <= maxw:
        return [text]
    units = list(text) if cjk else text.split(" ")
    sep = "" if cjk else " "
    best = None
    for i in range(1, len(units)):
        a, b = sep.join(units[:i]), sep.join(units[i:])
        # CJK: only break after punctuation, never inside a word.
        if cjk and units[i - 1] not in "，。、：；！？":
            continue
        wmax = max(draw.textlength(a, font=f), draw.textlength(b, font=f))
        if wmax <= maxw and (best is None or wmax < best[0]):
            best = (wmax, [a, b])
    return best[1] if best else None


def fit(draw, text, spec, size, maxw, max_lines, cjk):
    while size > 30:
        f = font(spec, size)
        lines = wrap(draw, text, f, maxw, cjk)
        if lines and len(lines) <= max_lines:
            return f, lines
        size -= 2
    f = font(spec, size)
    return f, [text]


def rounded(im, r):
    m = Image.new("L", im.size, 0)
    ImageDraw.Draw(m).rounded_rectangle([0, 0, im.size[0] - 1, im.size[1] - 1], r, fill=255)
    out = Image.new("RGBA", im.size)
    out.paste(im, (0, 0), m)
    return out


def frame(raw_path, locale, idx):
    global BG
    if BG is None:
        BG = gradient(W, H)
    head, sub = CAPS[locale]["shots"][idx]
    cjk = locale in ("ja-JP", "zh-CN", "ko-KR")
    hb, sm = fonts(locale)
    canvas = BG.copy().convert("RGBA")
    d = ImageDraw.Draw(canvas)

    hf, hl = fit(d, head, hb, 86 if not cjk else 80, W - 140, 2, cjk)
    sf, sl = fit(d, sub, sm, 42 if not cjk else 40, W - 160, 2, cjk)
    y = 120
    lh = int(hf.size * 1.18)
    for line in hl:
        d.text((W // 2, y), line, font=hf, fill="white", anchor="ma")
        y += lh
    y += 18
    for line in sl:
        d.text((W // 2, y), line, font=sf, fill=(255, 255, 255, 222), anchor="ma")
        y += int(sf.size * 1.32)

    # Phone: screenshot inside a dark bezel, bottom running off the canvas.
    shot = Image.open(raw_path).convert("RGB")
    sw = 820
    sh_ = int(shot.height * sw / shot.width)
    shot = shot.resize((sw, sh_), Image.LANCZOS)
    bez = 16
    top = max(y + 56, 560)
    phone = Image.new("RGBA", (sw + 2 * bez, sh_ + 2 * bez), (0, 0, 0, 0))
    ImageDraw.Draw(phone).rounded_rectangle([0, 0, phone.width - 1, phone.height - 1], 70, fill=(24, 20, 18, 255))
    phone.alpha_composite(rounded(shot, 56), (bez, bez))
    px = (W - phone.width) // 2

    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([px + 10, top + 24, px + phone.width - 10, top + phone.height + 24], 70, fill=(*INK, 130))
    shadow = shadow.filter(ImageFilter.GaussianBlur(28))
    canvas.alpha_composite(shadow)
    canvas.alpha_composite(phone, (px, top))
    return canvas.convert("RGB")


def feature_graphic(locale, out):
    """1024x500: icon on the left, name and two tagline lines on the right."""
    im = gradient(1024, 500).convert("RGBA")
    icon = Image.open(os.path.join(REPO, "fastlane", "metadata", "android", "en-US", "images", "icon.png")).convert("RGB")
    size = 280
    icon = rounded(icon.resize((size, size), Image.LANCZOS), 62)
    x, y = 96, (500 - size) // 2
    shadow = Image.new("RGBA", im.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([x + 4, y + 14, x + size - 4, y + size + 14], 62, fill=(*INK, 150))
    im.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(18)))
    im.alpha_composite(icon, (x, y))
    d = ImageDraw.Draw(im)
    latin_bold = BOLD_FONTS
    name_size = 108
    while d.textlength("PassPony", font=font(latin_bold, name_size)) > 520 and name_size > 60:
        name_size -= 2
    d.text((432, 196), "PassPony", font=font(latin_bold, name_size), fill="white", anchor="ls")
    _, med = fonts(locale)
    lines = CAPS[locale]["tagline"].split("\n")
    size = 31
    f = font(med, size)
    while max(d.textlength(l, font=f) for l in lines) > 540 and size > 18:
        size -= 1
        f = font(med, size)
    ty = 254
    for l in lines:
        d.text((436, ty), l, font=f, fill=(255, 255, 255, 235), anchor="ls")
        ty += int(size * 1.42)
    os.makedirs(os.path.dirname(out), exist_ok=True)
    im.convert("RGB").save(out, optimize=True)


# ── tablet (landscape 16:9) ─────────────────────────────────────────────
TW, TH = 2560, 1440


def tablet_frame(raw_path, locale, idx):
    head, sub = CAPS[locale]["shots"][idx]
    cjk = locale in ("ja-JP", "zh-CN", "ko-KR")
    hb, sm = fonts(locale)
    canvas = gradient(TW, TH).convert("RGBA") if not hasattr(tablet_frame, "bg") else tablet_frame.bg.copy()
    tablet_frame.bg = canvas.copy()
    d = ImageDraw.Draw(canvas)
    colw = 1180
    hf, hl = fit(d, head, hb, 120 if not cjk else 110, colw, 3, cjk)
    sf, sl = fit(d, sub, sm, 58 if not cjk else 54, colw, 3, cjk)
    block = len(hl) * int(hf.size * 1.15) + 36 + len(sl) * int(sf.size * 1.35)
    y = (TH - block) // 2
    x = 170
    for line in hl:
        d.text((x, y), line, font=hf, fill="white")
        y += int(hf.size * 1.15)
    y += 36
    for line in sl:
        d.text((x, y), line, font=sf, fill=(255, 255, 255, 222))
        y += int(sf.size * 1.35)

    shot = Image.open(raw_path).convert("RGB")
    sw = 760
    sh_ = int(shot.height * sw / shot.width)
    shot = shot.resize((sw, sh_), Image.LANCZOS)
    bez = 16
    phone = Image.new("RGBA", (sw + 2 * bez, sh_ + 2 * bez), (0, 0, 0, 0))
    ImageDraw.Draw(phone).rounded_rectangle([0, 0, phone.width - 1, phone.height - 1], 66, fill=(24, 20, 18, 255))
    phone.alpha_composite(rounded(shot, 52), (bez, bez))
    px, top = 1560, 110
    shadow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle([px + 10, top + 24, px + phone.width - 10, top + phone.height + 24], 66, fill=(*INK, 130))
    canvas.alpha_composite(shadow.filter(ImageFilter.GaussianBlur(30)))
    canvas.alpha_composite(phone, (px, top))
    return canvas.convert("RGB")


def build_tablets(raw_root, out_root):
    for locale in CAPS:
        src = os.path.join(raw_root, locale, "images", "phoneScreenshots")
        if not os.path.isdir(src):
            continue
        for kind in ("sevenInchScreenshots", "tenInchScreenshots"):
            os.makedirs(os.path.join(out_root, locale, "images", kind), exist_ok=True)
        for i, name in enumerate(SHOTS):
            p = os.path.join(src, name + ".png")
            if not os.path.exists(p):
                continue
            im = tablet_frame(p, locale, i)
            for kind in ("sevenInchScreenshots", "tenInchScreenshots"):
                im.save(os.path.join(out_root, locale, "images", kind, name + ".png"), optimize=True)
        print(locale, "tablet done")


def main():
    raw_root = os.path.join(REPO, "fastlane", "metadata", "android")
    out_root = os.path.join(REPO, "fastlane", "play")
    for locale in CAPS:
        src = os.path.join(raw_root, locale, "images", "phoneScreenshots")
        if not os.path.isdir(src):
            print("skip", locale, "(no raw shots)")
            continue
        dst = os.path.join(out_root, locale, "images", "phoneScreenshots")
        os.makedirs(dst, exist_ok=True)
        for i, name in enumerate(SHOTS):
            p = os.path.join(src, name + ".png")
            if os.path.exists(p):
                frame(p, locale, i).save(os.path.join(dst, name + ".png"), optimize=True)
        print(locale, "phone done")
    build_tablets(raw_root, out_root)
    for locale in CAPS:
        feature_graphic(locale, os.path.join(out_root, locale, "images", "featureGraphic.png"))
    print("feature graphics done")


if __name__ == "__main__":
    main()
