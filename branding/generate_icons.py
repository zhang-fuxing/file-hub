#!/usr/bin/env python3
"""Generate FileHub platform icons from the branding master artwork.

Usage (from the repository root):
    python branding/generate_icons.py

Requires Pillow: python -m pip install pillow
The script is deterministic and writes all platform-specific PNG/ICO assets.
"""

from __future__ import annotations

from pathlib import Path
from PIL import Image, ImageChops, ImageDraw

ROOT = Path(__file__).resolve().parent.parent
BRANDING_DIR = ROOT / "branding"
SOURCE = BRANDING_DIR / "file-hub-icon-source.png"
MASTER = BRANDING_DIR / "file-hub-icon.png"

ANDROID_RES = ROOT / "android-client" / "app" / "src" / "main" / "res"
DESKTOP_DIR = ROOT / "desktop-client"
DESKTOP_RES = DESKTOP_DIR / "src" / "main" / "resources" / "icons"
DESKTOP_ICONS = DESKTOP_DIR / "icons"
WEB_PUBLIC = ROOT / "frontend" / "public"
WEB_ASSETS = ROOT / "frontend" / "src" / "assets"

ANDROID_DENSITIES = {
    "mdpi": 48,
    "hdpi": 72,
    "xhdpi": 96,
    "xxhdpi": 144,
    "xxxhdpi": 192,
}

ICO_SIZES = [(16, 16), (20, 20), (24, 24), (32, 32), (40, 40), (48, 48), (64, 64), (128, 128), (256, 256)]
WEB_ICO_SIZES = [(16, 16), (24, 24), (32, 32), (48, 48), (64, 64)]


def load_master() -> Image.Image:
    source = SOURCE if SOURCE.exists() else MASTER
    image = Image.open(source).convert("RGB")
    return image


def rounded_icon(master: Image.Image, size: int, radius_ratio: float = 0.22, circle: bool = False) -> Image.Image:
    resized = master.resize((size, size), Image.Resampling.LANCZOS).convert("RGBA")
    mask = Image.new("L", (size, size), 0)
    draw = ImageDraw.Draw(mask)
    if circle:
        draw.ellipse((0, 0, size - 1, size - 1), fill=255)
    else:
        draw.rounded_rectangle((0, 0, size - 1, size - 1), radius=round(size * radius_ratio), fill=255)
    resized.putalpha(mask)
    return resized


def save_ico(image: Image.Image, path: Path, sizes: list[tuple[int, int]]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, format="ICO", sizes=sizes)


def extract_symbol(master: Image.Image) -> Image.Image:
    """Extract the white folder/hub symbol from the blue gradient background."""
    red, green, blue = master.split()
    minimum = ImageChops.darker(red, ImageChops.darker(green, blue))
    # Background min-channel < 150; symbol is near-white (>= 235). Smooth edge alpha in between.
    alpha = minimum.point(lambda v: max(0, min(255, round((v - 150) * 255 / (235 - 150)))))
    white = Image.new("RGB", master.size, (255, 255, 255))
    white.putalpha(alpha)
    bbox = alpha.getbbox()
    if bbox is None:
        raise RuntimeError("Could not locate the white symbol in the icon master")
    return white.crop(bbox)


def adaptive_background(size: int = 432) -> Image.Image:
    """Smooth diagonal gradient matching the master artwork palette."""
    stops = [
        (0.00, (11, 17, 42)),    # #0b112a
        (0.30, (17, 38, 99)),    # #112663
        (0.58, (34, 81, 194)),   # #2251c2
        (0.82, (79, 93, 221)),   # #4f5ddd
        (1.00, (107, 111, 240)), # #6b6ff0
    ]

    def color_at(t: float) -> tuple[int, int, int]:
        t = max(0.0, min(1.0, t))
        for index in range(1, len(stops)):
            t0, c0 = stops[index - 1]
            t1, c1 = stops[index]
            if t <= t1:
                k = (t - t0) / (t1 - t0)
                return tuple(round(c0[i] + (c1[i] - c0[i]) * k) for i in range(3))
        return stops[-1][1]

    # Render a small gradient first, then upscale for smooth banding-free output.
    grid = 256
    small = Image.new("RGB", (grid, grid))
    pixels = []
    for y in range(grid):
        for x in range(grid):
            # Bottom-left dark -> top-right bright.
            t = (x + (grid - 1 - y)) / (2 * (grid - 1))
            pixels.append(color_at(t))
    small.putdata(pixels)
    return small.resize((size, size), Image.Resampling.LANCZOS)


