# -*- coding: utf-8 -*-
"""Texture sources for the VeryManyUtilities block generator.

Texture provenance
------------------
* Original textures from **Extra Utilities 1.7.10 by RWTema** are reused
  unmodified: the textures needed here are vendored in
  ``assets/exu_textures/blocks`` (loaded with Pillow, see ``_exu_dirs``):
  angel block, sound / rain muffler, trash can sides, cursed earth top/side,
  magnum torch, trading post and the BUDs.
* Where **Extra Utilities 2 (1.10.2)** ships a dedicated or fixed sprite, that
  ExU2 texture is used instead (vendored in ``assets/exu_textures/exu2/blocks``,
  see ``_exu2_dirs``): all six spike pairs including dedicated stone / creative
  sprites, the trash can tops/bottoms and the redstone clock's animated
  ``redstone_clock_on`` / static ``redstone_clock_off`` textures.
* Compressed blocks: the 1.7.10 mod generated them at runtime from the vanilla
  carrier texture; ``compressed_texture`` is a faithful port of **Extra
  Utilities 2 1.10.2's** ``SpriteCompressed`` (radial darkening, verified
  against the official rwtema/Extra-Utilities-2-Source repository) applied to
  the original vanilla cobblestone / dirt / gravel / sand / netherrack
  textures (vendored in ``assets/vanilla_textures``, so the base pixels are
  the real vanilla art).
* Cursed earth: the model references the vanilla ``minecraft:block/dirt``
  texture directly for the dirt body; ``cursed_earth_side_overlay`` extracts
  only the purple grass fringe of the original cursed earth side texture so it
  can be layered on top.
* Snad blocks need no custom textures: their models reference the vanilla
  ``sand`` / ``red_sand`` / ``soul_sand`` textures directly.
* Trader carpets and the TPS meter have no ExU original and stay procedural.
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


# ---------------------------------------------------------------------------
# Extra Utilities 2 (1.10.2) block textures (dedicated / improved sprites)
# ---------------------------------------------------------------------------
_EXU2_CACHE: dict[str, Image.Image] = {}


def _exu2_dirs() -> list[Path]:
    """Candidate directories holding the ExU2 1.10.2 block textures."""
    dirs: list[Path] = []
    for var in ("VMU_EXU2_BLOCKS_DIR", "VMU_EXU2_TEXTURES"):
        env = os.environ.get(var)
        if env:
            dirs.append(Path(env))
    dirs.extend([
        HERE.parent / "exu_textures" / "exu2" / "blocks",   # vendored (preferred)
        Path("/tmp/exu2/1.10.2/src/main/resources/assets/extrautils2/textures"),
        Path(tempfile.gettempdir()) / "exu2" / "1.10.2" / "src" / "main" / "resources" / "assets" / "extrautils2" / "textures",
    ])
    return dirs


def _load_exu2(name: str) -> Image.Image:
    if name in _EXU2_CACHE:
        return _EXU2_CACHE[name]
    searched: list[str] = []
    for d in _exu2_dirs():
        path = d / f"{name}.png"
        searched.append(str(path))
        if path.is_file():
            with Image.open(path) as im:
                img = im.convert("RGBA")
            _EXU2_CACHE[name] = img
            return img
    raise FileNotFoundError(
        f"Extra Utilities 2 texture {name}.png was not found in the vendored "
        "assets/exu_textures/exu2/blocks directory. Searched://n  "
        + "\n  ".join(searched)
    )


def exu2_texture(name: str) -> Image.Image:
    """Return a copy of a vendored ExU2 1.10.2 block texture (``spikes/...`` allowed)."""
    return _load_exu2(name).copy()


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
# Vanilla base textures (vendored) — compressed blocks use these directly
# ---------------------------------------------------------------------------
_VANILLA_DIR = HERE.parent / "vanilla_textures"


def vanilla_texture(name: str) -> Image.Image:
    """Load a vendored original vanilla block texture (``assets/vanilla_textures``)."""
    path = _VANILLA_DIR / f"{name}.png"
    if not path.is_file():
        raise FileNotFoundError(f"vanilla base texture missing: {path}")
    with Image.open(path) as im:
        return im.convert("RGBA").copy()


# ---------------------------------------------------------------------------
# Compressed blocks: original vanilla texture + ExU2 1.10.2 SpriteCompressed
# ---------------------------------------------------------------------------
_COMPRESSED_BASES = ("cobblestone", "dirt", "gravel", "sand", "netherrack")

# ExU2 scales the darkening strength by ``sqrt(levels * 8) + 0.5`` (cobblestone
# with 8 levels -> 8.5).  VMU gives every material the full 1..8 chain, so all
# of them use the cobblestone scale to keep the eight levels distinguishable.
_COMPRESSED_MAX_N = math.sqrt(8 * 8) + 0.5


def _exu2_compress(img: Image.Image, level: int, max_n: float = _COMPRESSED_MAX_N) -> Image.Image:
    """Compressed-block texture, level ``n`` = 1..8 (original ExU2 look).

    Faithful port of ExU2 1.10.2's ``com.rwtema.extrautils2.textures
    .SpriteCompressed`` (verified against the official
    rwtema/Extra-Utilities-2-Source repository): a radial brightness factor
    ``br = 1 - n/max_n + (0.5 - d) / 2`` (``d`` = euclidean distance from the
    centre, normalised coordinates) is multiplied onto the vanilla texture, so
    levels darken monotonically from a moderately dark core to a nearly black
    level 8; pixels within ``border = (2 + n / max_n / 2) / 32`` of any edge
    are darkened twice as hard (``br *= 0.5``).  ``br`` is clamped to 1 and
    the channel values use Java's ``Math.round`` (half-up) before clamping to
    0..255, matching the original output pixel for pixel.
    """
    n = level
    border = (2 + n / max_n / 2) / 32.0
    src = img.convert("RGBA").load()
    out = new_image(16, 16)
    dst = out.load()
    for py in range(16):
        for px in range(16):
            x = px / 15.0
            y = py / 15.0
            r, g, b, _ = src[px, py]
            d = math.sqrt((x - 0.5) ** 2 + (y - 0.5) ** 2)
            br = 1.0 - n / max_n + (0.5 - d) / 2.0
            br = min(br, 1.0)
            if x <= border or y < border or (1.0 - x) <= border or (1.0 - y) <= border:
                br *= 0.5

            def channel(c: int) -> int:
                # Java MathHelper.clamp(Math.round(c * br), 0, 255)
                v = math.floor(c * br + 0.5)
                return _clamp(int(v), 0, 255)

            dst[px, py] = (channel(r), channel(g), channel(b), 255)
    return out


def compressed_texture(material: str, level: int) -> Image.Image:
    if material not in _COMPRESSED_BASES:
        raise KeyError(f"unknown compressed material: {material!r}")
    return _exu2_compress(vanilla_texture(material), level)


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
# Block of Bedrockium (no ExU 1.7.10 block texture shipped: procedural dark
# alloy block with a raised square ring, matching the dark bedrockium look)
# ---------------------------------------------------------------------------
def bedrockium_block_texture() -> Image.Image:
    """Dark metallic alloy block: beveled border + raised concentric square ring."""
    img = new_image(16, 16)
    rng = random.Random(9127)
    for y in range(16):
        for x in range(16):
            dx = abs(x + 0.5 - 8.0)
            dy = abs(y + 0.5 - 8.0)
            d = max(dx, dy)
            # top / left faces catch the light; bottom / right faces are shaded
            lit = (x < 8 and dx >= dy) or (y < 8 and dy > dx)
            jitter = rng.randint(-4, 4)
            if d >= 7.6:                      # outer rim
                base = 0x15151b
            elif d >= 6.6:                    # outer bevel
                base = 0x3b3b47 if lit else 0x1a1a21
            elif d >= 4.7:                    # dark alloy field
                base = 0x262630
            elif d >= 3.7:                    # raised square ring
                base = 0x5b5b6d if lit else 0x32323d
            elif d >= 2.7:                    # groove between ring and core
                base = 0x101016
            elif d >= 1.6:                    # inner plate
                base = 0x20202a
            else:                             # centre stud
                base = 0x494958 if lit else 0x2b2b35
            r = max(0, min(255, ((base >> 16) & 0xFF) + jitter))
            g = max(0, min(255, ((base >> 8) & 0xFF) + jitter))
            b = max(0, min(255, (base & 0xFF) + jitter))
            put(img, x, y, (r, g, b, 255))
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
# Cursed earth: original purple grass fringe as a transparent overlay
# ---------------------------------------------------------------------------
def cursed_earth_side_overlay() -> Image.Image:
    """Extract the purple grass fringe from the original ExU side texture.

    The dirt body is not baked in: the block model references the vanilla
    ``minecraft:block/dirt`` texture directly and layers this overlay on top.
    Grass pixels are the dark purple ones (green channel far below red/blue);
    the brown dirt pixels keep the normal g/r ratio (~0.7) and stay transparent.
    """
    src = _load_exu("cursedearthside").convert("RGBA")
    out = new_image(16, 16)
    for y in range(16):
        for x in range(16):
            r, g, b, _ = src.getpixel((x, y))
            if g < r * 0.55 and b >= g * 0.9 and r + g + b < 260:
                out.putpixel((x, y), (r, g, b, 255))
    return out
