# -*- coding: utf-8 -*-
"""Item icon artwork for the VeryManyUtilities resource pack.

Texture attribution / provenance
--------------------------------
Per the project requirement "reuse the original mod's textures and models
wherever possible", the 16x16 icons produced here are based on the original
Extra Utilities 1.7.10 item textures by **RWTema**
(``assets/extrautils/textures/items/*.png`` from the Extra Utilities 1.7.10
distribution; the ExU sprite sheet was unpacked at ``/tmp/exu-repo``).
Nothing is redrawn by hand; the original pixels are only composited or
luminance-remapped where a different item/state needs a distinct look:

* ``unstable_ingot``      - ExU2 ``unstable_ingot_outline.png`` + ``unstable_ingot_interior.png``
* ``unstable_nugget``     - ExU2 ``unstable_nugget_outline.png`` + ``unstable_nugget_interior.png``
* ``destruction_pickaxe`` - original ``destructionpickaxe.png`` + ``destructionpickaxe1.png``
* ``erosion_shovel``      - original ``erosionShovel.png`` + ``erosionShovel1.png``
* ``reversing_hoe``       - original ``temporalHoe.png`` + ``temporalHoe1.png``
                             (ExU's Temporal Hoe is this project's Reversing Hoe)
* ``etheric_sword``       - original ``ethericsword.png`` + ``ethericsword1.png``
* ``healing_axe``         - original ``defoliageAxe.png`` + ``defoliageAxe1.png``
                             (ExU's Healing Axe texture is stored as "defoliageAxe")
* ``golden_lasso``        - ExU2 ``golden_lasso.png`` untouched (cleaner redraw of the
                             ExU 1.7.10 lasso; see "ExU2 textures" below)
* ``division_sigil_active`` - original ``divisionSigil.png`` untouched
* ``division_sigil_inactive`` / ``division_sigil_pseudo`` - the same original
  ``divisionSigil.png`` pixels with their luminance remapped: inactive darkens
  the bright red field to purple stone and turns the dark sigil lines into dim
  gold runes; pseudo inverts the luminance (dark ExU frame/runes become neon
  cyan -> pink-violet, the bright field becomes violet-black).
* ``mobius_ingot`` - Extra Utilities 1.7.10 has no Mobius ingot (the Mobius
  ingot is an ExU2 item), so the original ``bedrockiumIngot.png`` shading is
  recoloured to a stable indigo/violet/cyan ramp as its stand-in.
* ``kikoku``       - ExU 1.7.10 renders the Kikoku as a custom blade model with
  no flat 16x16 icon, so the original layered ``ethericsword`` sprite is
  recoloured to a cursed crimson/black ramp as its stand-in.
* ``glass_cutter`` / ``trowel`` / ``drop_of_evil`` / ``cursed_lasso``
  - untouched ExU2 1.10.2 sprites (``glasscutter``, ``trowel``,
  ``evil_drop``, ``dark_lasso``); the dark lasso is ExU2's
  own cursed-lasso sprite, visually distinct from the golden lasso.

For the multi-layer items ExU's own ``IItemMultiTransparency`` renderer drew the
base icon at full opacity and the ``*1`` overlay icon at 50 % opacity on top
(``getIconTransparency``); :func:`_layered` reproduces exactly that composite
so the resource pack shows the same pixels the original mod rendered.

ExU2 textures
-------------
A few items look better / only exist as dedicated sprites in Extra Utilities 2
(1.10.2, also by RWTema): the golden lasso and the unstable ingot / nugget
(ExU2 draws them as an outline + interior two-layer icon; :func:`_exu2_icon`
composites those layers in the same order ExU2's item renderer did).  Those
flat PNGs are vendored under ``assets/exu_textures/exu2/items``.

Both ExU 1.7.10 and ExU2 1.10.2 texture sets are vendored in this repository
(``assets/exu_textures/items`` and ``assets/exu_textures/exu2/items``).  The
generator also accepts the unpack locations via ``VMU_EXU_ITEMS_DIR`` /
``VMU_EXU2_ITEMS_DIR`` or ``<temp>/exu-repo/...`` / ``<temp>/exu2/...``.
"""
from __future__ import annotations

import os
import tempfile
from pathlib import Path
from typing import Callable, Sequence

from PIL import Image

from . import common

EXU_ITEMS_ENV = "VMU_EXU_ITEMS_DIR"

# Marker file used to recognise a valid ExU items texture directory.
_EXU_SENTINEL = "divisionSigil.png"


