# -*- coding: utf-8 -*-
"""Generate the VeryManyUtilities client resource pack.

Outputs (all under ``assets/build/`` which is gitignored):
  - pack/                         unpacked pack tree, kept for inspection
  - VeryManyUtilitiesPack.zip     installable resource pack (pack root at zip root)
  - preview.png                   contact sheet of generated textures

Run from the repository root:
    python assets/generate_resource_pack.py

Requires Pillow.  The generated pack mirrors the Rebar + Pylon conventions:
  * inventory items keep their vanilla base item and are routed by
    ``custom_model_data[0] = verymanyutilities:<rebar key>`` (Rebar writes this
    automatically for every item built with ItemStackBuilder.rebar);
  * placed blocks use Rebar's packet-based block texture entity: its item has
    ``item_model = minecraft:air`` and the same custom_model_data strings, so
    ``assets/minecraft/items/air.json`` maps the block key (+ optional block
    state properties such as ``apex=up``) to the pack's block model;
  * every override falls back to the vanilla model, so a client without this
    pack (or a player with custom block textures disabled) sees the normal
    vanilla carrier block / item.
"""
from __future__ import annotations

import shutil
import sys
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
if str(HERE) not in sys.path:
    sys.path.insert(0, str(HERE))

from PIL import Image, ImageDraw, ImageFont  # noqa: E402

from packgen import common  # noqa: E402
from packgen.common import (  # noqa: E402
    DEFAULT_BUILD_DIR,
    DEFAULT_PREVIEW_PATH,
    DEFAULT_ZIP_PATH,
    NAMESPACE,
    Pack,
)
from packgen import gen_blocks, gen_items  # noqa: E402


def validate_pack(pack: Pack) -> None:
    """Validate structure, resource references and coverage."""
    errors: list[str] = []

    def check_model_ref(ref: object, where: str) -> None:
        if not isinstance(ref, dict):
            errors.append(f"{where}: model definition is not an object: {ref!r}")
            return
        typ = ref.get("type")
        if typ == "minecraft:model" or typ == "model":
            model = ref.get("model")
            if not isinstance(model, str):
                errors.append(f"{where}: missing model id in {ref!r}")
                return
            if model.startswith(NAMESPACE + ":"):
                rel = f"assets/{NAMESPACE}/models/{model.split(':', 1)[1]}.json"
                if not (pack.build_dir / rel).is_file():
                    errors.append(f"{where}: missing generated model {model} ({rel})")
        elif typ == "minecraft:select" or typ == "select":
            if ref.get("property") == "custom_model_data":
                if not isinstance(ref.get("index"), int):
                    errors.append(f"{where}: custom_model_data select needs integer index")
            # Other properties (e.g. vanilla's context_dimension in the clock
            # fallback tree) are allowed untouched.
            cases = ref.get("cases")
            if not isinstance(cases, list) or not cases:
                errors.append(f"{where}: nested select has no cases")
            else:
                for i, case in enumerate(cases):
                    check_model_ref(case.get("model"), f"{where}.cases[{i}]")
            if "fallback" in ref:
                check_model_ref(ref["fallback"], f"{where}.fallback")
        elif typ in ("minecraft:range_dispatch", "range_dispatch"):
            entries = ref.get("entries")
            if isinstance(entries, list):
                for i, entry in enumerate(entries):
                    if isinstance(entry, dict):
                        check_model_ref(entry.get("model"), f"{where}.entries[{i}]")
            if "fallback" in ref:
                check_model_ref(ref["fallback"], f"{where}.fallback")
        elif typ in (None,):
            errors.append(f"{where}: model definition has no type")
        # Other vanilla model definition types are allowed untouched.

    # air / block cases
    for i, case in enumerate(pack.block_cases):
        when = case.get("when", "")
        if not when.startswith(f"{NAMESPACE}:"):
            errors.append(f"block case[{i}] has unexpected when={when!r}")
        check_model_ref(case.get("model"), f"block case {when}")

    # item cases
    for target, cases in pack.item_cases.items():
        for i, case in enumerate(cases):
            when = case.get("when", "")
            if not when.startswith(f"{NAMESPACE}:"):
                errors.append(f"item {target} case[{i}] has unexpected when={when!r}")
            check_model_ref(case.get("model"), f"item {target} case {when}")
        check_model_ref(pack.item_fallbacks[target], f"item {target} fallback")

    # every generated custom model should be referenced, every custom texture registered
    referenced: set[str] = set()

    def collect(ref: object) -> None:
        if isinstance(ref, dict):
            if ref.get("type") in ("minecraft:model", "model") and isinstance(ref.get("model"), str):
                if ref["model"].startswith(NAMESPACE + ":"):
                    referenced.add(f"assets/{NAMESPACE}/models/{ref['model'].split(':', 1)[1]}.json")
            for value in ref.values():
                collect(value)
        elif isinstance(ref, list):
            for value in ref:
                collect(value)

    for case in pack.block_cases:
        collect(case)
    for cases in pack.item_cases.values():
        for case in cases:
            collect(case)
    for fb in pack.item_fallbacks.values():
        collect(fb)

    for rel in sorted(pack.written_files()):
        if rel.startswith(f"assets/{NAMESPACE}/models/") and rel.endswith(".json"):
            if rel not in referenced:
                errors.append(f"unreferenced generated model: {rel}")
            try:
                import json
                json.loads((pack.build_dir / rel).read_text(encoding="utf-8"))
            except Exception as exc:  # noqa: BLE001
                errors.append(f"invalid JSON in {rel}: {exc}")

    if errors:
        raise SystemExit("Resource pack validation failed:\n  - " + "\n  - ".join(errors))


