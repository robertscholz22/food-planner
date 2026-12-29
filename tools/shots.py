#!/usr/bin/env python3
"""tools/shots.py out a b c: puts screenshots from build/shots side by side."""
import os, sys
from PIL import Image
d = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "build", "shots")
ims = [Image.open(f"{d}/{n}.png").convert("RGB").resize((432, 960)) for n in sys.argv[2:]]
o = Image.new("RGB", (448 * len(ims) - 16, 960))
for i, im in enumerate(ims): o.paste(im, (448 * i, 0))
o.save(f"{d}/{sys.argv[1]}.png")