# ---------------------------------------------------------------------------
# Locating and loading the original Extra Utilities textures
# ---------------------------------------------------------------------------
def _candidate_dirs() -> list[Path]:
    rel = Path("exu-repo") / "assets" / "extrautils" / "textures" / "items"
    candidates: list[Path] = [
        common.ASSETS_DIR / "exu_textures" / "items",   # vendored (preferred)
    ]
    env = os.environ.get(EXU_ITEMS_ENV)
    if env:
        candidates.append(Path(env))
        candidates.append(Path(env) / "items")
    candidates.append(Path(tempfile.gettempdir()) / rel)
    candidates.append(Path("/tmp") / rel)
    candidates.append(common.ASSETS_DIR / "exu_textures")
    return candidates


EXU2_ITEMS_ENV = "VMU_EXU2_ITEMS_DIR"
_EXU2_SENTINEL = "unstable_ingot_outline.png"


def _exu2_candidate_dirs() -> list[Path]:
    rel = Path("exu2") / "1.10.2" / "src" / "main" / "resources" / "assets" / "extrautils2" / "textures"
    candidates: list[Path] = [
        common.ASSETS_DIR / "exu_textures" / "exu2" / "items",   # vendored (preferred)
    ]
    env = os.environ.get(EXU2_ITEMS_ENV)
    if env:
        candidates.append(Path(env))
        candidates.append(Path(env) / "items")
    candidates.append(Path(tempfile.gettempdir()) / rel)
    candidates.append(Path("/tmp") / rel)
    return candidates


def _exu2_items_dir() -> Path:
    """Return the directory holding the vendored ExU2 item textures."""
    searched = _exu2_candidate_dirs()
    for candidate in searched:
        if (candidate / _EXU2_SENTINEL).is_file():
            return candidate
    raise FileNotFoundError(
        "Extra Utilities 2 item textures not found. Set "
        f"{EXU2_ITEMS_ENV} to assets/exu_textures/exu2/items or unpack ExU2 to "
        + " | ".join(str(p) for p in searched[:2])
    )


def _load_exu2(name: str) -> Image.Image:
    """Load one vendored ExU2 1.10.2 item texture (16x16 RGBA)."""
    path = _exu2_items_dir() / f"{name}.png"
    if not path.is_file():
        raise FileNotFoundError(f"missing Extra Utilities 2 texture: {path}")
    with Image.open(path) as im:
        img = im.convert("RGBA")
    if img.size != (16, 16):
        raise ValueError(f"expected a 16x16 ExU2 texture for {name!r}, got {img.size}")
    return img.copy()


def _exu2_icon(item: str) -> Image.Image:
    """Composite ExU2's two-layer unstable ingot / nugget icon.

    ExU2 renders layer 0 = ``<item>_outline`` (white hull) and layer 1 =
    ``<item>_interior`` (grey metal); the layers do not overlap, so a plain
    alpha composite reproduces the in-game icon.
    """
    interior = _load_exu2(f"{item}_interior")
    outline = _load_exu2(f"{item}_outline")
    return Image.alpha_composite(interior, outline)


def exu_items_dir() -> Path:
    """Return the directory holding the original ExU 1.7.10 item textures."""
    searched = _candidate_dirs()
    for candidate in searched:
        if (candidate / _EXU_SENTINEL).is_file():
            return candidate
    raise FileNotFoundError(
        "Extra Utilities 1.7.10 item textures not found. Set "
        f"{EXU_ITEMS_ENV} to the 'assets/extrautils/textures/items' directory or "
        "unpack them to " + " | ".join(str(p) for p in searched[:3])
    )


def _load_exu(name: str) -> Image.Image:
    """Load one original ExU item texture (16x16 RGBA) as a fresh image."""
    path = exu_items_dir() / f"{name}.png"
    if not path.is_file():
        raise FileNotFoundError(f"missing Extra Utilities texture: {path}")
    with Image.open(path) as im:
        img = im.convert("RGBA")
    if img.size != (16, 16):
        raise ValueError(f"expected a 16x16 ExU texture for {name!r}, got {img.size}")
    return img.copy()


def _layered(base_name: str, overlay_name: str | None = None, overlay_opacity: float = 0.5) -> Image.Image:
    """Reproduce ExU's multi-layer item icon: base icon + translucent overlay."""
    base = _load_exu(base_name)
    if overlay_name is None:
        return base
    overlay = _load_exu(overlay_name)
    r, g, b, a = overlay.split()
    a = a.point(lambda value: int(round(value * overlay_opacity)))
    overlay = Image.merge("RGBA", (r, g, b, a))
    return Image.alpha_composite(base, overlay)


