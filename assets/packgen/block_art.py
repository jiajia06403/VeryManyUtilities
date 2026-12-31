# -*- coding: utf-8 -*-
"""Texture sources for the VeryManyUtilities block generator.

Texture provenance
------------------
* Original textures from **Extra Utilities 1.7.10 by RWTema** are reused
  unmodified: the 30 textures needed here are vendored in
  ``assets/exu_textures/blocks`` (loaded with Pillow, see ``_exu_dirs``):
  angel block, sound / rain muffler, the three trash cans, cursed earth,
  magnum torch, trading post, the wooden / golden / diamond / iron spikes
  and the redstone devices (BUD, advanced BUD, timer).  The 1.7.10 mod itself
  only shipped four spike types; ``iron`` uses the default ``spike_base`` /
  ``spike_side`` pair, and ``stone`` / ``creative`` are recoloured variants
  of that pair (see ``derived_spike_texture``).
* The 1.7.10 mod generated compressed blocks at runtime from the vanilla
  carrier texture (``com.rwtema.extrautils.texture.TextureComprBlock``);
  ``compressed_texture`` is a direct port of that algorithm applied to
  procedurally drawn cobblestone / dirt / gravel / sand bases.
* Extra Utilities 1.7.10 has no textures for snad, trader carpets or the TPS
  meter (those features are ports of later mods), so those are drawn
  procedurally in the palette of the vanilla carrier blocks.

Everything is generated deterministically (fixed seeds), 16x16 RGBA.
"""
from __future__ import annotations

import math
import os
import random
import tempfile
from pathlib import Path

from PIL import Image

from .common import (
    HERE,
    RGBA,
    fill_rect,
    mix,
    new_image,
    noise_texture,
    put,
    rgba,
    shade,
)

WHITE = rgba(0xFFFFFF)
BLACK = rgba(0x000000)

# ---------------------------------------------------------------------------
# Extra Utilities 1.7.10 source textures
# ---------------------------------------------------------------------------
_EXU_CACHE: dict[str, Image.Image] = {}


def _exu_dirs() -> list[Path]:
    """Candidate directories holding the original ExU 1.7.10 block textures.

    The 30 textures this generator uses are vendored in
    ``assets/exu_textures/blocks`` (mirrors ``assets/exu_textures/items``), so a
    fresh checkout builds without the upstream mod; the other candidates are
    fallbacks for a full unpacked ExU 1.7.10 tree.
    """
    dirs: list[Path] = []
    for var in ("VMU_EXU_BLOCKS_DIR", "VMU_EXU_TEXTURES"):
        env = os.environ.get(var)
        if env:
            dirs.append(Path(env))
    dirs.extend([
        HERE.parent / "exu_textures" / "blocks",   # assets/exu_textures/blocks (vendored)
        HERE.parent / "exu_textures",              # assets/exu_textures (flat)
        HERE / "exu_textures",
        Path("/tmp/exu-repo/assets/extrautils/textures/blocks"),
        Path(tempfile.gettempdir()) / "exu-repo" / "assets" / "extrautils" / "textures" / "blocks",
    ])
    return dirs


def _load_exu(name: str) -> Image.Image:
    if name in _EXU_CACHE:
        return _EXU_CACHE[name]
    searched: list[str] = []
    for d in _exu_dirs():
        path = d / f"{name}.png"
        searched.append(str(path))
        if path.is_file():
            with Image.open(path) as im:
                img = im.convert("RGBA")
            _EXU_CACHE[name] = img
            return img
    raise FileNotFoundError(
        "Extra Utilities 1.7.10 texture "
        f"{name}.png was not found. Vendor the 30 PNGs in assets/exu_textures/blocks "
        "or set VMU_EXU_BLOCKS_DIR to the unpacked assets/extrautils/textures/blocks "
        "directory. Searched:\n  " + "\n  ".join(searched)
    )


def exu_texture(name: str) -> Image.Image:
    """Return a copy of an original ExU 1.7.10 block texture."""
    return _load_exu(name).copy()


