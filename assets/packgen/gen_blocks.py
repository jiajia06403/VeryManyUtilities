# -*- coding: utf-8 -*-
"""Block asset generator (models + textures + air.json cases).

IMPLEMENTATION CONTRACT (read me before editing)
------------------------------------------------
Entry point: ``build(pack: common.Pack) -> None``.

The generator must register one block-texture case per placeable block key via
``pack.register_block_case(key, model_or_selector)``.  Rebar's block texture
entity builds its item's custom_model_data as:

    strings[0] = "verymanyutilities:<block key>"
    strings[1:] = "<state property>=<value>" from getBlockTextureProperties()

so plain blocks register a model id, while SpikesBlock (state ``apex=up/down/
north/south/east/west``) registers a nested select on custom_model_data index 1.
Model ids used by gen_items and therefore fixed by this module:

    verymanyutilities:block/<key>               full cube / carpet / torch etc.
    verymanyutilities:block/spikes/<type>       upright spike model (GUI icon)
    verymanyutilities:block/spikes/<type>_<apex> oriented wrapper (parent = upright)

All generated textures must go through ``pack.save_block_texture(rel, img)``
(registers the block atlas); generated models through
``pack.write_block_model(rel, data)``.

Textures: original Extra Utilities 1.7.10 textures by RWTema are reused
unmodified from ``assets/exu_textures/blocks`` (the 30 PNGs this generator
needs are vendored there, like the item textures in assets/exu_textures/items);
see block_art.py for the full provenance list.  The remaining blocks
(compressed blocks via ExU's own TextureComprBlock algorithm, stone / creative
spikes, snad, trader carpets, TPS meter) are generated in block_art.py.

Model conventions:
* every block model carries an explicit ``display`` block: ``gui`` for the
  inventory icon and ``fixed`` with scale 1, because Rebar renders the placed
  block through a FIXED ItemDisplay (the vanilla ``fixed`` scale of 0.5 would
  only cover half the block);
* carpets are 16x16x1 elements (not full cubes);
* spikes are a 16-layer stepped pyramid (bottom face = spike_base texture, the
  four sides of every layer sample the matching row window of spike_side) with
  one wrapper model per apex direction that only overrides ``display.fixed``;
* the magnum torch is a tall (22.4 px = 1.4 blocks) torch made from the
  original magnumTorch / magnumTorchBase / magnumTorchTop textures.
"""
from __future__ import annotations

from PIL import Image

from . import block_art, common
from .common import NAMESPACE

# ---------------------------------------------------------------------------
# Shared display transforms
# ---------------------------------------------------------------------------
GUI_DISPLAY = {"rotation": [30, 225, 0], "translation": [0, -0.5, 0], "scale": [0.625, 0.625, 0.625]}
FIXED_DISPLAY = {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}
BLOCK_DISPLAY = {"gui": GUI_DISPLAY, "fixed": FIXED_DISPLAY}
# The magnum torch is 1.4 blocks tall, so its GUI icon uses a smaller scale.
TORCH_DISPLAY = {
    "gui": {"rotation": [30, 225, 0], "translation": [0, -0.15, 0], "scale": [0.5, 0.5, 0.5]},
    "fixed": FIXED_DISPLAY,
}

COMPRESSED_MATERIALS = ("cobblestone", "dirt", "gravel", "sand")
COMPRESSED_LEVELS = range(1, 9)

# type -> (original base texture, original side texture).  ExU 1.7.10 shipped
# wood / gold / diamond, plus the unnamed default pair which is the iron spike
# ("spike_base.name=Iron Spike").  stone / creative are recoloured variants.
SPIKE_TYPES = ("wood", "stone", "iron", "gold", "diamond", "creative")
SPIKE_ORIGINAL_TEXTURES = {
    "wood": ("spike_base_wood", "spike_side_wood"),
    "iron": ("spike_base", "spike_side"),
    "gold": ("spike_base_gold", "spike_side_gold"),
    "diamond": ("spike_base_diamond", "spike_side_diamond"),
}
SPIKE_DERIVED_TYPES = ("stone", "creative")
SPIKE_APEXES = ("up", "down", "north", "south", "east", "west")
SPIKE_APEX_ROTATION = {
    "up": [0, 0, 0],
    "down": [180, 0, 0],
    "north": [-90, 0, 0],
    "south": [90, 0, 0],
    "east": [0, 0, -90],
    "west": [0, 0, 90],
}