def build_preview(pack: Pack, preview_path: Path) -> None:
    """Contact sheet with every generated texture (nearest-neighbour upscaled)."""
    textures_root = pack.build_dir / "assets" / NAMESPACE / "textures"
    files = sorted(p for p in textures_root.rglob("*.png")) if textures_root.exists() else []
    # The redstone clock ships one copy of the animated strip per rate (99
    # identical PNGs that only differ in their .mcmeta timings); preview one.
    files = [
        p for p in files
        if not (p.parent.name == "redstone_clock" and p.name.startswith("on_") and p.name != "on_10.png")
    ]
    if not files:
        return

    cols = 8
    label_h = 14
    cell_w = 64
    cell_h = 64 + label_h
    margin = 10
    rows = (len(files) + cols - 1) // cols
    title_h = 34
    sheet = Image.new("RGB", (margin * 2 + cols * cell_w, title_h + rows * cell_h + margin), (24, 24, 30))
    draw = ImageDraw.Draw(sheet)
    font = ImageFont.load_default()
    draw.text((margin, 8), f"VeryManyUtilities pack textures ({len(files)})  "
                           f"blocks={len(pack.block_atlas)} items={len(pack.item_atlas)}  "
                           f"block cases={len(pack.block_cases)}  item defs={len(pack.item_cases)}",
              fill=(238, 210, 130), font=font)

    for i, path in enumerate(files):
        rel = path.relative_to(textures_root).with_suffix("").as_posix()
        col, row = i % cols, i // cols
        x = margin + col * cell_w
        y = title_h + row * cell_h
        bg = Image.new("RGBA", (56, 56), (44, 44, 54, 255))
        try:
            tex = Image.open(path).convert("RGBA")
        except Exception:  # noqa: BLE001
            continue
        # animated strips are tall: crop to first frame
        if tex.height > tex.width and tex.height % tex.width == 0:
            tex = tex.crop((0, 0, tex.width, tex.width))
        tex = tex.resize((56, 56), Image.NEAREST)
        bg.alpha_composite(tex, (0, 0))
        sheet.paste(bg.convert("RGB"), (x, y))
        label = rel.replace("block/", "b/").replace("item/", "i/")
        draw.text((x, y + 58), label[:11], fill=(210, 210, 220), font=font)
        if len(label) > 11:
            draw.text((x, y + 66), label[11:22], fill=(160, 160, 172), font=font)

    preview_path.parent.mkdir(parents=True, exist_ok=True)
    sheet.save(preview_path, optimize=True)


def zip_pack(build_dir: Path, zip_path: Path) -> None:
    zip_path.parent.mkdir(parents=True, exist_ok=True)
    if zip_path.exists():
        zip_path.unlink()
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as zf:
        for path in sorted(build_dir.rglob("*")):
            if path.is_file():
                arc = path.relative_to(build_dir).as_posix()
                zf.write(path, arc)


def main() -> int:
    build_dir = DEFAULT_BUILD_DIR
    if build_dir.exists():
        shutil.rmtree(build_dir)
    build_dir.mkdir(parents=True, exist_ok=True)

    pack = Pack(build_dir)
    gen_blocks.build(pack)
    gen_items.build(pack)
    pack.finalize()
    validate_pack(pack)
    build_preview(pack, DEFAULT_PREVIEW_PATH)
    zip_pack(build_dir, DEFAULT_ZIP_PATH)

    file_count = sum(1 for p in build_dir.rglob("*") if p.is_file())
    print("Resource pack generated:")
    print(f"  {DEFAULT_ZIP_PATH.relative_to(HERE.parent)}")
    print(f"  {build_dir.relative_to(HERE.parent)} (unpacked, {file_count} files)")
    print(f"  {DEFAULT_PREVIEW_PATH.relative_to(HERE.parent)} (texture contact sheet)")
    print(f"  block cases: {len(pack.block_cases)}  item definitions: {len(pack.item_cases)}  "
          f"custom block textures: {len(pack.block_atlas)}  custom item textures: {len(pack.item_atlas)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
