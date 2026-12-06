#!/usr/bin/env python3
"""Build contact sheets from extracted video frames."""
from PIL import Image
import os

frames_dir = "/tmp/frames"
files = sorted(f for f in os.listdir(frames_dir) if f.startswith("f_") and f.endswith(".jpg"))
print(f"frames: {len(files)}")

COLS, ROWS = 5, 3
PER = COLS * ROWS
W = 270  # frame width

for sheet_idx in range(0, len(files), PER):
    batch = files[sheet_idx:sheet_idx + PER]
    imgs = [Image.open(os.path.join(frames_dir, f)) for f in batch]
    fh = imgs[0].height
    sheet = Image.new("RGB", (COLS * (W + 4) + 4, ROWS * (fh + 22) + 4), (32, 32, 32))
    from PIL import ImageDraw
    d = ImageDraw.Draw(sheet)
    for i, (f, im) in enumerate(zip(batch, imgs)):
        r, c = divmod(i, COLS)
        x = 4 + c * (W + 4)
        y = 4 + r * (fh + 22)
        sheet.paste(im, (x, y))
        d.text((x + 4, y + fh + 4), f.replace(".jpg", ""), fill=(255, 220, 80))
    out = f"/tmp/frames/sheet_{sheet_idx // PER + 1}.jpg"
    sheet.save(out, quality=72)
    print(out, sheet.size)