def _model_id(rel: str) -> str:
    return f"{NAMESPACE}:block/{rel}"


def _save_tex(pack: common.Pack, rel: str, image: Image.Image) -> str:
    return pack.save_block_texture(rel, image)


def _register(pack: common.Pack, key: str, model: dict) -> None:
    pack.write_block_model(key, model)
    pack.register_block_case(key, _model_id(key))


# ---------------------------------------------------------------------------
# Generic model builders
# ---------------------------------------------------------------------------
def _cube_all_model(tex: str) -> dict:
    return {
        "parent": "minecraft:block/cube_all",
        "textures": {"all": tex, "particle": tex},
        "display": BLOCK_DISPLAY,
    }


def _cube_model(side: str, top: str | None = None, bottom: str | None = None,
                particle: str | None = None) -> dict:
    """Full cube with separate side / top / bottom textures."""
    top = top or side
    bottom = bottom or side
    return {
        "parent": "minecraft:block/cube",
        "textures": {
            "up": top, "down": bottom,
            "north": side, "south": side, "east": side, "west": side,
            "particle": particle or side,
        },
        "display": BLOCK_DISPLAY,
    }


def _carpet_model(tex: str) -> dict:
    """16x16x1 carpet element with explicit display transforms."""
    full = [0, 0, 16, 16]
    edge = [0, 0, 16, 1]

    def face(uv: list[int], cull: str | None = None) -> dict:
        f = {"uv": uv, "texture": "#wool"}
        if cull:
            f["cullface"] = cull
        return f

    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": tex, "wool": tex},
        "elements": [{
            "from": [0, 0, 0],
            "to": [16, 1, 16],
            "faces": {
                "down": face(full, "down"),
                "up": face(full),
                "north": face(edge, "north"),
                "south": face(edge, "south"),
                "west": face(edge, "west"),
                "east": face(edge, "east"),
            },
        }],
        "display": BLOCK_DISPLAY,
    }


def _magnum_torch_model(torch_tex: str, base_tex: str, top_tex: str) -> dict:
    """Upright 1.4-block torch built from the original ExU magnum torch textures.

    The original textures are 4 px wide sprites centred in a 16x16 PNG
    (magnumTorch: 4x16 column; magnumTorchBase / magnumTorchTop: 4x4 cubes), so
    every face samples the matching sub-rectangle of the original sprite.
    Total height 22.4 px = 1.4 blocks, bottom on y=0, centred on the block.
    """
    cube_uv = [6, 6, 10, 10]

    def tex_cube_faces(tex_ref: str, uv: list[int], skip: tuple[str, ...] = ()) -> dict:
        faces = {}
        for name in ("down", "up", "north", "south", "east", "west"):
            if name not in skip:
                faces[name] = {"uv": uv, "texture": tex_ref}
        return faces

    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": top_tex, "torch": torch_tex, "base": base_tex, "top": top_tex},
        "elements": [
            {   # wooden base cube (6x4x6 px), bottom on y=0
                "from": [5, 0, 5], "to": [11, 4, 11],
                "faces": tex_cube_faces("#base", cube_uv),
            },
            {   # 4x4 px torch column, rows 4..16 of magnumTorch.png (1:1 pixels)
                "from": [6, 4, 6], "to": [10, 16, 10],
                "faces": {
                    "north": {"uv": [6, 4, 10, 16], "texture": "#torch"},
                    "south": {"uv": [6, 4, 10, 16], "texture": "#torch"},
                    "east": {"uv": [6, 4, 10, 16], "texture": "#torch"},
                    "west": {"uv": [6, 4, 10, 16], "texture": "#torch"},
                    # top ring shows the golden band row of the column sprite
                    "up": {"uv": [6, 5, 10, 6], "texture": "#torch"},
                },
            },
            {   # glowing flame head, 7 px wide, 6.4 px tall -> top at y=22.4
                "from": [4.5, 16, 4.5], "to": [11.5, 22.4, 11.5],
                "faces": tex_cube_faces("#top", cube_uv, skip=("down",)),
            },
        ],
        "display": TORCH_DISPLAY,
    }


