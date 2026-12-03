#!/usr/bin/env python3
"""Draw the icons of the video page: favicon.svg, favicon.ico, apple-touch-icon.png and og-image.png.

The mark is the opening bracket and the F of the FundsXML logo on a dark tile, in the logo's colours
(bracket #AED8F0, letters #30302E). The social preview shows the logo and the series name in Manrope.
Run it again after changing a colour; publish-videos.py copies the files next to index.html.
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

HERE = Path(__file__).resolve().parent
BRAND = HERE.parent / "fundsxml" / "brand"
INK, SKY, WHITE = "#30302E", "#AED8F0", "#FFFFFF"

# the mark on a 64 x 64 grid: (x0, y0, x1, y1, colour)
TILE = 64
SHAPES = [
    (12, 12, 19, 52, SKY), (12, 12, 26, 18, SKY), (12, 46, 26, 52, SKY),   # [
    (30, 14, 38, 50, WHITE), (30, 14, 52, 21, WHITE), (30, 29, 48, 35, WHITE),   # F
]


def svg():
    rects = "".join(f'<rect x="{x0}" y="{y0}" width="{x1 - x0}" height="{y1 - y0}" fill="{c}"/>'
                    for x0, y0, x1, y1, c in SHAPES)
    return (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {TILE} {TILE}">'
            f'<rect width="{TILE}" height="{TILE}" rx="12" fill="{INK}"/>{rects}</svg>\n')


def png(size, rounded=True):
    scale = 16   # draw large, then shrink: clean edges at 16 px
    big = TILE * scale
    im = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    if rounded:
        d.rounded_rectangle((0, 0, big - 1, big - 1), radius=12 * scale, fill=INK)
    else:   # iOS rounds the corners itself
        d.rectangle((0, 0, big, big), fill=INK)
    for x0, y0, x1, y1, c in SHAPES:
        d.rectangle((x0 * scale, y0 * scale, x1 * scale - 1, y1 * scale - 1), fill=c)
    return im.resize((size, size), Image.LANCZOS)


def og_image(path):
    w, h = 1200, 630
    im = Image.new("RGB", (w, h), WHITE)
    d = ImageDraw.Draw(im)
    d.rectangle((0, h - 16, w, h), fill=SKY)
    logo = Image.open(BRAND / "fundsxml-logo-official.png").convert("RGBA")   # 417 x 100, not scaled: stays sharp
    im.paste(logo, (90, 150), logo)
    bold = ImageFont.truetype(str(BRAND / "Manrope-Bold.ttf"), 60)
    regular = ImageFont.truetype(str(BRAND / "Manrope-Regular.ttf"), 34)
    d.text((90, 330), "FundsXML Insights – Video Series", font=bold, fill=INK)
    d.text((90, 425), "Films on the open standard for fund data exchange:", font=regular, fill="#4b5563")
    d.text((90, 472), "for business, data specialists and engineers", font=regular, fill="#4b5563")
    im.save(path, optimize=True)


def main():
    (HERE / "favicon.svg").write_text(svg(), encoding="utf-8")
    png(48).save(HERE / "favicon.ico", sizes=[(16, 16), (32, 32), (48, 48)])
    png(180, rounded=False).convert("RGB").save(HERE / "apple-touch-icon.png", optimize=True)
    og_image(HERE / "og-image.png")
    print("wrote favicon.svg, favicon.ico, apple-touch-icon.png, og-image.png in", HERE)


if __name__ == "__main__":
    main()
