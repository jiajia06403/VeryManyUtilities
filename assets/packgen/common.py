# -*- coding: utf-8 -*-
"""Shared helpers for the VeryManyUtilities resource pack generator.

The pack is generated from Python source plus Pillow; nothing here is loaded by
the plugin at runtime.  ``gen_blocks.py`` and ``gen_items.py`` both receive a
``Pack`` instance and register their models / cases through the small API
below, then ``generate_resource_pack.py`` finalizes item definitions, atlases,
metadata and the zip archive.
"""
from __future__ import annotations

import json
import math
import random
from pathlib import Path
from typing import Any, Iterable

from PIL import Image, ImageDraw

NAMESPACE = "verymanyutilities"
PACK_NAME = "VeryManyUtilities Resource Pack"
PACK_DESCRIPTION = "VeryManyUtilities resource pack: custom block models and item icons; vanilla fallback safe."
PACK_FORMAT_MIN = [75, 0]
PACK_FORMAT_MAX = [500, 0]

HERE = Path(__file__).resolve().parent          # assets/packgen
ASSETS_DIR = HERE.parent                        # assets
DEFAULT_BUILD_DIR = ASSETS_DIR / "build" / "pack"
DEFAULT_ZIP_PATH = ASSETS_DIR / "build" / "VeryManyUtilitiesPack.zip"
DEFAULT_PREVIEW_PATH = ASSETS_DIR / "build" / "preview.png"

# Table of vanilla item ids that back block items when no pack is installed.
# Vanilla 1.21.4+ item definitions for these point at ``minecraft:block/<id>``
# instead of ``minecraft:item/<id>``.
BLOCK_ITEM_TARGETS = {
    "black_wool", "white_wool", "light_blue_wool",
    "cobblestone", "dirt", "gravel", "sand", "red_sand", "soul_sand",
    "iron_block", "cyan_concrete", "redstone_block", "gold_block", "diamond_block",
    "emerald_block", "netherrack", "target", "oak_planks", "stone", "bedrock",
    "white_carpet", "orange_carpet", "magenta_carpet", "light_blue_carpet",
    "yellow_carpet", "lime_carpet", "pink_carpet", "gray_carpet",
    "light_gray_carpet", "cyan_carpet", "purple_carpet", "blue_carpet",
    "brown_carpet", "green_carpet", "red_carpet", "black_carpet",
}


def normalize_id(value: str) -> str:
    """Return a resource id without the implicit ``minecraft:`` namespace."""
    if value.startswith("minecraft:"):
        return value.split(":", 1)[1]
    return value


def mc_id(value: str) -> str:
    return value if ":" in value else f"minecraft:{value}"


def model_ref(model: str | dict[str, Any]) -> dict[str, Any]:
    """Wrap a model resource id as a model definition, or pass a definition through."""
    if isinstance(model, str):
        return {"type": "minecraft:model", "model": model}
    if not isinstance(model, dict):
        raise TypeError(f"model must be a resource id or definition dict, got {type(model)!r}")
    return model