# ---------------------------------------------------------------------------
# Spikes: 16-layer stepped pyramid + one rotation wrapper per apex
# ---------------------------------------------------------------------------
def _spike_elements() -> list[dict]:
    """Stepped 4-sided pyramid, base on y=0 (16x16) and apex at (8, 16, 8).

    Layer ``i`` covers y ``i..i+1`` with width ``16 - i`` px (x/z from
    ``i/2`` to ``16 - i/2``).  This always contains the 9-layer barrier
    fallback shape (base plate + shrunken layers) while being a finer, smoother
    pyramid.  The vertical faces of each layer sample the matching row of
    ``spike_side``; the bottom face shows the full ``spike_base`` texture, like
    the original ExU 1.7.10 RenderBlockSpike pyramid.  Down faces of higher
    layers are omitted because they sit on the (visible) top face below.
    """
    elements: list[dict] = []
    for i in range(16):
        y0, y1 = float(i), float(i + 1)
        x0, x1 = i / 2.0, 16.0 - i / 2.0
        v0, v1 = float(15 - i), float(16 - i)
        side = {"uv": [x0, v0, x1, v1], "texture": "#side"}
        faces: dict[str, dict] = {
            "north": dict(side), "south": dict(side), "east": dict(side), "west": dict(side),
            "up": {"uv": [x0, v0, x1, v1], "texture": "#side"},
        }
        if i == 0:
            for name in ("north", "south", "east", "west"):
                faces[name]["cullface"] = name
            faces["down"] = {"uv": [0, 0, 16, 16], "texture": "#base", "cullface": "down"}
        elements.append({"from": [x0, y0, x0], "to": [x1, y1, x1], "faces": faces})
    return elements


def _spike_base_model(base_tex: str, side_tex: str) -> dict:
    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": base_tex, "base": base_tex, "side": side_tex},
        "elements": _spike_elements(),
        "display": BLOCK_DISPLAY,
    }


def _spike_wrapper_model(base_model_id: str, rotation: list[int]) -> dict:
    return {
        "parent": base_model_id,
        "display": {
            "gui": GUI_DISPLAY,
            "fixed": {"rotation": list(rotation), "translation": [0, 0, 0], "scale": [1, 1, 1]},
        },
    }


def _spike_selector(base_model_id: str) -> dict:
    cases = [
        {"when": f"apex={apex}", "model": common.model_ref(f"{base_model_id}_{apex}")}
        for apex in SPIKE_APEXES
    ]
    return {
        "type": "minecraft:select",
        "property": "custom_model_data",
        "index": 1,
        "cases": cases,
        # unknown / missing apex property falls back to the upright spike
        "fallback": common.model_ref(base_model_id),
    }


# ---------------------------------------------------------------------------
# Builders per block family
# ---------------------------------------------------------------------------
def _build_compressed(pack: common.Pack) -> None:
    for material in COMPRESSED_MATERIALS:
        for level in COMPRESSED_LEVELS:
            key = f"compressed_{material}_{level}"
            tex = _save_tex(pack, key, block_art.compressed_texture(material, level))
            _register(pack, key, _cube_all_model(tex))


def _build_trader_carpets(pack: common.Pack) -> None:
    for color in block_art.CARPET_COLORS:
        for trapped in (False, True):
            key = f"{'trapped_' if trapped else ''}trader_carpet_{color}"
            tex = _save_tex(pack, key, block_art.trader_carpet_texture(color, trapped))
            _register(pack, key, _carpet_model(tex))


