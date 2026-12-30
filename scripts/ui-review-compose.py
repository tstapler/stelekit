#!/usr/bin/env python3
"""Lays out `<set>__<label>-<description>__<condition>.png` frames as one labelled image per option.

`--columns 2` puts the options of a set and condition side by side on one sheet instead.
"""
import argparse
import collections
import pathlib
import sys

from PIL import Image, ImageDraw, ImageFont

FRAME_WIDTH = 720
GAP = 24
BAR = 88

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("frames", type=pathlib.Path)
parser.add_argument("out", type=pathlib.Path)
parser.add_argument("--columns", type=int, choices=(1, 2), default=1)
args = parser.parse_args()

sheets = collections.defaultdict(list)
for path in sorted(args.frames.glob("*.png")):
    parts = path.stem.split("__")
    if len(parts) != 3 or "-" not in parts[1]:
        sys.exit(f"{path.name}: expected <set>__<label>-<description>__<condition>.png")
    sheets[(parts[0], parts[2])].append((parts[1], path))
if not sheets:
    sys.exit(f"No frames in {args.frames}: does the test capture when stelekit.ui.review is set?")

font = ImageFont.load_default(size=52)
for (name, condition), frames in sorted(sheets.items()):
    images = []
    for variant, path in frames:
        image = Image.open(path).convert("RGB")
        height = round(image.height * FRAME_WIDTH / image.width)
        images.append((variant, image.resize((FRAME_WIDTH, height), Image.LANCZOS)))
    if args.columns == 1:
        for variant, image in images:
            label, description = variant.split("-", 1)
            single = Image.new("RGB", (FRAME_WIDTH, BAR + image.height), "black")
            caption = f"{label}   {description.replace('-', ' ')}"
            ImageDraw.Draw(single).text((20, 14), caption, fill="white", font=font)
            single.paste(image, (0, BAR))
            target = args.out / f"{name}-{condition}-{label}.png"
            single.save(target, optimize=True)
            print(target.resolve())
        continue
    columns = min(args.columns, len(images))
    cell_height = BAR + max(image.height for _, image in images)
    rows = (len(images) + columns - 1) // columns
    sheet = Image.new(
        "RGB",
        (columns * FRAME_WIDTH + (columns + 1) * GAP, BAR + rows * (cell_height + GAP) + GAP),
        "#808080",
    )
    draw = ImageDraw.Draw(sheet)
    draw.text((GAP, 16), f"{name} / {condition}", fill="black", font=font)
    for index, (variant, image) in enumerate(images):
        x = GAP + (index % columns) * (FRAME_WIDTH + GAP)
        y = BAR + (index // columns) * (cell_height + GAP)
        label, description = variant.split("-", 1)
        draw.rectangle((x, y, x + FRAME_WIDTH - 1, y + BAR - 1), fill="black")
        draw.text((x + 20, y + 14), f"{label}   {description.replace('-', ' ')}", fill="white", font=font)
        sheet.paste(image, (x, y + BAR))
    target = args.out / f"{name}-{condition}.png"
    sheet.save(target, optimize=True)
    print(target.resolve())
