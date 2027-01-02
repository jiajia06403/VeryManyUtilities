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

so plain blocks register a model id, while SpikesBlock (custom ``apex=up/down/
north/south/east/west``) and the scanner (custom ``facing=...`` texture
property) register nested selects on custom_model_data index 1.
Model ids used by gen_items and therefore fixed by this module:

    verymanyutilities:block/<key>               full cube / carpet / torch etc.
    verymanyutilities:block/spikes/<type>       upright spike model (GUI icon)
    verymanyutilities:block/spikes/<type>_<apex> oriented wrapper (parent = upright)

All generated textures must go through ``pack.save_block_texture(rel, img)``
(registers the block atlas); generated models through
``pack.write_block_model(rel, data)``.

Textures: original Extra Utilities 1.7.10 textures by RWTema are reused
unmodified from ``assets/exu_textures/blocks``; where Extra Utilities 2
(1.10.2) has a dedicated/improved sprite it is taken from
``assets/exu_textures/exu2/blocks`` instead: all six spike pairs (stone /
creative are dedicated ExU2 sprites), the trash can tops/bottoms and the
redstone clock's 20-frame ``redstone_clock_on`` strip (cropped into one static
texture per frame) + ``redstone_clock_off``.
Compressed blocks are a faithful port of ExU2 1.10.2's ``SpriteCompressed``
(radial darkening, ``br = 1 - n/8.5 + (0.5 - d)/2`` with doubled darkening on
a thin border) applied to the original vanilla cobblestone / dirt / gravel /
sand / netherrack textures (``assets/vanilla_textures``).  Cursed earth references vanilla dirt directly
and overlays only the purple grass fringe; snad blocks reference vanilla
sand / red_sand / soul_sand directly (no custom textures).  Trader carpets and
the TPS meter stay procedural in block_art.py.  The scanner uses ExU2's
``interact_scanner`` / ``interact_side`` / ``interact_back`` sprites.

Model conventions:
* every block model carries an explicit ``display`` block: ``gui`` for the
  inventory icon and ``fixed`` with scale 1, because Rebar renders the placed
  block through a FIXED ItemDisplay (the vanilla ``fixed`` scale of 0.5 would
  only cover half the block).  Rebar's FIXED ItemDisplay anchors model y=0 at
  the carrier block's bottom face (``final_y = (model_y + fixed_ty) / 16``
  block-relative), so ``fixed`` translation is ``[0, 0, 0]`` for bottom-aligned
  full-height models -- a ``[0, 8, 0]`` translation floated the model half a
  block above the block when verified in game (26.3 / Rebar 0.49).  Exception:
  trader carpets are 1 px tall and ride on vanilla carpets (top face y=1 px),
  so their model top would coincide with / sink below the vanilla carpet top
  and become invisible; the carpet model therefore lifts ``fixed`` translation
  y by 0.2 (units of 1/16 block = 0.0125 block, i.e. 0.2 px) so the generated
  top face sits just above the carrier carpet's surface;
* carpets are 16x16x1 elements (not full cubes) with that slight fixed lift;
* trash cans match ExU2's ``BlockTrashCan``: body 2..14 / y 0..10, collar
  1..15 / y 10..14, top handle 5..11 x 7..9 / y 14..16, with world-aligned UVs
  slicing the 16x16 side sprite (the physical carrier is a BARRIER, so the
  pack provides the whole look);
* spikes are a 16-layer stepped pyramid (bottom face = spike_base texture, the
  four sides of every layer sample the matching row window of spike_side) with
  one wrapper model per apex direction that only overrides ``display.fixed``;
* the scanner base cube has one wrapper per custom ``facing`` texture property
  value that only overrides ``display.fixed.rotation`` (the eye face sits on
  ``up``); the property is declared with value count 20 so it sorts ahead of
  the TARGET carrier's ``power`` (16 values) and lands on CMD index 1;