class Pack:
    """Collects generated assets and writes the unpacked pack tree."""

    def __init__(self, build_dir: Path | str = DEFAULT_BUILD_DIR):
        self.build_dir = Path(build_dir)
        self.block_cases: list[dict[str, Any]] = []
        self.item_cases: dict[str, list[dict[str, Any]]] = {}
        self.item_fallbacks: dict[str, dict[str, Any]] = {}
        self.item_atlas: list[str] = []
        self.block_atlas: list[str] = []
        self._written: set[str] = set()
        self._recent_item_keys: set[str] = set()

    # ---- low-level output -------------------------------------------------
    def _path(self, rel_path: str) -> Path:
        rel = rel_path.replace("\\", "/").lstrip("/")
        if ".." in rel.split("/"):
            raise ValueError(f"unsafe relative path: {rel_path!r}")
        path = self.build_dir / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        return path

    def write_json(self, rel_path: str, data: Any) -> None:
        path = self._path(rel_path)
        text = json.dumps(data, ensure_ascii=False, separators=(",", ":"))
        path.write_text(text, encoding="utf-8")
        self._written.add(rel_path.replace("\\", "/").lstrip("/"))

    def write_texture(self, rel_path: str, image: Image.Image) -> str:
        """Write ``textures/<rel_path>.png`` and return its namespaced resource id."""
        rel = rel_path.replace("\\", "/").lstrip("/")
        if rel.endswith(".png"):
            rel = rel[:-4]
        path = self._path(f"assets/{NAMESPACE}/textures/{rel}.png")
        image.convert("RGBA").save(path, optimize=True)
        return f"{NAMESPACE}:{rel}"

    def register_block_atlas(self, resource: str) -> None:
        if resource not in self.block_atlas:
            self.block_atlas.append(resource)

    def register_item_atlas(self, resource: str) -> None:
        if resource not in self.item_atlas:
            self.item_atlas.append(resource)

    def save_block_texture(self, rel_path: str, image: Image.Image) -> str:
        resource = self.write_texture(f"block/{rel_path}", image)
        self.register_block_atlas(resource)
        return resource

    def save_item_texture(self, rel_path: str, image: Image.Image) -> str:
        resource = self.write_texture(f"item/{rel_path}", image)
        self.register_item_atlas(resource)
        return resource

    def write_block_model(self, rel_path: str, data: Any) -> None:
        self.write_json(f"assets/{NAMESPACE}/models/block/{rel_path}.json", data)

    def write_item_model(self, rel_path: str, data: Any) -> None:
        self.write_json(f"assets/{NAMESPACE}/models/item/{rel_path}.json", data)

    # ---- registration API -------------------------------------------------
    def register_block_case(self, key: str, model: str | dict[str, Any], when: str | None = None) -> None:
        """Register a block-texture-entity case (``air.json`` select on CMD index 0)."""
        when = when or f"{NAMESPACE}:{key}"
        if any(case["when"] == when for case in self.block_cases):
            raise ValueError(f"duplicate block case: {when}")
        self.block_cases.append({"when": when, "model": model_ref(model)})

    def register_item_case(
        self,
        target: str,
        key: str,
        model: str | dict[str, Any],
        fallback: str | dict[str, Any] | None = None,
        when: str | None = None,
        fallback_tree: dict[str, Any] | None = None,
    ) -> None:
        """Register an item definition case for vanilla item ``target``.

        ``model`` is either a model resource id or a full model definition
        (e.g. a nested select).  ``fallback`` can be a model resource id
        (``minecraft:block/white_wool`` / ``minecraft:item/paper``) or a whole
        model definition; ``fallback_tree`` is the complete vanilla ``model``
        object used for complex vanilla definitions such as the clock.  If all
        are omitted, ``minecraft:item/<target>`` (or ``minecraft:block/<target>``
        for known block items) is used.
        """
        target = normalize_id(target)
        when = when or f"{NAMESPACE}:{key}"
        existing = self.item_cases.setdefault(target, [])
        if any(case["when"] == when for case in existing):
            raise ValueError(f"duplicate item case for {target}: {when}")

        if fallback_tree is not None:
            fb = fallback_tree
        elif isinstance(fallback, dict):
            fb = fallback
        else:
            if fallback is None:
                if target == "clock":
                    clock = json.loads((HERE / "vanilla_clock.json").read_text(encoding="utf-8"))
                    fb = clock["model"]
                else:
                    fb = f"{NAMESPACE}:__MISSING_FALLBACK__:{target}"
            else:
                fb = fallback
            if isinstance(fb, str):
                if fb.startswith("minecraft:") or ":" in fb:
                    fb = {"type": "minecraft:model", "model": fb}
                else:
                    raise ValueError(f"fallback resource id must be namespaced: {fb!r}")

        previous = self.item_fallbacks.get(target)
        if previous is not None and previous != fb:
            raise ValueError(
                f"conflicting fallback for vanilla item {target}; "
                "all cases for one item definition must share the same fallback"
            )
        self.item_fallbacks[target] = fb
        existing.append({"when": when, "model": model_ref(model)})

    # ---- finalize ---------------------------------------------------------
    def validate_structure(self) -> None:
        """Cheap structural checks before writing the final metadata files."""
        if not self.block_cases:
            raise ValueError("no block cases registered")
        if not self.item_cases:
            raise ValueError("no item cases registered")
        for target, fb in self.item_fallbacks.items():
            raw = json.dumps(fb, ensure_ascii=False)
            if "__MISSING_FALLBACK__" in raw:
                raise ValueError(
                    f"vanilla item {target!r} needs an explicit fallback model id "
                    f"(e.g. fallback='minecraft:block/{target}' or 'minecraft:item/{target}')"
                )

    def finalize(self) -> None:
        self.validate_structure()

        write_pack_icon(self._path("pack.png"))
        self.write_json("pack.mcmeta", {
            "pack": {
                "description": PACK_DESCRIPTION,
                "min_format": PACK_FORMAT_MIN,
                "max_format": PACK_FORMAT_MAX,
            }
        })

        # Block texture entity item model: Rebar sets ITEM_MODEL=air and puts the
        # block key / state properties into custom_model_data strings.  Without
        # this pack, air.json stays vanilla -> the item display is invisible and
        # the original vanilla carrier block remains visible.
        self.write_json("assets/minecraft/items/air.json", {
            "model": {
                "type": "minecraft:select",
                "property": "custom_model_data",
                "index": 0,
                "cases": self.block_cases,
                "fallback": {"type": "minecraft:model", "model": "minecraft:item/air"},
            }
        })

        # Inventory icons / item models, scoped by custom_model_data[0] = Rebar key.
        for target, cases in sorted(self.item_cases.items()):
            definition = {
                "model": {
                    "type": "minecraft:select",
                    "property": "custom_model_data",
                    "index": 0,
                    "cases": cases,
                    "fallback": self.item_fallbacks[target],
                }
            }
            self.write_json(f"assets/minecraft/items/{target}.json", definition)

        if self.block_atlas:
            self.write_json("assets/minecraft/atlases/blocks.json", {
                "sources": [{"type": "single", "resource": r} for r in sorted(self.block_atlas)],
            })
        if self.item_atlas:
            self.write_json("assets/minecraft/atlases/items.json", {
                "sources": [{"type": "single", "resource": r} for r in sorted(self.item_atlas)],
            })

    def written_files(self) -> set[str]:
        return set(self._written)


