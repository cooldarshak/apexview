"""Render GrandVisor's white helmet / navy branding from a scalable outline.

Writes Android adaptive layers, legacy square/round icons, and TV banner.
Usage: python make_icon.py <res dir> <preview.png>
Requires Pillow and DejaVu Sans Bold (the previous generator's font).
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

NAVY = (9, 22, 48)
WHITE = (246, 245, 240)
S = 1728  # 108dp at 16x; supersample for crisp antialiasing
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}

# Outline traced from the supplied square GrandVisor artwork in its 1280-unit
# coordinate space. The top sweep, visor opening and lower chin are one
# continuous silhouette, so the negative space is transparent on every mask.
START = (450, 359)
CURVES = (
    ((570, 249), (806, 250), (937, 473)),
    ((942, 482), (940, 485), (930, 485)),
    ((775, 485), (581, 515), (574, 582)),
    ((569, 655), (774, 764), (963, 775)),
    ((977, 775), (980, 781), (976, 792)),
    ((963, 843), (943, 897), (922, 929)),
    ((915, 943), (907, 949), (894, 949)),
    ((730, 949), (565, 949), (402, 949)),
    ((389, 949), (382, 942), (382, 928)),
    ((382, 911), (382, 894), (382, 878)),
    ((382, 864), (387, 856), (397, 852)),
    ((414, 845), (433, 838), (449, 831)),
    ((470, 823), (482, 813), (489, 798)),
    ((507, 761), (520, 724), (530, 699)),
    ((545, 658), (467, 647), (329, 628)),
    ((310, 625), (300, 621), (303, 605)),
    ((320, 493), (412, 405), (512, 374)),
    ((613, 343), (723, 363), (832, 420)),
    ((740, 331), (595, 302), START),
)


def outline():
    """Sample cubic Beziers into a high-resolution drawing polygon."""
    points = [START]
    for a, b, end in CURVES:
        start = points[-1]
        for step in range(1, 65):
            t = step / 64
            u = 1 - t
            points.append(tuple(u**3 * start[i] + 3*u*u*t*a[i] +
                                3*u*t*t*b[i] + t**3*end[i] for i in (0, 1)))
    return points


def helmet(image, center, width):
    """Draw at the given center and width, preserving the original ratio."""
    points = outline()
    left = min(p[0] for p in points)
    right = max(p[0] for p in points)
    top = min(p[1] for p in points)
    bottom = max(p[1] for p in points)
    k = width / (right - left)
    cx, cy = (left + right) / 2, (top + bottom) / 2
    ImageDraw.Draw(image).polygon(
        [(center[0] + (x-cx)*k, center[1] + (y-cy)*k) for x, y in points],
        fill=WHITE)


def save(img, path, size):
    path.parent.mkdir(parents=True, exist_ok=True)
    img.resize(size, Image.Resampling.LANCZOS).save(path)


def render_banner(res):
    scale = 4
    banner = Image.new("RGB", (640*scale, 360*scale), NAVY)
    helmet(banner, (135*scale, 178*scale), 137*scale)
    draw = ImageDraw.Draw(banner)
    # Reproduce the two-line lockup of the supplied wide artwork.
    for label, x, y, height, max_width in (
        ("GrandVisor", 219, 158, 50, 360),
        ("Multiview", 223, 212, 34, 225),
    ):
        size = int(height*scale*1.4)
        while True:
            font = ImageFont.truetype("DejaVuSans-Bold.ttf", size)
            box = draw.textbbox((0, 0), label, font=font)
            if font.getlength(label) <= max_width*scale and box[3]-box[1] <= height*scale:
                break
            size -= 1
        draw.text((x*scale, y*scale-(box[1]+box[3])/2), label,
                  font=font, fill=WHITE)
    save(banner, res / "drawable-xhdpi/tv_banner.png", (640, 360))


def generate(res, preview):
    fg = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    # 38.9dp wide within the central 66dp adaptive-icon safe circle. Even the
    # corners of the artwork's bounding box fit inside all common masks.
    helmet(fg, (S/2, S/2-S*0.011), S*0.36)
    full = Image.new("RGBA", (S, S), NAVY+(255,))
    full.alpha_composite(fg)

    crop = int(S*18/108)
    legacy = full.crop((crop, crop, S-crop, S-crop))
    side = legacy.width
    square_mask = Image.new("L", legacy.size, 0)
    ImageDraw.Draw(square_mask).rounded_rectangle(
        (0, 0, side-1, side-1), radius=side//5, fill=255)
    round_mask = Image.new("L", legacy.size, 0)
    ImageDraw.Draw(round_mask).ellipse((0, 0, side-1, side-1), fill=255)
    square = legacy.copy()
    square.putalpha(square_mask)
    rounded = legacy.copy()
    rounded.putalpha(round_mask)
    for density, factor in DENSITIES.items():
        folder = res / f"mipmap-{density}"
        layer = round(108*factor)
        icon = round(48*factor)
        save(fg, folder/"ic_launcher_foreground.png", (layer, layer))
        save(square, folder/"ic_launcher.png", (icon, icon))
        save(rounded, folder/"ic_launcher_round.png", (icon, icon))

    save(rounded, preview, (512, 512))
    render_banner(res)


if __name__ == "__main__":
    generate(Path(sys.argv[1]), Path(sys.argv[2]))