def make_opaque(img: Image.Image, iterations: int = 6) -> Image.Image:
    """Fill transparent pixels by repeatedly dilating neighbouring edge colours.

    The original ExU trash can sprites have rounded transparent corners (in
    1.7.10 the block was drawn as a cutout cylinder-like shape).  The pack
    shows them on plain full cubes, so the corners are filled with the nearest
    edge colour to keep the texture fully opaque.
    """
    src = img.convert("RGBA")
    w, h = src.size
    px = src.load()
    known = [[px[x, y][3] >= 128 for x in range(w)] for y in range(h)]
    colors = [[px[x, y][:3] if known[y][x] else None for x in range(w)] for y in range(h)]
    for _ in range(iterations):
        updates = []
        for y in range(h):
            for x in range(w):
                if known[y][x]:
                    continue
                acc = [0, 0, 0]
                n = 0
                for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1), (1, 1), (1, -1), (-1, 1), (-1, -1)):
                    nx, ny = x + dx, y + dy
                    if 0 <= nx < w and 0 <= ny < h and known[ny][nx]:
                        c = colors[ny][nx]
                        acc[0] += c[0]
                        acc[1] += c[1]
                        acc[2] += c[2]
                        n += 1
                if n:
                    updates.append((x, y, (acc[0] // n, acc[1] // n, acc[2] // n)))
        for x, y, c in updates:
            colors[y][x] = c
            known[y][x] = True
    out = new_image(w, h)
    for y in range(h):
        for x in range(w):
            c = colors[y][x] or (0, 0, 0)
            out.putpixel((x, y), (c[0], c[1], c[2], 255))
    return out


# ---------------------------------------------------------------------------
# Small drawing helpers
# ---------------------------------------------------------------------------
def _lighten(color: RGBA, t: float) -> RGBA:
    return mix(color, WHITE, t)


def _darken(color: RGBA, t: float) -> RGBA:
    return mix(color, BLACK, t)


def _line(img: Image.Image, p0: tuple[float, float], p1: tuple[float, float], color: RGBA) -> None:
    steps = max(abs(p1[0] - p0[0]), abs(p1[1] - p0[1]), 1) * 2
    for i in range(steps + 1):
        t = i / steps
        x = int(round(p0[0] + (p1[0] - p0[0]) * t))
        y = int(round(p0[1] + (p1[1] - p0[1]) * t))
        put(img, x, y, color)


def _clamp(v: float, lo: float, hi: float) -> float:
    return max(lo, min(hi, v))


# ---------------------------------------------------------------------------
# Vanilla-looking base materials (used by the compressed blocks)
# ---------------------------------------------------------------------------
def _voronoi_base(seed: int, cols: int, rows: int, jitter: float, gap: float,
                  palette: list[str], mortar: list[str], contrast: float) -> Image.Image:
    rng = random.Random(seed)
    seeds = []
    for gy in range(rows):
        for gx in range(cols):
            px = (gx + 0.5 + (rng.random() - 0.5) * 2 * jitter) * 16.0 / cols
            py = (gy + 0.5 + (rng.random() - 0.5) * 2 * jitter) * 16.0 / rows
            seeds.append((px, py, rng.randrange(len(palette))))
    stones = [rgba(c) for c in palette]
    cracks = [rgba(c) for c in mortar]
    img = new_image(16, 16)
    for y in range(16):
        for x in range(16):
            fx, fy = x + 0.5, y + 0.5
            dists = sorted(
                (math.hypot(fx - px, fy - py), px, py, tone) for px, py, tone in seeds
            )
            d1, px1, py1, tone1 = dists[0]
            d2 = dists[1][0]
            if d2 - d1 < gap:
                c = cracks[rng.randrange(len(cracks))]
            else:
                # lighter on the top-left of each stone, darker on the bottom-right
                shift = _clamp(((fx - px1) + (fy - py1)) / 5.0, -1.0, 1.0)
                f = 1.0 - shift * contrast + rng.uniform(-0.035, 0.035)
                c = shade(stones[tone1], f)
            put(img, x, y, c)
    return img


def cobblestone_base(seed: int) -> Image.Image:
    return _voronoi_base(
        seed, 3, 3, 0.30, 0.95,
        ["#8a8a8a", "#7d7d7d", "#949494", "#737373", "#868686", "#9a9a9a"],
        ["#4c4c4c", "#565656", "#434343"],
        0.16,
    )


def gravel_base(seed: int) -> Image.Image:
    return _voronoi_base(
        seed, 4, 4, 0.32, 0.72,
        ["#8b8580", "#9a948e", "#78726d", "#a6a09a", "#847a71", "#6d675f", "#918a84"],
        ["#57524e", "#635d58"],
        0.13,
    )


DIRT_PALETTE = ["#866043", "#7d583c", "#8d6749", "#75513a", "#946c4b", "#6f4c36"]


def dirt_base(seed: int) -> Image.Image:
    rng = random.Random(seed)
    img = noise_texture(DIRT_PALETTE, seed=seed)
    for _ in range(16):
        put(img, rng.randrange(16), rng.randrange(16),
            rgba(0x5d3f2c) if rng.random() < 0.6 else rgba(0x9f7857))
    for _ in range(4):  # tiny embedded pebbles
        put(img, rng.randrange(16), rng.randrange(16),
            rgba(rng.choice([0x7b7b7b, 0x8b8b8b, 0x6a6a6a])))
    return img


SAND_PALETTE = ["#dbd3a0", "#d8cf9a", "#dfd7a6", "#d4cb94", "#e3dbaa", "#d9d09c"]


def _sand_base(seed: int, palette: list[str], dark: int, light: int) -> Image.Image:
    rng = random.Random(seed)
    img = noise_texture(palette, seed=seed)
    for _ in range(12):  # short ripples / grains
        x, y = rng.randrange(16), rng.randrange(16)
        put(img, x, y, rgba(dark))
        put(img, (x + 1) % 16, y, rgba(dark if rng.random() < 0.5 else light))
        put(img, x, (y + 1) % 16, rgba(light))
    return img


def sand_base(seed: int) -> Image.Image:
    return _sand_base(seed, SAND_PALETTE, 0xcfc58c, 0xe6dfb2)


def red_sand_base(seed: int) -> Image.Image:
    return _sand_base(seed, ["#be6621", "#b75f1d", "#c46c27", "#b25b1a", "#ca7430", "#bb6320"],
                      0xa85415, 0xd07e3a)


def soul_sand_base(seed: int) -> Image.Image:
    return noise_texture(["#5c4433", "#54402f", "#634a37", "#4e3a2b", "#6a503d", "#584231"], seed=seed)


# ---------------------------------------------------------------------------
# Compressed blocks: procedural base + ExU 1.7.10 TextureComprBlock algorithm
# ---------------------------------------------------------------------------
_COMPRESSED_BASES = {
    "cobblestone": lambda: cobblestone_base(1101),
    "dirt": lambda: dirt_base(2301),
    "gravel": lambda: gravel_base(3501),
    "sand": lambda: sand_base(4701),
}


def _exu_compress(img: Image.Image, level: int) -> Image.Image:
    """Port of ExU 1.7.10 ``TextureComprBlock`` (``n`` = compression level 1..8).

    The level-``n`` block is the carrier texture pushed towards white by
    ``1 - n/8.5`` in the centre with a radial falloff, so higher levels get a
    stronger bright "compressed core" while the border keeps the material.
    """
    n = level
    nh = n / 8.5
    br = 1.0 - nh
    rb = 1.0 - (2 + n) / 32.0
    src = img.convert("RGBA").load()
    out = new_image(16, 16)
    dst = out.load()
    for y in range(16):
        for x in range(16):
            r, g, b, _ = src[x, y]
            r, g, b = r / 255.0, g / 255.0, b / 255.0
            dx = 2.0 * x / 15.0 - 1.0
            dy = 2.0 * y / 15.0 - 1.0
            db = max(abs(dx), abs(dy))
            db = max(db, math.sqrt(dx * dx + dy * dy) / 1.4)
            d = 1.0 - db + 1.0 - nh
            k = 1.0
            if db > rb:
                k = 0.7 + 0.1 * (db - rb) / (1.0 - rb)
            d = _clamp(d * k * k, 0.0, 1.0)
            r = 1.0 - (1.0 - r) * br * d
            g = 1.0 - (1.0 - g) * br * d
            b = 1.0 - (1.0 - b) * br * d
            dst[x, y] = (int(r * 255), int(g * 255), int(b * 255), 255)
    return out


def compressed_texture(material: str, level: int) -> Image.Image:
    base = _COMPRESSED_BASES[material]()
    return _exu_compress(base, level)


# ---------------------------------------------------------------------------
# Trader carpets (not in ExU 1.7.10: procedural wool + merchant / trap badge)
# ---------------------------------------------------------------------------
WOOL_COLORS = {
    "white": 0xE9ECEC, "orange": 0xF07613, "magenta": 0xBD44B3, "light_blue": 0x3AAFD9,
    "yellow": 0xF8C627, "lime": 0x70B919, "pink": 0xED8DAC, "gray": 0x3E4447,
    "light_gray": 0x8E8E86, "cyan": 0x158589, "purple": 0x792AAC, "blue": 0x35399D,
    "brown": 0x724728, "green": 0x546D1B, "red": 0xA12722, "black": 0x141519,
}
CARPET_COLORS = list(WOOL_COLORS.keys())

_GOLD = rgba(0xF2C24A)
_GOLD_LIGHT = rgba(0xFFE28C)
_GOLD_DARK = rgba(0xC08F2C)
_GOLD_DEEP = rgba(0x8E6418)
_EMER = rgba(0x2FD274)
_EMER_LIGHT = rgba(0x9BFFC4)
_EMER_DARK = rgba(0x139B4D)
_RED = rgba(0xD8352B)
_RED_LIGHT = rgba(0xF46A55)
_RED_DARK = rgba(0xA02018)
_RED_DEEP = rgba(0x70120D)
_X_PALE = rgba(0xFFEDE0)


def _wool_base(seed: int, color: int) -> Image.Image:
    base = rgba(color)
    light = _lighten(base, 0.14)
    lighter = _lighten(base, 0.26)
    dark = _darken(base, 0.12)
    darker = _darken(base, 0.24)
    rng = random.Random(seed)
    img = new_image(16, 16)
    for y in range(16):
        for x in range(16):
            r = rng.random()
            if r < 0.05:
                c = lighter
            elif r < 0.22:
                c = light
            elif r < 0.42:
                c = dark
            elif r < 0.46:
                c = darker
            else:
                c = base
            put(img, x, y, c)
    # a few soft horizontal tufts, like vanilla wool
    for _ in range(6):
        x, y = rng.randrange(16), rng.randrange(16)
        put(img, x, y, light)
        put(img, (x + 1) % 16, y, light if rng.random() < 0.5 else base)
    return img


def trader_carpet_texture(color: str, trapped: bool) -> Image.Image:
    """Wool carpet top texture with a merchant badge (emerald coin) or, for
    the trapped variant, an unmistakable red badge with a pale crossed mark."""
    base = _wool_base(7000 + CARPET_COLORS.index(color) * 53 + (911 if trapped else 0),
                      WOOL_COLORS[color])
    px = base.load()
    for y in range(16):
        for x in range(16):
            dx = x + 0.5 - 8.0
            dy = y + 0.5 - 8.0
            r = math.hypot(dx, dy)
            if r >= 5.3:
                continue
            if r >= 4.45:
                px[x, y] = _darken(px[x, y], 0.74)          # dark outline ring
                continue
            diag = dx + dy
            if not trapped:
                if diag < -1.7:
                    c = _GOLD_LIGHT
                elif diag > 3.0:
                    c = _GOLD_DEEP
                elif diag > 1.7:
                    c = _GOLD_DARK
                else:
                    c = _GOLD
                d = abs(dx) + abs(dy)
                if d < 3.1:                                  # emerald in the centre
                    if dx < -0.3 and dy < -0.3:
                        c = _EMER_LIGHT
                    elif dx > 0.3 and dy > 0.3:
                        c = _EMER_DARK
                    else:
                        c = _EMER
                px[x, y] = c
            else:
                if diag < -1.7:
                    c = _RED_LIGHT
                elif diag > 3.0:
                    c = _RED_DEEP
                elif diag > 1.7:
                    c = _RED_DARK
                else:
                    c = _RED
                ax, ay = abs(dx), abs(dy)
                if abs(ax - ay) < 1.05 and max(ax, ay) < 3.05:
                    c = _X_PALE                              # crossed "trap" mark
                px[x, y] = c
    return base


# ---------------------------------------------------------------------------
# Snad family (procedural, vanilla sand / red sand / soul sand look)
# ---------------------------------------------------------------------------
def _sprout(img: Image.Image, x: int, y: int, height: int, lean: int) -> None:
    """Tiny green sprout growing up from (x, y) (bottom pixel)."""
    leaf = rgba(0x6FCB4A)
    dark = rgba(0x3F8A2C)
    bright = rgba(0xA8E86A)
    for i in range(height):
        px = x + (lean if i >= height - 1 else 0)
        py = y - i
        put(img, px, py, dark if i == 0 else leaf)
    top_y = y - height + 1
    put(img, x + lean, top_y - 1, bright)
    put(img, x + lean - 1, top_y, bright if lean <= 0 else leaf)
    put(img, x + lean + 1, top_y, leaf)
    put(img, x + lean, top_y, bright)


def snad_texture() -> Image.Image:
    img = sand_base(6101)
    _sprout(img, 3, 12, 4, -1)
    _sprout(img, 7, 10, 6, 1)
    _sprout(img, 11, 13, 3, 1)
    _sprout(img, 13, 11, 5, -1)
    _sprout(img, 5, 9, 3, 0)
    return img


def red_snad_texture() -> Image.Image:
    img = red_sand_base(6201)
    _sprout(img, 2, 11, 4, 1)
    _sprout(img, 6, 13, 3, -1)
    _sprout(img, 9, 9, 6, 1)
    _sprout(img, 12, 12, 4, -1)
    _sprout(img, 14, 8, 3, 0)
    return img


def soul_snad_texture() -> Image.Image:
    img = soul_sand_base(6301)
    rng = random.Random(6302)
    dark = rgba(0x33241a)
    deeper = rgba(0x24180f)
    rim = rgba(0x7d6553)

    def hollow(x0: int, y0: int, x1: int, y1: int) -> None:
        fill_rect(img, x0, y0, x1, y1, dark)
        # lit lower / right rim of the pit, shadowed upper-left interior
        for y in range(y0, y1 + 1):
            put(img, x1 + 1, y, rim if y > y0 else rgba(0x6a5140))
        for x in range(x0, x1 + 1):
            put(img, x, y1 + 1, rim)
        put(img, x0, y0, deeper)
        put(img, x0 + 1, y0, deeper)
        put(img, x0, y0 + 1, deeper)

    # two wailing soul faces (hollow eyes + drooping mouths) like vanilla soul sand
    hollow(2, 3, 3, 5)
    hollow(6, 4, 7, 6)
    hollow(4, 9, 5, 11)
    put(img, 6, 11, dark)
    hollow(10, 2, 11, 4)
    hollow(13, 4, 14, 5)
    hollow(11, 8, 12, 10)
    put(img, 13, 10, dark)
    put(img, 11, 11, dark)
    # scattered darker grains + green snad sprouts pushing through
    for _ in range(10):
        put(img, rng.randrange(16), rng.randrange(16), dark)
    _sprout(img, 1, 14, 3, 1)
    _sprout(img, 8, 15, 4, -1)
    _sprout(img, 15, 13, 3, 0)
    return img


# ---------------------------------------------------------------------------
# TPS meter (not in ExU 1.7.10: procedural gauge on a dark redstone panel)
# ---------------------------------------------------------------------------
def tps_meter_texture() -> Image.Image:
    img = noise_texture(
        ["#3a3f4a", "#343943", "#404652", "#2f343d", "#454c59", "#383d47"],
        seed=8101,
    )
    # dark riveted casing frame (echoes the timer's round silhouette)
    for i in range(16):
        for x, y in ((i, 0), (i, 15), (0, i), (15, i)):
            put(img, x, y, rgba(0x1c2027))
    for i in range(1, 15):
        put(img, i, 1, _lighten(img.getpixel((i, 1)), 0.16))
        put(img, 1, i, _lighten(img.getpixel((1, i)), 0.16))
        put(img, i, 14, _darken(img.getpixel((i, 14)), 0.18))
        put(img, 14, i, _darken(img.getpixel((14, i)), 0.18))
    for cx, cy in ((2, 2), (13, 2), (2, 13), (13, 13)):
        put(img, cx, cy, rgba(0x9aa3b0))
    # gauge face
    for y in range(16):
        for x in range(16):
            dx, dy = x + 0.5 - 8.0, y + 0.5 - 8.0
            r = math.hypot(dx, dy)
            if r < 4.1:
                put(img, x, y, rgba(0xF2EAD8) if dx + dy < 1.2 else rgba(0xDCD2BC))
            if 4.1 <= r < 5.0:
                put(img, x, y, rgba(0x14181d))
    # scale arc: green -> yellow -> red, from lower-left round to lower-right
    for y in range(16):
        for x in range(16):
            dx, dy = x + 0.5 - 8.0, y + 0.5 - 8.0
            r = math.hypot(dx, dy)
            if 3.0 <= r < 4.1 and dy <= 0.4:
                s = 1.0 - math.atan2(-dy, dx) / math.pi      # 0 = left, 1 = right
                if s < 0.36:
                    c = rgba(0x3FCF6E)
                elif s < 0.68:
                    c = rgba(0xF2C33A)
                else:
                    c = rgba(0xE0483A)
                put(img, x, y, c)
    # needle pointing to the healthy (green-yellow) part
    _line(img, (8, 8), (5, 5), rgba(0x1A1E24))
    _line(img, (7, 7), (5, 5), rgba(0x2B3138))
    fill_rect(img, 7, 7, 8, 8, rgba(0x22272e))
    put(img, 7, 7, rgba(0x6A7480))
    return img


# ---------------------------------------------------------------------------
# Stone / creative spikes: recolour the original default (iron) spike pair
# ---------------------------------------------------------------------------
_STONE_RAMP = [0x4a4a4d, 0x5c5c5f, 0x6e6e71, 0x808083, 0x939396]
_CREATIVE_RAMP = [0x15121c, 0x241f31, 0x372f49, 0x4f4463, 0x6b5e86]


def _recolor_mottled(src: Image.Image, ramp: list[int], seed: int, mottle: float,
                     blotches: int, glint: int | None = None, glint_rate: float = 0.0) -> Image.Image:
    """Recolour the (nearly flat) original iron spike texture.

    The original shading (faint horizontal grain) is kept as a small luminance
    offset, then per-pixel mottle and a few 2x2 blotches are layered on so the
    result reads as stone / dark bedrock rather than a flat tint.
    """
    colors = [rgba(c) for c in ramp]
    count = len(colors)
    src_px = src.convert("RGBA").load()
    lums = [[0.299 * src_px[x, y][0] + 0.587 * src_px[x, y][1] + 0.114 * src_px[x, y][2]
             for x in range(16)] for y in range(16)]
    mean = sum(sum(row) for row in lums) / 256.0
    rng = random.Random(seed)
    idx = [[0] * 16 for _ in range(16)]
    for y in range(16):
        for x in range(16):
            t = 0.5 + (lums[y][x] / mean - 1.0) * 0.7 + rng.uniform(-mottle, mottle)
            idx[y][x] = max(0, min(count - 1, int(t * count)))
    for _ in range(blotches):
        cx, cy = rng.randrange(16), rng.randrange(16)
        delta = rng.choice((-1, 1))
        for dx, dy in ((0, 0), (1, 0), (0, 1), (1, 1)):
            x, y = (cx + dx) % 16, (cy + dy) % 16
            idx[y][x] = max(0, min(count - 1, idx[y][x] + delta))
    out = new_image(16, 16)
    for y in range(16):
        for x in range(16):
            c = colors[idx[y][x]]
            if glint is not None and rng.random() < glint_rate:
                c = rgba(glint)
            put(out, x, y, c)
    return out


def derived_spike_texture(side: str, kind: str) -> Image.Image:
    """Recoloured spike texture for the two types ExU 1.7.10 did not ship.

    ``side`` is ``"base"`` or ``"side"``; ``kind`` is ``"stone"`` (mottled grey
    stone ramp) or ``"creative"`` (dark bedrock-like purple-black ramp with a
    few violet glints).
    """
    src = _load_exu("spike_side" if side == "side" else "spike_base")
    offset = 17 if side == "base" else 0
    if kind == "stone":
        return _recolor_mottled(src, _STONE_RAMP, 4242 + offset, mottle=0.20, blotches=10)
    return _recolor_mottled(src, _CREATIVE_RAMP, 5353 + offset, mottle=0.24, blotches=12,
                            glint=0xA98BFF, glint_rate=0.03)
