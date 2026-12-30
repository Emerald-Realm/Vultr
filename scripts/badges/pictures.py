"""Draws the front of each badge as a picture, with the shader of the Android app.

python pictures.py <repo> <folder> [turn in radians]   needs moderngl, numpy, pillow
"""
import math, re, struct, sys
from pathlib import Path
import moderngl, numpy as np
from PIL import Image

repo, target = Path(sys.argv[1]), Path(sys.argv[2])
yaw = float(sys.argv[3]) if len(sys.argv) > 3 else 0.0
target.mkdir(parents=True, exist_ok=True)
code = (repo / "core/ui/src/main/kotlin/voice/core/ui/badge/BadgeRenderer.kt").read_text()


def shader(name, varying, head=""):
    """The phone's shader language, changed to the one of this computer."""
    text = re.search(rf'{name} = """(.*?)"""', code, re.S).group(1).replace("precision mediump float;", "")
    text = text.replace("attribute ", "in ").replace("varying ", varying + " ").replace("gl_FragColor", "result")
    return "#version 330\n" + head + text


palettes = [[int(c, 16) for c in line.split(", ")] for line in re.findall(r"palette\(0x(\w{6}(?:, 0x\w{6}){4})\)", code) for line in [line.replace("0x", "")]]
tilt, size = (float(re.search(rf"{name} = (-?[\d.]+)f", code).group(1)) for name in ("TILT", "SIZE"))

WIDTH, HEIGHT, MORE = 270, 300, 4
gl = moderngl.create_standalone_context()
gl.enable(moderngl.DEPTH_TEST)
program = gl.program(vertex_shader=shader("VERTEX", "out"), fragment_shader=shader("FRAGMENT", "in", "out vec4 result;"))
shape = (WIDTH * MORE, HEIGHT * MORE)
frame = gl.framebuffer([gl.texture(shape, 4)], gl.depth_renderbuffer(shape))
frame.use()
program["turn"] = (math.cos(yaw), math.sin(yaw), math.cos(tilt), math.sin(tilt))
program["zoom"] = (size / 0.9, size)
program["look"] = (1, 1, 1)
for badge in range(15):
    data = (repo / f"core/ui/src/main/assets/badges3d/badge_{badge}.badge").read_bytes()
    vertices, indices = struct.unpack_from("<ii", data, 4)
    program["palette"] = [tuple((c >> s & 255) / 255 for s in (16, 8, 0)) for c in palettes[badge % 3]]
    model = gl.vertex_array(
        program,
        [(gl.buffer(data[12:12 + vertices * 12]), "3i2 1u1 3i1 2x1", "position", "part", "normal")],
        gl.buffer(data[12 + vertices * 12:]), index_element_size=2,
    )
    gl.clear(0, 0, 0, 0)
    model.render()
    pixels = np.frombuffer(frame.read(components=4), np.uint8).reshape(shape[1], shape[0], 4)[::-1].astype(np.float32)
    pixels = pixels.reshape(HEIGHT, MORE, WIDTH, MORE, 4).mean((1, 3))
    # The shader multiplies color by opacity, and a picture file does not.
    pixels[..., :3] = np.where(pixels[..., 3:] > 0, pixels[..., :3] * 255 / np.maximum(pixels[..., 3:], 1), 0)
    Image.fromarray(np.clip(pixels, 0, 255).astype(np.uint8)).save(target / f"badge_{badge}.webp", lossless=False, quality=92)
