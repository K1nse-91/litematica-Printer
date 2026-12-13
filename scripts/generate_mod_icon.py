"""Generate both bundled 256×256 icons with Pillow."""

from io import BytesIO
from pathlib import Path

from PIL import Image, ImageDraw

SIZE = 256
SCALE = 4
ROOT = Path(__file__).resolve().parents[1]
ICON_PATHS = (
    ROOT / "src/main/resources/assets/litematica-printer/icon.png",
    ROOT / "fabricWrapper/src/main/resources/assets/litematica-printer-wrapper/icon.png",
)


def generate_icon() -> bytes:
    image = Image.new("RGBA", (SIZE * SCALE, SIZE * SCALE))
    draw = ImageDraw.Draw(image)

    def scaled(points):
        return [(round(x * SCALE), round(y * SCALE)) for x, y in points]

    def tile(inset, radius, color):
        draw.rounded_rectangle(
            (inset * SCALE, inset * SCALE, (SIZE - inset) * SCALE, (SIZE - inset) * SCALE),
            radius=radius * SCALE,
            fill=color,
        )

    def polygon(points, color):
        draw.polygon(scaled(points), fill=color)

    def line(points, color, width):
        draw.line(scaled(points), fill=color, width=width * SCALE, joint="curve")

    tile(8, 53, "#253954")
    tile(11, 50, "#102139")

    # Projection above the printed cube, with four alignment marks.
    line([(49, 75), (49, 50), (72, 50)], "#416681", 4)
    line([(184, 50), (207, 50), (207, 75)], "#416681", 4)
    line([(49, 178), (49, 203), (72, 203)], "#416681", 4)
    line([(184, 203), (207, 203), (207, 178)], "#416681", 4)
    line([(128, 44), (187, 78), (128, 112), (69, 78), (128, 44)], "#79F7E7", 5)
    line([(69, 78), (69, 98)], "#4AB9C5", 4)
    line([(128, 112), (128, 130)], "#4AB9C5", 4)
    line([(187, 78), (187, 98)], "#4AB9C5", 4)

    polygon([(128, 91), (187, 125), (187, 177), (128, 212), (69, 177), (69, 125)], "#060F1F")
    polygon([(128, 94), (183, 126), (128, 158), (73, 126)], "#72F9DF")
    polygon([(73, 126), (128, 158), (128, 206), (73, 174)], "#36AAC6")
    polygon([(128, 158), (183, 126), (183, 174), (128, 206)], "#596BDA")
    line([(73, 126), (128, 158), (183, 126)], "#B3FFEE", 3)

    result = BytesIO()
    image.resize((SIZE, SIZE), Image.Resampling.LANCZOS).save(result, "PNG", optimize=True)
    return result.getvalue()


if __name__ == "__main__":
    png = generate_icon()
    for path in ICON_PATHS:
        path.write_bytes(png)