* the magnum torch is a full-block-height (16 px) torch of uniform 4 px width
  made from the original magnumTorch / magnumTorchBase / magnumTorchTop
  textures, matching the original ExU 1.7.10 render (a single slender column
  with a glowing head, no base pedestal and no oversized flame);
* ``castle_door_frame`` is a synthetic item icon: a plain iron cube element
  plus a slightly inflated overlay element carrying the red concentric badge;
  the placed block selects ``castle_door/overlay_red`` / ``overlay_lime`` /
  ``castle_door/vanished`` through the custom ``overlay`` texture property.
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
# Carpet models sit on a vanilla carpet whose top face is already at y = 1 px,
# so their own top face must be lifted slightly to stay visible (0.2 model px
# = 0.2/16 block = 0.0125 block, matching the vanilla carpet surface offset).
CARPET_FIXED_TRANSLATION_Y = 0.2
CARPET_DISPLAY = {
    "gui": GUI_DISPLAY,
    "fixed": {
        "rotation": [0, 0, 0],
        "translation": [0, CARPET_FIXED_TRANSLATION_Y, 0],
        "scale": [1, 1, 1],
    },
}
COMPRESSED_MATERIALS = ("cobblestone", "dirt", "gravel", "sand", "netherrack")
COMPRESSED_LEVELS = range(1, 9)

# type -> (ExU2 base texture, ExU2 side texture), relative to the ExU2
# textures root.  ExU2 1.10.2 ships dedicated pairs for all six types, so
# stone / creative no longer need the ExU1.7.10 recolour fallback.
SPIKE_TYPES = ("wood", "stone", "iron", "gold", "diamond", "creative")
SPIKE_EXU2_TEXTURES = {
    spike_type: (f"spikes/spike_{spike_type}_base", f"spikes/spike_{spike_type}_side")
    for spike_type in SPIKE_TYPES
}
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
    """16x16x1 carpet element with explicit display transforms.

    The element only spans y 0..1 (height != 16 px).  Rebar renders the placed
    block through a FIXED ItemDisplay anchored at the carrier block's bottom
    face, i.e. ``final_y = (model_y + fixed_translation_y) / 16`` relative to
    the carrier block's bottom (verified in game on Minecraft 26.3 / Rebar
    0.49: a ``[0, 8, 0]`` translation floated the model half a block above the
    block).  Unlike full cubes, the physical carrier is a vanilla carpet whose
    top face already sits at 1 px, so a translation of 0 leaves the generated
    carpet top coincident with / slightly below the vanilla carpet top and the
    model disappears.  ``fixed`` translation y is therefore lifted by
    :data:`CARPET_FIXED_TRANSLATION_Y` (0.2 = 0.2/16 block = 0.0125 block,
    i.e. 0.2 px) so the top face renders just above the vanilla carpet surface;
    ``gui`` keeps ``GUI_DISPLAY`` and both scales stay ``[1, 1, 1]``.
    """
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
        # fixed translation y is slightly lifted (0.2) so the carpet top clears
        # the vanilla carpet's own top face (see docstring above)
        "display": CARPET_DISPLAY,
    }


def _magnum_torch_model(torch_tex: str, base_tex: str, top_tex: str) -> dict:
    """Upright torch built from the original ExU magnum torch textures.

    Follows the original Extra Utilities 1.7.10 Magnum Torch render: a single
    uniform 4 px wide column spanning the full carrier block (16 px tall, no
    base pedestal and no oversized flame cube).  The four side faces sample
    the full column sprite (magnumTorch.png rows 0..16: glowing head, bright
    ring, gold bands, dark wood shaft); the top face shows the glowing
    magnumTorchTop sprite and the bottom face the magnumTorchBase sprite.
    """
    column_uv = [6, 0, 10, 16]
    cap_uv = [6, 6, 10, 10]

    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": torch_tex, "torch": torch_tex, "base": base_tex, "top": top_tex},
        "elements": [
            {
                "from": [6, 0, 6], "to": [10, 16, 10],
                "faces": {
                    "north": {"uv": column_uv, "texture": "#torch"},
                    "south": {"uv": column_uv, "texture": "#torch"},
                    "east": {"uv": column_uv, "texture": "#torch"},
                    "west": {"uv": column_uv, "texture": "#torch"},
                    "up": {"uv": cap_uv, "texture": "#top"},
                    "down": {"uv": cap_uv, "texture": "#base"},
                },
            },
        ],
        "display": BLOCK_DISPLAY,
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