def _build_misc(pack: common.Pack) -> None:
    # --- original ExU 1.7.10 single-texture cubes -------------------------
    for key, exu_name, rel in (
        ("angel_block", "angelBlock", "angel_block"),
        ("sound_muffler", "sound_muffler", "sound_muffler"),
        ("rain_muffler", "rain_muffler", "rain_muffler"),
        # ExU's unpowered BUD / advanced BUD and its timer badge
        ("bud", "budoff", "redstone_bud"),
        ("bud_advanced", "advbudoff", "redstone_bud_advanced"),
        ("redstone_clock", "timer", "redstone_clock"),
    ):
        tex = _save_tex(pack, rel, block_art.exu_texture(exu_name))
        _register(pack, key, _cube_all_model(tex))

    # --- trash cans: side / top / bottom from the three original sets -----
    # trashcan = items, trashcan1 = fluids, trashcan2 = energy
    # (en_US.lang: tile.extrautils:trashcan.1 = Trash Can (Fluids), .2 = Energy)
    for key, exu_base in (
        ("trash_can", "trashcan"),
        ("trash_can_fluid", "trashcan1"),
        ("trash_can_energy", "trashcan2"),
    ):
        # the original sprites have rounded transparent corners -> fill for full cubes
        side = _save_tex(pack, f"{key}_side", block_art.make_opaque(block_art.exu_texture(exu_base)))
        top = _save_tex(pack, f"{key}_top", block_art.make_opaque(block_art.exu_texture(f"{exu_base}_top")))
        bottom = _save_tex(pack, f"{key}_bottom", block_art.make_opaque(block_art.exu_texture(f"{exu_base}_bottom")))
        _register(pack, key, _cube_model(side, top, bottom, particle=top))

    # --- cursed earth: original top/side, plain dirt on the bottom --------
    # (BlockCursedEarth.getIcon: side 0 -> dirt, side 1 -> cursedearthtop)
    cursed_side = _save_tex(pack, "cursed_earth_side", block_art.exu_texture("cursedearthside"))
    cursed_top = _save_tex(pack, "cursed_earth_top", block_art.exu_texture("cursedearthtop"))
    _register(pack, "cursed_earth", _cube_model(
        cursed_side, cursed_top, "minecraft:block/dirt", particle=cursed_side))

    # --- trading post: original top/side, oak planks on the bottom --------
    # (BlockTradingPost: icons[0] = planks (bottom), icons[1] = top)
    tp_side = _save_tex(pack, "trading_post_side", block_art.exu_texture("trading_post_side"))
    tp_top = _save_tex(pack, "trading_post_top", block_art.exu_texture("trading_post_top"))
    _register(pack, "trading_post", _cube_model(
        tp_side, tp_top, "minecraft:block/oak_planks", particle=tp_side))

    # --- tps meter: no ExU counterpart, procedural gauge -------------------
    tps_tex = _save_tex(pack, "tps_meter", block_art.tps_meter_texture())
    _register(pack, "tps_meter", _cube_all_model(tps_tex))

    # --- snad family: procedural on vanilla sand / soul sand palettes ------
    for key, image in (
        ("snad", block_art.snad_texture()),
        ("red_snad", block_art.red_snad_texture()),
        ("soul_snad", block_art.soul_snad_texture()),
    ):
        tex = _save_tex(pack, key, image)
        _register(pack, key, _cube_all_model(tex))

    # --- magnum torch: original sprite textures in a 1.4-block torch model --
    torch_tex = _save_tex(pack, "magnum_torch", block_art.exu_texture("magnumTorch"))
    base_tex = _save_tex(pack, "magnum_torch_base", block_art.exu_texture("magnumTorchBase"))
    top_tex = _save_tex(pack, "magnum_torch_top", block_art.exu_texture("magnumTorchTop"))
    _register(pack, "magnum_torch", _magnum_torch_model(torch_tex, base_tex, top_tex))


def _build_spikes(pack: common.Pack) -> None:
    for spike_type in SPIKE_TYPES:
        if spike_type in SPIKE_ORIGINAL_TEXTURES:
            base_src, side_src = SPIKE_ORIGINAL_TEXTURES[spike_type]
            base_img = block_art.exu_texture(base_src)
            side_img = block_art.exu_texture(side_src)
        else:
            base_img = block_art.derived_spike_texture("base", spike_type)
            side_img = block_art.derived_spike_texture("side", spike_type)
        base_tex = _save_tex(pack, f"spikes/spike_{spike_type}_base", base_img)
        side_tex = _save_tex(pack, f"spikes/spike_{spike_type}_side", side_img)

        base_rel = f"spikes/{spike_type}"
        base_model_id = _model_id(base_rel)
        pack.write_block_model(base_rel, _spike_base_model(base_tex, side_tex))
        for apex in SPIKE_APEXES:
            pack.write_block_model(
                f"{base_rel}_{apex}",
                _spike_wrapper_model(base_model_id, SPIKE_APEX_ROTATION[apex]),
            )
        # GUI item icon: gen_items references the upright base model
        # (verymanyutilities:block/spikes/<type>); placed blocks select the
        # oriented wrapper through custom_model_data[1] = "apex=<direction>".
        pack.register_block_case(f"spike_{spike_type}", _spike_selector(base_model_id))


def build(pack: common.Pack) -> None:
    _build_compressed(pack)
    _build_trader_carpets(pack)
    _build_misc(pack)
    _build_spikes(pack)
