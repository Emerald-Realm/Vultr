"""Traces the badge art into outlines for build.py (in Blender).

python trace.py <repo> <outlines.json>   needs numpy, opencv, scikit-image, shapely, fonttools
"""
import json, sys
from pathlib import Path
import cv2, numpy as np
from fontTools.pens.recordingPen import DecomposingRecordingPen
from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont
from shapely.geometry import MultiPoint, Polygon
from shapely.ops import unary_union
from skimage import measure

repo, target = Path(sys.argv[1]), Path(sys.argv[2])
ART = repo / "core/ui/src/main/assets/badges"
HOURS = [1, 3, 5, 10, 20, 35, 50, 75, 100, 150, 250, 400, 500, 750, 1000]
UP = 6
SIZE = 150.0  # source pixels in one unit, so that a badge is about two units high
ROUND = (True, True, False, False, False)
CORNER = 13.0        # source pixels; how round the corners of a badge are
WORD = 0.15          # height of a capital in the word below the number, in units
GAP = 0.09           # between the number and the word
TALL = 1.28          # the numbers are a little taller than the font draws them
MARGIN = 0.05        # between the text and the edge of its panel


def contours(field, level):
    big = cv2.GaussianBlur(cv2.resize(field, None, fx=UP, fy=UP, interpolation=cv2.INTER_CUBIC), (0, 0), UP * 0.45)
    big = np.pad(big, UP, mode="edge")
    for line in measure.find_contours(big, level):
        points = (line[:, ::-1] - UP + 0.5) / UP
        if len(points) > 8 and np.allclose(points[0], points[-1]):
            yield points


def simplify(points, tolerance):
    return np.array(Polygon(points).simplify(tolerance).exterior.coords)[:-1]


def place(points, center):
    return [[(x - center[0]) / SIZE, (center[1] - y) / SIZE] for x, y in points]


def ring(shape, distance, smooth, corner):
    inner = shape.buffer(-distance, join_style="round" if smooth else "mitre", quad_segs=24)
    inner = soften(inner, corner)
    return np.array(inner.simplify(0.05).exterior.coords)[:-1]


def soften(shape, radius):
    return shape.buffer(-radius, quad_segs=16).buffer(radius, quad_segs=16)


def symmetric(outline, middle, family):
    if family == 0:
        whole = Polygon(outline).intersection(Polygon([(2 * middle - x, y) for x, y in outline]).buffer(0))
        line = np.array([whole.exterior.interpolate(t, normalized=True).coords[0] for t in np.linspace(0, 1, 160, endpoint=False)])
        kernel = np.exp(-np.linspace(-2, 2, 13) ** 2)
        padded = np.concatenate((line[-6:], line, line[:6]))
        return Polygon(np.column_stack([np.convolve(padded[:, i], kernel / kernel.sum(), mode="valid") for i in (0, 1)]))
    top, bottom = outline[:, 1].min(), outline[:, 1].max()
    if family == 1:
        # A shield: straight sides, then half an ellipse.
        width = (outline[:, 0].max() - outline[:, 0].min()) / 2
        turn = bottom - 107 / 160 * SIZE
        arc = [(middle + width * np.cos(a), turn + (bottom - turn) * np.sin(a)) for a in np.linspace(0, np.pi, 65)]
        return Polygon([(middle - width, top), (middle + width, top)] + arc)
    corners = cv2.approxPolyDP((outline * 16).astype(np.int32).reshape(-1, 1, 2), 4 * 16, True)[:, 0] / 16
    right = [(x, y) for x, y in corners if x > middle + 4]
    pairs = []
    for x, y in right:
        twin = min(corners, key=lambda c: np.hypot(2 * middle - c[0] - x, c[1] - y))
        pairs.append(((x - twin[0]) / 2, (y + twin[1]) / 2))
    pairs.sort(key=lambda p: p[1])
    ends = [(0, y) for x, y in corners if abs(x - middle) <= 4]
    above = [p for p in ends if p[1] < pairs[0][1]]
    below = [p for p in ends if p[1] > pairs[-1][1]]
    line = above + pairs + below + [(-x, y) for x, y in reversed(pairs)]
    return Polygon([(middle + x, y) for x, y in line])


def shapes():
    result = []
    for family in range(5):
        # The blue badge of each shape has the most contrast.
        art = cv2.imread(str(ART / f"badge_{family * 3 + 1}_plain.png"), cv2.IMREAD_UNCHANGED).astype(np.float32)
        blue, green, red, alpha = (art[..., i] for i in range(4))
        side = (red < 25) & (green < 160) & (blue > 200) & (alpha > 128)
        side = cv2.morphologyEx(side.astype(np.uint8), cv2.MORPH_OPEN, np.ones((3, 3)))
        face = np.where(side > 0, 0, alpha)
        face = cv2.copyMakeBorder(face, 2, 2, 2, 2, cv2.BORDER_CONSTANT)
        outline = max(contours(face, 127), key=lambda p: Polygon(p).area) - 2
        middle = (outline[:, 0].min() + outline[:, 0].max()) / 2
        shape = symmetric(outline, middle, family)
        x0, y0, x1, y1 = shape.bounds
        center = (middle, (y0 + y1) / 2)
        panel = shape.buffer(-34)
        symbol = []
        for line in contours(np.where(alpha > 0, red, 255), 140):
            if panel.contains(Polygon(line).buffer(0).centroid) and Polygon(line).area > 5 and panel.buffer(-3).contains(Polygon(line).buffer(0)):
                symbol.append(simplify(line, 0.06))
        # The art draws the symbol for a face that also shows its lower side, so move it to the middle.
        low = min(s[:, 1].min() for s in symbol); high = max(s[:, 1].max() for s in symbol)
        left = min(s[:, 0].min() for s in symbol); right = max(s[:, 0].max() for s in symbol)
        scale = 1.18
        symbol = [np.column_stack(((s[:, 0] - (left + right) / 2) * scale + center[0], (s[:, 1] - (low + high) / 2) * scale + center[1])) for s in symbol]
        smooth = ROUND[family]
        result.append({
            "outline": place(ring(shape, 0, smooth, CORNER), center),
            "rim": place(ring(shape, 17, smooth, CORNER * 0.7), center),
            "panel": place(ring(shape, 31, smooth, CORNER * 0.5), center),
            # The back has a thin step, which leaves more room for the number.
            "back": place(ring(shape, 25, smooth, CORNER * 0.6), center),
            "symbol": [place(s, center) for s in symbol],
        })
        print(family, len(shape.exterior.coords), "points,", len(symbol), "symbol lines")
    return result