def _cursed_earth_model(top_tex: str, side_overlay: str) -> dict:
    """Cursed earth: vanilla dirt base + cascaded original grass overlay.

    The base element uses ``minecraft:block/dirt`` directly on every face; a
    slightly larger overlay element adds the original purple top texture on
    ``up`` and the transparent grass fringe (``side_overlay``) on the four
    sides.  ``down`` keeps the plain vanilla dirt.
    """
    full = [0, 0, 16, 16]
    dirt_faces = {name: {"uv": full, "texture": "#dirt"} for name in ("down", "up", "north", "south", "east", "west")}
    overlay_faces = {
        "up": {"uv": full, "texture": "#top"},
        "north": {"uv": full, "texture": "#overlay"},
        "south": {"uv": full, "texture": "#overlay"},
        "east": {"uv": full, "texture": "#overlay"},
        "west": {"uv": full, "texture": "#overlay"},
    }
    return {
        "parent": "minecraft:block/block",
        "textures": {
            "particle": top_tex,
            "dirt": "minecraft:block/dirt",
            "top": top_tex,
            "overlay": side_overlay,
        },
        "elements": [
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": dirt_faces},
            {"from": [-0.002, -0.002, -0.002], "to": [16.002, 16.002, 16.002], "faces": overlay_faces},
        ],
        "display": BLOCK_DISPLAY,
    }


# Redstone clock (ExU2 dial): the block exposes two custom block texture
# properties, picked through nested custom_model_data selects:
#   index 1: ``phase=0..19`` -- current dial frame, recomputed by the block
#     every game tick from its pulse schedule so the hand stays locked to the
#     real redstone cycle (ExU2's TextureRedstoneClock advances one frame per
#     tick: one full revolution per pulse period, frame 0 at the pulse);
#   index 2: ``clock=on|disabled`` -- ExU2's BlockRedstoneClock switches the
#     whole face to the static ``redstone_clock_off`` texture while an external
#     signal disables the clock, so the disabled branch always shows that face.
CLOCK_FRAMES = 20  # redstone_clock_on.png is 16x320 = 20 frames
# Rate range kept for reference only: the adjustable rate lives on the Kotlin
# side (RedstoneClockConfig); the pack no longer generates per-rate animated
# textures (no mcmeta at all -- the block drives the frame via ``phase``).
CLOCK_RATE_MIN = 2
CLOCK_RATE_MAX = 100
CLOCK_DEFAULT_RATE = 10


def _clock_clock_select(frame_model_id: str, off_model_id: str) -> dict:
    """Inner select on custom_model_data index 2 (``clock=on|disabled``)."""
    return {
        "type": "minecraft:select",
        "property": "custom_model_data",
        "index": 2,
        "cases": [{"when": "clock=on", "model": common.model_ref(frame_model_id)}],
        # unknown / missing clock property falls back to the running dial face
        # (``clock=disabled`` still matches its case, so old packs keep working)
        "fallback": common.model_ref(frame_model_id),
    }


def _clock_selector(frame_model_ids: list[str], off_model_id: str) -> dict:
    """Outer select on custom_model_data index 1 (``phase=0..19``)."""
    cases = [
        {
            "when": f"phase={frame}",
            "model": _clock_clock_select(model_id, off_model_id),
        }
        for frame, model_id in enumerate(frame_model_ids)
    ]
    return {
        "type": "minecraft:select",
        "property": "custom_model_data",
        "index": 1,
        "cases": cases,
        # missing / unknown phase falls back to frame 0 of the running dial
        "fallback": _clock_clock_select(frame_model_ids[0], off_model_id),
    }


