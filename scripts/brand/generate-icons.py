#!/usr/bin/env python3
"""Builds every NEXA icon from the brand source image.

Run from the repo root:  python3 scripts/brand/generate-icons.py

Inputs (committed):
  assets/brand/nexa-emblem.png      transparent emblem cutout (robot head + orbit ring)
  assets/brand/nexa-logo-1024.png   the full lockup, kept for reference and the splash

Outputs:
  public/icons/*.png                PWA / favicon / apple-touch icons
  public/icon.svg                   the raster logo wrapped in an SVG (keeps old links working)
  native/android/res/mipmap-*/*.png Android launcher icons (legacy + adaptive foreground)
  native/android/res/drawable-nodpi/nexa_splash_logo.png  launch-theme splash icon

Nothing here is generated at build time: CI copies native/android/res as-is, and the web
icons are served straight from public/, so the PNGs are committed.
"""
from pathlib import Path
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[2]
EMBLEM = ROOT / "assets/brand/nexa-emblem.png"
LOGO = ROOT / "assets/brand/nexa-logo-1024.png"

# The approved splash uses this exact pair.
BG_CENTER = (12, 16, 96)     # #0c1060
BG_EDGE = (3, 3, 26)         # #03031a
GLOW_A = (34, 211, 238)      # #22d3ee cyan
GLOW_B = (217, 70, 239)      # #d946ef violet


def background(size):
    """Radial brand gradient, painted once and reused for every opaque icon."""
    y, x = np.mgrid[0:size, 0:size].astype(np.float32)
    cx = cy = (size - 1) / 2.0
    radius = np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / (size * 0.62)
    t = np.clip(radius, 0, 1)[..., None] ** 1.15
    center = np.array(BG_CENTER, dtype=np.float32)
    edge = np.array(BG_EDGE, dtype=np.float32)
    rgb = center * (1 - t) + edge * t
    # a whisper of brand glow so the icon is not a flat navy square
    gx = (x - cx) / size
    gy = (y - cy) / size
    halo = np.exp(-((gx * 2.1) ** 2 + (gy * 2.1) ** 2) * 2.4)[..., None]
    rgb = rgb + halo * (np.array(GLOW_A, dtype=np.float32) * 0.10)
    return Image.fromarray(np.clip(rgb, 0, 255).astype(np.uint8), "RGB").convert("RGBA")


def emblem(width_fraction, size, glow=True):
    """The emblem scaled to `width_fraction` of the canvas, centred, transparent elsewhere."""
    em = Image.open(EMBLEM).convert("RGBA")
    target_w = max(8, int(size * width_fraction))
    scale = target_w / em.width
    em = em.resize((target_w, max(1, int(em.height * scale))), Image.LANCZOS)
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    canvas.alpha_composite(em, ((size - em.width) // 2, (size - em.height) // 2))
    if glow:
        halo = canvas.filter(ImageFilter.GaussianBlur(size * 0.045))
        out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        out.alpha_composite(halo)
        out.alpha_composite(canvas)
        return out
    return canvas


def compose(size, width_fraction, radius_fraction=None, circular=False, with_bg=True, glow=True):
    base = background(size) if with_bg else Image.new("RGBA", (size, size), (0, 0, 0, 0))
    base.alpha_composite(emblem(width_fraction, size, glow))
    if circular or radius_fraction:
        mask = Image.new("L", (size, size), 0)
        draw = ImageDraw.Draw(mask)
        if circular:
            draw.ellipse((0, 0, size - 1, size - 1), fill=255)
        else:
            draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=int(size * radius_fraction), fill=255)
        base.putalpha(mask)
    return base


def save(image, path):
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, "PNG", optimize=True)
    return path


def main():
    icons = ROOT / "public/icons"
    web = {
        "icon-192.png": compose(192, 0.86),
        "icon-512.png": compose(512, 0.86),
        "icon-maskable-192.png": compose(192, 0.60),   # inside the 66% maskable safe zone
        "icon-maskable-512.png": compose(512, 0.60),
        "apple-touch-icon-180.png": compose(180, 0.84),  # iOS applies its own mask
        "favicon-32.png": compose(32, 0.92, glow=False),
        "favicon-16.png": compose(16, 0.96, glow=False),
        "nexa-share-1200x630.png": compose(630, 0.52),
    }
    for name, image in web.items():
        save(image, icons / name)

    # The old icon was a hand-written SVG; keep the same URL working with the real mark.
    import base64
    import io
    buf = io.BytesIO()
    compose(512, 0.86).save(buf, "PNG", optimize=True)
    b64 = base64.b64encode(buf.getvalue()).decode()
    (ROOT / "public/icon.svg").write_text(
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512" width="512" height="512">'
        f'<image href="data:image/png;base64,{b64}" width="512" height="512" /></svg>\n'
    )

    res = ROOT / "native/android/res"
    legacy = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for density, size in legacy.items():
        save(compose(size, 0.84, radius_fraction=0.22), res / f"mipmap-{density}/ic_launcher.png")
        save(compose(size, 0.80, circular=True), res / f"mipmap-{density}/ic_launcher_round.png")
        # Adaptive foreground: 108dp canvas, art inside the middle 66dp.
        fg = int(size * 108 / 48)
        save(compose(fg, 0.52, with_bg=False), res / f"mipmap-{density}/ic_launcher_foreground.png")

    save(compose(512, 0.92, with_bg=False), res / "drawable-nodpi/nexa_splash_logo.png")
    # Web splash: screen-blended over the dark stage, so no alpha channel is needed.
    # Flattened on black: the page blends it with mix-blend-mode:screen, so black adds nothing.
    splash = Image.new("RGB", (512, 512), (0, 0, 0))
    splash.paste(compose(512, 0.94, with_bg=False), (0, 0), compose(512, 0.94, with_bg=False))
    splash.save(icons / "nexa-splash-logo.jpg", "JPEG", quality=86, optimize=True)
    print("icons written: web", len(web) + 1, "| android", len(legacy) * 3 + 1)


if __name__ == "__main__":
    main()