def build_android(master: Image.Image) -> None:
    for density, size in ANDROID_DENSITIES.items():
        folder = ANDROID_RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        rounded_icon(master, size).save(folder / "ic_launcher.png", optimize=True)
        rounded_icon(master, size, circle=True).save(folder / "ic_launcher_round.png", optimize=True)

    # Adaptive icon layers: 108dp canvas at xxxhdpi = 432px; keep symbol inside the 66dp safe zone.
    canvas = 432
    foreground = Image.new("RGBA", (canvas, canvas), (0, 0, 0, 0))
    symbol = extract_symbol(master)
    target_max = round(canvas * 0.45)
    scale = target_max / max(symbol.size)
    symbol = symbol.resize((round(symbol.width * scale), round(symbol.height * scale)), Image.Resampling.LANCZOS)
    foreground.alpha_composite(symbol, ((canvas - symbol.width) // 2, (canvas - symbol.height) // 2))

    xxxhdpi = ANDROID_RES / "mipmap-xxxhdpi"
    xxxhdpi.mkdir(parents=True, exist_ok=True)
    foreground.save(xxxhdpi / "ic_launcher_foreground.png", optimize=True)
    adaptive_background(canvas).save(xxxhdpi / "ic_launcher_background.png", optimize=True)


def build_desktop(master: Image.Image) -> None:
    DESKTOP_RES.mkdir(parents=True, exist_ok=True)
    DESKTOP_ICONS.mkdir(parents=True, exist_ok=True)
    rounded_icon(master, 512).save(DESKTOP_ICONS / "file-hub.png", optimize=True)
    rounded_icon(master, 512).save(DESKTOP_RES / "file-hub.png", optimize=True)
    ico_source = rounded_icon(master, 256)
    save_ico(ico_source, DESKTOP_ICONS / "file-hub.ico", ICO_SIZES)


def build_web(master: Image.Image) -> None:
    WEB_PUBLIC.mkdir(parents=True, exist_ok=True)
    (WEB_PUBLIC / "icons").mkdir(parents=True, exist_ok=True)
    WEB_ASSETS.mkdir(parents=True, exist_ok=True)

    rounded_icon(master, 256).save(WEB_ASSETS / "file-hub-icon.png", optimize=True)
    rounded_icon(master, 32).save(WEB_PUBLIC / "favicon-32x32.png", optimize=True)
    save_ico(rounded_icon(master, 256), WEB_PUBLIC / "favicon.ico", WEB_ICO_SIZES)

    # iOS/PWA icons should be opaque squares; the OS applies its own corner mask.
    master.resize((180, 180), Image.Resampling.LANCZOS).save(WEB_PUBLIC / "apple-touch-icon.png", optimize=True)
    master.resize((192, 192), Image.Resampling.LANCZOS).save(WEB_PUBLIC / "icons" / "icon-192.png", optimize=True)
    master.resize((512, 512), Image.Resampling.LANCZOS).save(WEB_PUBLIC / "icons" / "icon-512.png", optimize=True)


def main() -> None:
    master = load_master()
    master.resize((1024, 1024), Image.Resampling.LANCZOS).save(MASTER, optimize=True)
    build_android(master)
    build_desktop(master)
    build_web(master)
    print("Generated Android, Desktop and Web icons from", SOURCE if SOURCE.exists() else MASTER)


if __name__ == "__main__":
    main()