# ---------------------------------------------------------------------------
# Pixel-art helpers shared by the item and block generators
# ---------------------------------------------------------------------------
RGBA = tuple[int, int, int, int]


def rgb(value: int | str) -> RGBA:
    if isinstance(value, str):
        value = int(value.lstrip("#"), 16)
    return ((value >> 16) & 0xFF, (value >> 8) & 0xFF, value & 0xFF, 255)


def rgba(value: int | str, alpha: int = 255) -> RGBA:
    r, g, b, _ = rgb(value)
    return (r, g, b, alpha)


def shade(color: RGBA, factor: float) -> RGBA:
    """Multiply RGB by ``factor`` (keep alpha)."""
    r, g, b, a = color
    return (
        max(0, min(255, int(round(r * factor)))),
        max(0, min(255, int(round(g * factor)))),
        max(0, min(255, int(round(b * factor)))),
        a,
    )


def mix(c1: RGBA, c2: RGBA, t: float) -> RGBA:
    return tuple(int(round(c1[i] + (c2[i] - c1[i]) * t)) for i in range(4))  # type: ignore[return-value]


def tint(color: RGBA, hex_color: int, amount: float = 0.3) -> RGBA:
    return mix(color, rgba(hex_color), amount)


def new_image(width: int = 16, height: int = 16, color: RGBA | None = None) -> Image.Image:
    return Image.new("RGBA", (width, height), color or (0, 0, 0, 0))


def put(img: Image.Image, x: int, y: int, color: RGBA) -> None:
    if 0 <= x < img.width and 0 <= y < img.height:
        img.putpixel((x, y), color)


def fill_rect(img: Image.Image, x0: int, y0: int, x1: int, y1: int, color: RGBA) -> None:
    """Inclusive integer rectangle."""
    px = img.load()
    for y in range(max(0, y0), min(img.height - 1, y1) + 1):
        for x in range(max(0, x0), min(img.width - 1, x1) + 1):
            px[x, y] = color