def _build_redstone_clock(pack: common.Pack) -> None:
    # Static icon / disabled state: ExU2 redstone_clock_off (same pixels as the
    # ExU 1.7.10 timer face).  This model (verymanyutilities:block/redstone_clock)
    # is also the inventory icon referenced by gen_items.
    off_tex = _save_tex(pack, "redstone_clock_off", block_art.exu2_texture("redstone_clock_off"))
    off_model_id = _model_id("redstone_clock")
    pack.write_block_model("redstone_clock", _cube_all_model(off_tex))

    # Enabled: ExU2's 20-frame redstone_clock_on strip, cropped into one static
    # texture per frame.  The old free-running per-rate mcmeta animations are
    # gone -- the block reports the current frame itself (phase property).
    on_strip = block_art.exu2_texture("redstone_clock_on")
    frame_model_ids: list[str] = []
    for frame in range(CLOCK_FRAMES):
        rel = f"redstone_clock/frame_{frame}"
        tex = _save_tex(pack, rel, on_strip.crop((0, frame * 16, 16, (frame + 1) * 16)))
        pack.write_block_model(rel, _cube_all_model(tex))
        frame_model_ids.append(_model_id(rel))

    pack.register_block_case(
        "redstone_clock",
        _clock_selector(frame_model_ids, off_model_id),
    )


def _trash_can_model(side: str, top: str, bottom: str) -> dict:
    """ExU2-faithful trash can (port of ``BlockTrashCan.createBaseModel``).

    ExU2 builds the can from three boxes and renders the 16x16 front sprite
    extruded in 3D with world-aligned UVs -- each face samples the slice of
    the sprite its block-space coordinates cover:

    * body   x/z 2..14, y 0..10:  sprite cols 2..14, rows 6..16 (slatted barrel);
    * collar x/z 1..15, y 10..14: sprite cols 1..15, rows 2..6  (lid band, 1 px
      overhang per side);
    * handle x 5..11, z 7..9, y 14..16: sprite cols 5..11 (N/S) or 7..9 (E/W),
      rows 0..2 (top grip).

    ``up`` faces use the ExU2 top texture sampled at the box's x/z footprint
    and ``down`` faces the bottom texture (as ExU2's BoxModel does).
    """
    def elem(lo: tuple[int, int, int], hi: tuple[int, int, int], box_sides: dict[str, list[int]]) -> dict:
        x1, y1, z1 = lo
        x2, y2, z2 = hi
        faces = {name: {"uv": uv, "texture": "#side"} for name, uv in box_sides.items()}
        faces["up"] = {"uv": [x1, 16 - z2, x2, 16 - z1], "texture": "#top"}
        faces["down"] = {"uv": [x1, 16 - z2, x2, 16 - z1], "texture": "#bottom"}
        return {"from": list(lo), "to": list(hi), "faces": faces}

    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": top, "side": side, "top": top, "bottom": bottom},
        "elements": [
            # body: rows 6..16 of the side sprite, 12x12 footprint
            elem((2, 0, 2), (14, 10, 14), {
                name: [2, 6, 14, 16] for name in ("north", "south", "east", "west")
            }),
            # collar / lid band: rows 2..6, 14x14 footprint
            elem((1, 10, 1), (15, 14, 15), {
                name: [1, 2, 15, 6] for name in ("north", "south", "east", "west")
            }),
            # top handle: 6x2x2 bar, sides sample the grip rows 0..2
            elem((5, 14, 7), (11, 16, 9), {
                "north": [5, 0, 11, 2],
                "south": [5, 0, 11, 2],
                "east": [7, 0, 9, 2],
                "west": [7, 0, 9, 2],
            }),
        ],
        "display": BLOCK_DISPLAY,
    }