# ---------------------------------------------------------------------------
# Luminance remapping helpers (used for the sigil states, Mobius ingot + Kikoku)
# ---------------------------------------------------------------------------
def _lerp_rgb(c0: tuple[int, int, int], c1: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    return tuple(int(round(c0[i] + (c1[i] - c0[i]) * t)) for i in range(3))  # type: ignore[return-value]


def _sample_ramp(ramp: Sequence[tuple[float, int]], t: float) -> tuple[int, int, int]:
    """Sample a piecewise-linear RGB ramp ``[(position, 0xRRGGBB), ...]``."""
    t = max(0.0, min(1.0, t))
    first_pos, first_hex = ramp[0]
    if t <= first_pos:
        return common.rgb(first_hex)[:3]
    for (t0, c0), (t1, c1) in zip(ramp, ramp[1:]):
        if t <= t1:
            u = (t - t0) / (t1 - t0) if t1 > t0 else 0.0
            return _lerp_rgb(common.rgb(c0)[:3], common.rgb(c1)[:3], u)
    return common.rgb(ramp[-1][1])[:3]


def _remap_luminance(img: Image.Image, ramp: Sequence[tuple[float, int]]) -> Image.Image:
    """Re-colour ``img`` by mapping each pixel's luminance onto ``ramp``.

    The ExU division sigil is pure red (luminance == red channel) and the
    bedrockium ingot is pure greyscale, so the red channel is the luminance.
    Alpha is preserved verbatim.
    """
    src = img.load()
    out = common.new_image(img.width, img.height)
    dst = out.load()
    max_luma = max((src[x, y][0] for y in range(img.height) for x in range(img.width) if src[x, y][3]), default=0)
    if max_luma <= 0:
        raise ValueError("cannot remap luminance of an empty image")
    for y in range(img.height):
        for x in range(img.width):
            r, _g, _b, a = src[x, y]
            if a == 0:
                continue
            rr, gg, bb = _sample_ramp(ramp, r / max_luma)
            dst[x, y] = (rr, gg, bb, a)
    return out


# ---------------------------------------------------------------------------
# Division sigil states (all derived from ExU's original divisionSigil.png)
# ---------------------------------------------------------------------------
# ExU's divisionSigil.png is bright red (~#ea0000) with darker red sigil lines
# (~#160000..#500000) and a dark red frame.  The inactive state is the "unlit"
# sigil: bright field -> dim purple stone, dark lines/frame -> dull gold.
_SIGIL_INACTIVE_RAMP: tuple[tuple[float, int], ...] = (
    (0.00, 0x5a4419),
    (0.10, 0x7a5d24),
    (0.22, 0x9a7a33),
    (0.34, 0xc39a45),
    (0.40, 0x1c1428),
    (0.66, 0x241a31),
    (0.80, 0x2e223f),
    (0.90, 0x392a4e),
    (1.00, 0x4b3963),
)

# Pseudo-inverse state: luminance inverted.  Dark ExU frame/runes become neon
# cyan -> pink-violet (glowing edge + symbol), bright field -> violet-black.
_SIGIL_PSEUDO_RAMP: tuple[tuple[float, int], ...] = (
    (0.00, 0xf4ffff),
    (0.06, 0x9bf8fb),
    (0.12, 0x3fe3f0),
    (0.18, 0x4fc4ff),
    (0.23, 0x8f7bff),
    (0.28, 0xc65cff),
    (0.34, 0xff5fd2),
    (0.40, 0x150d26),
    (0.66, 0x1b1130),
    (0.80, 0x241742),
    (0.90, 0x2f1d58),
    (1.00, 0x3c2868),
)


def _division_sigil_active() -> Image.Image:
    return _load_exu("divisionSigil")


def _division_sigil_inactive() -> Image.Image:
    return _remap_luminance(_load_exu("divisionSigil"), _SIGIL_INACTIVE_RAMP)


def _division_sigil_pseudo() -> Image.Image:
    return _remap_luminance(_load_exu("divisionSigil"), _SIGIL_PSEUDO_RAMP)


# ---------------------------------------------------------------------------
# Mobius ingot (no ExU 1.7.10 original -> recoloured bedrockiumIngot.png)
# ---------------------------------------------------------------------------
# Stable, dense metal: dark indigo shadows, violet mid-tones, cyan-white sheen
# on the brightest ExU highlights (the original ingot is pure greyscale).
_MOBIUS_INGOT_RAMP: tuple[tuple[float, int], ...] = (
    (0.00, 0x070818),
    (0.10, 0x11143a),
    (0.25, 0x1d2560),
    (0.42, 0x33339e),
    (0.58, 0x5b45d6),
    (0.72, 0x8a6bff),
    (0.84, 0x6fd8ff),
    (0.93, 0xb9f4ff),
    (1.00, 0xf2fdff),
)


def _mobius_ingot() -> Image.Image:
    return _remap_luminance(_load_exu("bedrockiumIngot"), _MOBIUS_INGOT_RAMP)


# ---------------------------------------------------------------------------
# Kikoku (ExU 1.7.10 renders a custom blade without a flat icon)
# ---------------------------------------------------------------------------
# Cursed katana: near-black spine and edge, crimson mid-tones, hot white sheen
# on the brightest highlights of the original layered etheric sword sprite.
_KIKOKU_RAMP: tuple[tuple[float, int], ...] = (
    (0.00, 0x110309),
    (0.15, 0x2c0712),
    (0.35, 0x5c0d1d),
    (0.55, 0xa0172b),
    (0.72, 0xe13b3b),
    (0.86, 0xff8a6a),
    (1.00, 0xffe6d8),
)


def _kikoku() -> Image.Image:
    return _remap_luminance(_layered("ethericsword", "ethericsword1"), _KIKOKU_RAMP)


# ---------------------------------------------------------------------------
# Icon registry: model / texture name -> builder
# ---------------------------------------------------------------------------
ICONS: dict[str, Callable[[], Image.Image]] = {
    "division_sigil_inactive": _division_sigil_inactive,
    "division_sigil_active": _division_sigil_active,
    "division_sigil_pseudo": _division_sigil_pseudo,
    "unstable_ingot": lambda: _exu2_icon("unstable_ingot"),
    "unstable_nugget": lambda: _exu2_icon("unstable_nugget"),
    "mobius_ingot": _mobius_ingot,
    # Original ExU 1.7.10 bedrockiumIngot.png untouched (bedrockium ingot).
    "bedrockium_ingot": lambda: _load_exu("bedrockiumIngot"),
    "kikoku": _kikoku,
    "healing_axe": lambda: _layered("defoliageAxe", "defoliageAxe1"),
    "destruction_pickaxe": lambda: _layered("destructionpickaxe", "destructionpickaxe1"),
    "erosion_shovel": lambda: _layered("erosionShovel", "erosionShovel1"),
    "reversing_hoe": lambda: _layered("temporalHoe", "temporalHoe1"),
    "etheric_sword": lambda: _layered("ethericsword", "ethericsword1"),
    "golden_lasso": lambda: _load_exu2("golden_lasso"),
    # 0.2.0 newly ported ExU2 items (original sprites, untouched).
    "glass_cutter": lambda: _load_exu2("glasscutter"),
    "trowel": lambda: _load_exu2("trowel"),
    "drop_of_evil": lambda: _load_exu2("evil_drop"),
    "cursed_lasso": lambda: _load_exu2("dark_lasso"),
}


def icon_names() -> tuple[str, ...]:
    """Names of all 2D item icons (also the ``item/<name>`` model names)."""
    return tuple(ICONS)


# Tool / weapon style icons that must use ``minecraft:item/handheld`` so the
# item is held at the vanilla first-person angle (blade/head pointing forward)
# instead of the flat bloated ``item/generated`` pose.  Everything else in
# :data:`ICONS` (ingots, nuggets, sigils, lassos, drop of evil) keeps the
# default ``minecraft:item/generated`` parent.
HANDHELD_ICONS: frozenset[str] = frozenset({
    "healing_axe",
    "destruction_pickaxe",
    "erosion_shovel",
    "reversing_hoe",
    "etheric_sword",
    "kikoku",
    "glass_cutter",
    "trowel",
})
GENERATED_ICON_PARENT = "minecraft:item/generated"
HANDHELD_ICON_PARENT = "minecraft:item/handheld"


def icon_parent(name: str) -> str:
    """Model parent for icon ``name``: handheld for tools, generated otherwise."""
    return HANDHELD_ICON_PARENT if name in HANDHELD_ICONS else GENERATED_ICON_PARENT


def render(name: str) -> Image.Image:
    """Render one 16x16 RGBA icon, validating the result."""
    if name not in ICONS:
        raise KeyError(f"unknown item icon: {name!r}")
    img = ICONS[name]()
    if img.mode != "RGBA":
        img = img.convert("RGBA")
    if img.size != (16, 16):
        raise ValueError(f"icon {name!r} must be 16x16, got {img.size}")
    if img.getbbox() is None:
        raise ValueError(f"icon {name!r} has no visible pixels")
    return img


def generate(pack: common.Pack) -> dict[str, str]:
    """Write all item icons + their item models into ``pack``.

    Textures go through :meth:`Pack.save_item_texture` (registers the item
    atlas), models through :meth:`Pack.write_item_model` as
    ``verymanyutilities:item/<name>``.  Tool / weapon icons listed in
    :data:`HANDHELD_ICONS` use parent ``minecraft:item/handheld`` so they get
    the vanilla tool hold orientation; all other 2D icons stay on
    ``minecraft:item/generated``.  Returns ``icon name -> texture id``.
    """
    generated: dict[str, str] = {}
    for name in ICONS:
        texture = pack.save_item_texture(name, render(name))
        pack.write_item_model(name, {
            "parent": icon_parent(name),
            "textures": {"layer0": texture},
        })
        generated[name] = texture
    return generated