def outline_rect(img: Image.Image, x0: int, y0: int, x1: int, y1: int, color: RGBA) -> None:
    px = img.load()
    for x in range(x0, x1 + 1):
        if 0 <= x < img.width:
            if 0 <= y0 < img.height:
                px[x, y0] = color
            if 0 <= y1 < img.height:
                px[x, y1] = color
    for y in range(y0, y1 + 1):
        if 0 <= y < img.height:
            if 0 <= x0 < img.width:
                px[x0, y] = color
            if 0 <= x1 < img.width:
                px[x1, y] = color


def noise_texture(
    palette: Iterable[int | str | RGBA],
    seed: int = 0,
    size: int = 16,
    density: float = 1.0,
    alpha: int = 255,
) -> Image.Image:
    """Tileable-ish speckled texture using a deterministic palette ramp."""
    colors: list[RGBA] = []
    for c in palette:
        if isinstance(c, tuple):
            colors.append((c[0], c[1], c[2], alpha))
        else:
            colors.append(rgba(c, alpha))
    rng = random.Random(seed)
    img = new_image(size, size)
    for y in range(size):
        for x in range(size):
            if density < 1.0 and rng.random() > density:
                continue
            put(img, x, y, colors[rng.randrange(len(colors))])
    return img


def upscale_nearest(img: Image.Image, factor: int) -> Image.Image:
    return img.resize((img.width * factor, img.height * factor), Image.NEAREST)


def iso_cube_icon(texture: Image.Image, size: int = 64) -> Image.Image:
    """Render a small isometric Preview cube, used only for the preview sheet."""
    tex = texture.resize((32, 32), Image.NEAREST).convert("RGBA")
    top = tex.copy()
    for y in range(32):
        for x in range(32):
            r, g, b, a = top.getpixel((x, y))
            top.putpixel((x, y), (min(255, int(r * 1.12)), min(255, int(g * 1.12)), min(255, int(b * 1.12)), a))
    left = tex.copy()
    for y in range(32):
        for x in range(32):
            r, g, b, a = left.getpixel((x, y))
            left.putpixel((x, y), (int(r * 0.78), int(g * 0.78), int(b * 0.78), a))
    right = tex.copy()
    for y in range(32):
        for x in range(32):
            r, g, b, a = right.getpixel((x, y))
            right.putpixel((x, y), (int(r * 0.92), int(g * 0.92), int(b * 0.92), a))

    # Faux isometric: top rhombus + two sheared side faces.
    canvas = new_image(size, size)
    half = 16
    origin_y = 4
    # top diamond from top texture (squashed vertically)
    top_iso = top.resize((44, 22), Image.BILINEAR)
    canvas.alpha_composite(top_iso, (10, origin_y))
    left_iso = left.transform((22, 24), Image.AFFINE, (1, -0.45, 0, 0, 0.92, 0), resample=Image.NEAREST)
    right_iso = right.transform((22, 24), Image.AFFINE, (1, 0.45, 0, 0, 0.92, 0), resample=Image.NEAREST)
    canvas.alpha_composite(left_iso, (10, origin_y + 18))
    canvas.alpha_composite(right_iso, (32, origin_y + 18))
    return canvas


def write_pack_icon(path: Path) -> None:
    """Generate the 64x64 pack.png (a golden cog on a deep purple field)."""
    img = new_image(64, 64, rgba(0x1c1426))
    d = ImageDraw.Draw(img)
    for y in range(8, 56):
        for x in range(8, 56):
            if (x + y) % 7 == 0:
                img.putpixel((x, y), rgba(0x2a2038))
    d.ellipse((11, 11, 52, 52), fill=rgba(0xd7a53a), outline=rgba(0x5c3a12), width=2)
    for i in range(8):
        ang = i * math.pi / 4
        cx = 32 + math.cos(ang) * 23
        cy = 32 + math.sin(ang) * 23
        d.ellipse((cx - 6, cy - 6, cx + 6, cy + 6), fill=rgba(0xf2c95c), outline=rgba(0x5c3a12), width=1)
    d.ellipse((20, 20, 43, 43), fill=rgba(0x3a2a52), outline=rgba(0x7ee0d0), width=2)
    d.ellipse((27, 27, 36, 36), fill=rgba(0x9ff5e6))
    img.save(path, optimize=True)