def _facing_selector(base_model_id: str, prop: str) -> dict:
    """Nested select on custom_model_data index 1 over a facing-like property.

    Used by the scanner: the scanner block exposes a custom ``facing`` texture
    property (declared with an inflated value count of 20 so it sorts ahead of
    the TARGET carrier's ``power`` state property and lands on CMD index 1),
    and each case picks the matching rotation wrapper written next to the base
    model.  Unknown / missing values fall back to the unrotated base model (up).
    """
    cases = [
        {"when": f"{prop}={face}", "model": common.model_ref(f"{base_model_id}_facing_{face}")}
        for face in SPIKE_APEXES
    ]
    return {
        "type": "minecraft:select",
        "property": "custom_model_data",
        "index": 1,
        "cases": cases,
        "fallback": common.model_ref(base_model_id),
    }


def _build_misc(pack: common.Pack) -> None:
    # --- original ExU 1.7.10 single-texture cubes -------------------------
    for key, exu_name, rel in (
        ("angel_block", "angelBlock", "angel_block"),
        ("sound_muffler", "sound_muffler", "sound_muffler"),
        ("rain_muffler", "rain_muffler", "rain_muffler"),
        # ExU's unpowered BUD / advanced BUD
        ("bud", "budoff", "redstone_bud"),
        ("bud_advanced", "advbudoff", "redstone_bud_advanced"),
    ):
        tex = _save_tex(pack, rel, block_art.exu_texture(exu_name))
        _register(pack, key, _cube_all_model(tex))

    # --- trash cans: barrel-shaped 3D model; side from ExU 1.7.10, ----------
    # top/bottom from ExU2 1.10.2.  trashcan = items, trashcan1 = fluids,
    # trashcan2 = energy (en_US.lang: tile.extrautils:trashcan.1 = Trash Can
    # (Fluids), .2 = Energy).  The physical carrier block is a BARRIER
    # (see TrashCan.kt), so the whole look comes from the resource pack.
    for key, exu_base, exu2_suffix in (
        ("trash_can", "trashcan", ""),
        ("trash_can_fluid", "trashcan1", "_fluid"),
        ("trash_can_energy", "trashcan2", "_energy"),
    ):
        # the original sprites have rounded transparent corners -> fill for opaque faces
        side = _save_tex(pack, f"{key}_side", block_art.make_opaque(block_art.exu_texture(exu_base)))
        top = _save_tex(pack, f"{key}_top", block_art.make_opaque(
            block_art.exu2_texture(f"trashcan_top{exu2_suffix}")))
        bottom = _save_tex(pack, f"{key}_bottom", block_art.make_opaque(
            block_art.exu2_texture(f"trashcan_bottom{exu2_suffix}")))
        _register(pack, key, _trash_can_model(side, top, bottom))

    # --- cursed earth: vanilla dirt base + original grass overlay --------
    cursed_top = _save_tex(pack, "cursed_earth_top", block_art.exu_texture("cursedearthtop"))
    cursed_overlay = _save_tex(pack, "cursed_earth_side_overlay", block_art.cursed_earth_side_overlay())
    pack.write_block_model("cursed_earth", _cursed_earth_model(cursed_top, cursed_overlay))
    pack.register_block_case("cursed_earth", _model_id("cursed_earth"))

    # --- redstone clock: ExU2 dial (per-frame static textures + off face) ---
    _build_redstone_clock(pack)

    # --- trading post: original top/side, oak planks on the bottom --------
    # (BlockTradingPost: icons[0] = planks (bottom), icons[1] = top)
    tp_side = _save_tex(pack, "trading_post_side", block_art.exu_texture("trading_post_side"))
    tp_top = _save_tex(pack, "trading_post_top", block_art.exu_texture("trading_post_top"))
    _register(pack, "trading_post", _cube_model(
        tp_side, tp_top, "minecraft:block/oak_planks", particle=tp_side))

    # --- tps meter: no ExU counterpart, procedural gauge -------------------
    tps_tex = _save_tex(pack, "tps_meter", block_art.tps_meter_texture())
    _register(pack, "tps_meter", _cube_all_model(tps_tex))

    # --- bedrockium block: procedural dark alloy (no ExU block sprite) -----
    bedrockium_tex = _save_tex(pack, "bedrockium_block", block_art.bedrockium_block_texture())
    _register(pack, "bedrockium_block", _cube_all_model(bedrockium_tex))

    # --- snad family: no custom textures, reference vanilla blocks --------
    for key, vanilla_tex in (
        ("snad", "minecraft:block/sand"),
        ("red_snad", "minecraft:block/red_sand"),
        ("soul_snad", "minecraft:block/soul_sand"),
    ):
        _register(pack, key, _cube_all_model(vanilla_tex))

    # --- magnum torch: original sprite textures in a full-block-height column
    torch_tex = _save_tex(pack, "magnum_torch", block_art.exu_texture("magnumTorch"))
    base_tex = _save_tex(pack, "magnum_torch_base", block_art.exu_texture("magnumTorchBase"))
    top_tex = _save_tex(pack, "magnum_torch_top", block_art.exu_texture("magnumTorchTop"))
    _register(pack, "magnum_torch", _magnum_torch_model(torch_tex, base_tex, top_tex))

    # --- scanner: ExU2 BlockAdvInteractor.Scanner (front eye on UP, back on
    # DOWN).  The physical carrier is a vanilla TARGET (shared with the other
    # redstone devices; power 0/15 drives the six-face redstone output), and
    # the scanner block exposes a custom ``facing`` texture property (values
    # up/down/north/south/east/west, declared count 20 to sort ahead of the
    # carrier's power=16 and occupy CMD index 1), so the pack ships six facing
    # wrappers around the base cube that only override display.fixed.rotation
    # (same rotation map as the spike apexes: rotX(-90) turns the model's +Y
    # eye face towards north, rotZ(-90) towards east).  The front eye texture
    # sits on the base model's up face; facing = the vanilla-observer-style
    # look direction at placement (the red "face" points away from the player).
    scanner_side = _save_tex(pack, "scanner_side", block_art.exu2_texture("interact_side"))
    scanner_front = _save_tex(pack, "scanner_front", block_art.exu2_texture("interact_scanner"))
    scanner_back = _save_tex(pack, "scanner_back", block_art.exu2_texture("interact_back"))
    scanner_base_id = _model_id("scanner")
    pack.write_block_model("scanner", _cube_model(
        scanner_side, scanner_front, scanner_back, particle=scanner_front))
    for face in SPIKE_APEXES:
        pack.write_block_model(
            f"scanner_facing_{face}",
            _spike_wrapper_model(scanner_base_id, SPIKE_APEX_ROTATION[face]),
        )
    pack.register_block_case("scanner", _facing_selector(scanner_base_id, "facing"))


