#!/usr/bin/env python3
"""tools/iosshots.py <run id>: joins a run's screenshots into build/shots/ios.png."""
import glob, sys
from PIL import Image
f = sorted(glob.glob(f"build/ios/{sys.argv[1]}/ios-results/screenshots/*.png"))
o = Image.new("RGB", (330 * ((len(f) + 1) // 2), 1420))
for i, x in enumerate(f): o.paste(Image.open(x).convert("RGB").resize((322, 700)), (330 * (i // 2), 710 * (i % 2)))
o.save("build/shots/ios.png")