def outlines_of(lines):
    """Font outlines overlap and holes turn the other way; the badge needs one clean edge."""
    turn = [sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(l, l[1:] + l[:1])) for l in lines]
    solid = unary_union([Polygon(l).buffer(0) for l, t in zip(lines, turn) if t < 0])
    holes = unary_union([Polygon(l).buffer(0) for l, t in zip(lines, turn) if t > 0])
    shape = solid.difference(holes).simplify(1)
    parts = getattr(shape, "geoms", [shape])
    return [list(edge.coords)[:-1] for part in parts for edge in (part.exterior, *part.interiors)]


def labels(panels):
    """One size for every badge: the largest number that fits, with a small "hours" below it."""
    font = TTFont(repo / "apple/Resources/HostGrotesk.ttf")
    font = instantiateVariableFont(font, {"wght": 800})
    glyphs, names, metrics = font.getGlyphSet(), font.getBestCmap(), font["hmtx"]

    def flatten(name, dx):
        pen = DecomposingRecordingPen(glyphs)
        glyphs[name].draw(pen)
        lines, line = [], []
        for op, args in pen.value:
            if op == "moveTo":
                line = [args[0]]
            elif op == "lineTo":
                line.append(args[0])
            elif op == "qCurveTo":
                start = line[-1]
                offs = list(args)
                for i in range(len(offs) - 1):
                    control = offs[i]
                    end = offs[-1] if i == len(offs) - 2 else ((offs[i][0] + offs[i + 1][0]) / 2, (offs[i][1] + offs[i + 1][1]) / 2)
                    for t in np.linspace(0, 1, 7)[1:]:
                        line.append(tuple((1 - t) ** 2 * start[k] + 2 * t * (1 - t) * control[k] + t * t * end[k] for k in (0, 1)))
                    start = end
            elif op == "curveTo":
                a, (b, c, d) = line[-1], args
                for t in np.linspace(0, 1, 9)[1:]:
                    line.append(tuple((1 - t) ** 3 * a[k] + 3 * t * (1 - t) ** 2 * b[k] + 3 * t * t * (1 - t) * c[k] + t ** 3 * d[k] for k in (0, 1)))
            elif op == "closePath":
                if line[0] == line[-1]:
                    line.pop()
                lines.append([(x + dx, y) for x, y in line])
        return lines

    def word(text, spacing):
        dx, lines = 0, []
        for char in text:
            name = names[ord(char)]
            lines += flatten(name, dx)
            dx += metrics[name][0] + spacing
        lines = outlines_of(lines)
        every = np.array([p for l in lines for p in l])
        middle = (every[:, 0].min() + every[:, 0].max()) / 2
        return [np.array(l) - (middle, 0) for l in lines]

    height = glyph_height(word("H", 0))
    below = word("hours", 24)
    single = word("hour", 24)
    numbers = [word("1K" if hours == 1000 else str(hours), -40) for hours in HOURS]

    def label(number, size, y, unit):
        big, small = size / height, WORD / height
        return [l * (big, big * TALL) + (0, y) for l in number] + [l * small + (0, y - GAP - WORD) for l in unit]

    # Only the outermost points decide if a label fits.
    hulls = [np.array(MultiPoint(np.concatenate(n)).convex_hull.exterior.coords) for n in numbers]
    rooms = [Polygon(p).buffer(-MARGIN) for p in panels]

    def height_for(index, size):
        """The place nearest to the middle where the number fits, or None."""
        middle = (GAP + WORD - size * TALL) / 2
        for step in range(0, 11):
            for y in (middle + step * 0.01, middle - step * 0.01):
                points = np.concatenate((hulls[index] * (size / height, size * TALL / height) + (0, y), hulls_below * (WORD / height) + (0, y - GAP - WORD)))
                if rooms[index // 3].covers(MultiPoint(points)):
                    return y
        return None

    hulls_below = np.array(MultiPoint(np.concatenate(below)).convex_hull.exterior.coords)
    size = max(s for s in np.arange(0.25, 0.9, 0.005) if all(height_for(i, s) is not None for i in range(15)))
    print(f"every number is {size * TALL:.3f} units high")
    result = []
    for index, number in enumerate(numbers):
        # The three badges of a shape have their text at the same place.
        group = [height_for(i, size) for i in range(index // 3 * 3, index // 3 * 3 + 3)]
        y = max(group, key=lambda y: abs(y - (GAP + WORD - size * TALL) / 2))
        result.append([l.tolist() for l in label(number, size, y, single if HOURS[index] == 1 else below)])
    return result


def glyph_height(lines):
    every = np.concatenate(lines)
    return every[:, 1].max() - every[:, 1].min()


made = shapes()
target.write_text(json.dumps({"shapes": made, "labels": labels([s["back"] for s in made])}))