def _build_spikes(pack: common.Pack) -> None:
    for spike_type in SPIKE_TYPES:
        base_src, side_src = SPIKE_EXU2_TEXTURES[spike_type]
        base_tex = _save_tex(pack, f"spikes/spike_{spike_type}_base", block_art.exu2_texture(base_src))
        side_tex = _save_tex(pack, f"spikes/spike_{spike_type}_side", block_art.exu2_texture(side_src))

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


# ---------------------------------------------------------------------------
# Castle door: Twilight-forest-style vanishing block badge.
# The placed block (frame and any filled variant) exposes the custom block
# texture property ``overlay=red|lime|none`` (see CastleDoorBlock); the pack
# overlays a small concentric-square badge on top of the vanilla carrier
# block (iron block for the empty frame, or whatever block fills the door).
# ---------------------------------------------------------------------------
# Badge palettes, outer ring / middle rings / centre 2x2 (brightest in the
# middle, like the original vanishing block sprite).  Red for the idle door,
# lime for the active one.
CASTLE_DOOR_RED_RINGS = (common.rgba(0x6e1010), common.rgba(0xb31313), common.rgba(0xff3b3b))
CASTLE_DOOR_LIME_RINGS = (common.rgba(0x2e4a10), common.rgba(0x5a8f1e), common.rgba(0x9be15d))


