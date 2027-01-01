#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Writes the launcher icon's vectors from the apple BootAnimation draws.

The boot animation owns the mark: its path is written out once, in
app/src/dev/idroid/panel/BootAnimation.java, and the launcher icon is the same outline
(not a redrawn one), so the picture a start of iOS ends on and the icon in the app
drawer cannot drift apart. Run from the repository root:

    python3 tools/gen_boot_icon.py
"""
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ANIMATION = ROOT / "app/src/dev/idroid/panel/BootAnimation.java"
DRAWABLE = ROOT / "app/res/drawable"

# The mark inside an adaptive icon: 37 dp of the 72 dp safe area, as it is inside the tile
# on the boot screen, whose apple is 0.76 of the tile's width.
SCALE = 0.456


def outline() -> str:
    source = ANIMATION.read_text(encoding="utf-8")
    # Every command up to the tile's gradient: the body, then the leaf, as two subpaths.
    block = re.search(r"apple\.moveTo.*?(?=tilePaint\.setShader)", source, re.S).group(0)
    parts = []
    for line in block.strip().split("\n"):
        line = line.strip().rstrip(";")
        if not line.startswith("apple."):
            continue
        call, rest = line.split("(", 1)
        numbers = [float(n.strip().rstrip("f")) for n in rest.rstrip(")").split(",") if n.strip()]
        if call == "apple.moveTo":
            parts.append("M%s,%s" % tuple(_n(n) for n in numbers))
        elif call == "apple.lineTo":
            parts.append("L%s,%s" % tuple(_n(n) for n in numbers))
        elif call == "apple.cubicTo":
            parts.append("C" + ",".join(_n(n) for n in numbers))
        elif call == "apple.close":
            parts.append("Z")
    return " ".join(parts)


def _n(value: float) -> str:
    text = ("%.2f" % value).rstrip("0").rstrip(".")
    return "0" if text in ("-0", "") else text


def vector(color: str, comment: str) -> str:
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {comment}
     Written by tools/gen_boot_icon.py from the same outline BootAnimation draws, so that the
     launcher icon and the picture the boot ends on cannot drift apart. The mark is 37 dp wide
     inside the 72 dp safe area of an adaptive icon, as it is inside the tile on the boot screen. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <group
        android:translateX="54"
        android:translateY="54"
        android:scaleX="{SCALE}"
        android:scaleY="{SCALE}">
        <path
            android:fillColor="{color}"
            android:pathData="{outline()}" />
    </group>
</vector>
"""


def main() -> None:
    (DRAWABLE / "ic_launcher_foreground.xml").write_text(
        vector("#F8FCFF", "The launcher icon: the apple of the boot animation, in its own white."),
        encoding="utf-8")
    (DRAWABLE / "ic_launcher_monochrome.xml").write_text(
        vector("#FFFFFF", "The launcher icon in one colour, for themed icons (Android 13+)."),
        encoding="utf-8")
    print("wrote ic_launcher_foreground.xml and ic_launcher_monochrome.xml")


if __name__ == "__main__":
    main()