def _castle_door_overlay_texture(rings: tuple[common.RGBA, common.RGBA, common.RGBA]) -> Image.Image:
    """Concentric square badge confined to the central 8x8 (rows/cols 4..11).

    Every pixel outside that window stays fully transparent, so the overlay
    cube never hides the vanilla carrier block underneath.  Ring distance is
    the Chebyshev distance to the centre: 3 = outer dark outline, 1-2 = middle
    colour, 0 = bright centre 2x2.
    """
    outline, middle, center = rings
    img = common.new_image(16, 16)
    for y in range(4, 12):
        for x in range(4, 12):
            d = max(abs(x - 7.5), abs(y - 7.5)) - 0.5
            if d >= 3:
                color = outline
            elif d >= 1:
                color = middle
            else:
                color = center
            common.put(img, x, y, color)
    return img


def _castle_door_overlay_model(tex: str) -> dict:
    """Slightly inflated full cube whose faces carry only the transparent
    badge texture (same trick as the cursed earth overlay element)."""
    faces = {
        name: {"uv": [0, 0, 16, 16], "texture": "#overlay"}
        for name in ("down", "up", "north", "south", "east", "west")
    }
    return {
        "parent": "minecraft:block/block",
        "textures": {"particle": tex, "overlay": tex},
        "elements": [
            {"from": [-0.002, -0.002, -0.002], "to": [16.002, 16.002, 16.002], "faces": faces},
        ],
        "display": BLOCK_DISPLAY,
    }


def _castle_door_frame_model(overlay_tex: str) -> dict:
    """Item icon for the empty frame: iron cube + the red badge overlay."""
    full = [0, 0, 16, 16]

    def faces(tex_ref: str) -> dict:
        return {name: {"uv": full, "texture": tex_ref}
                for name in ("down", "up", "north", "south", "east", "west")}

    return {
        "parent": "minecraft:block/block",
        "textures": {
            "particle": "minecraft:block/iron_block",
            "iron": "minecraft:block/iron_block",
            "overlay": overlay_tex,
        },
        "elements": [
            {"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces("#iron")},
            {"from": [-0.002, -0.002, -0.002], "to": [16.002, 16.002, 16.002], "faces": faces("#overlay")},
        ],
        "display": BLOCK_DISPLAY,
    }


def _castle_door_selector(red_id: str, lime_id: str, vanished_id: str) -> dict:
    return {
        "type": "minecraft:select",
        "property": "custom_model_data",
        "index": 1,
        "cases": [
            {"when": "overlay=red", "model": common.model_ref(red_id)},
            {"when": "overlay=lime", "model": common.model_ref(lime_id)},
            {"when": "overlay=none", "model": common.model_ref(vanished_id)},
        ],
        # unknown / missing overlay property falls back to the idle red badge
        "fallback": common.model_ref(red_id),
    }


def _build_castle_door(pack: common.Pack) -> None:
    red_tex = _save_tex(pack, "castle_door/overlay_red",
                        _castle_door_overlay_texture(CASTLE_DOOR_RED_RINGS))
    lime_tex = _save_tex(pack, "castle_door/overlay_lime",
                         _castle_door_overlay_texture(CASTLE_DOOR_LIME_RINGS))
    pack.write_block_model("castle_door/overlay_red", _castle_door_overlay_model(red_tex))
    pack.write_block_model("castle_door/overlay_lime", _castle_door_overlay_model(lime_tex))
    # vanished door: render nothing (the vanilla STRUCTURE_VOID carrier is invisible anyway)
    pack.write_block_model("castle_door/vanished", {
        "parent": "minecraft:block/block",
        "elements": [],
        "display": BLOCK_DISPLAY,
    })
    pack.write_block_model("castle_door_frame", _castle_door_frame_model(red_tex))
    pack.register_block_case("castle_door_frame", _castle_door_selector(
        _model_id("castle_door/overlay_red"),
        _model_id("castle_door/overlay_lime"),
        _model_id("castle_door/vanished"),
    ))


def build(pack: common.Pack) -> None:
    _build_compressed(pack)
    _build_trader_carpets(pack)
    _build_misc(pack)
    _build_spikes(pack)
    _build_castle_door(pack)
