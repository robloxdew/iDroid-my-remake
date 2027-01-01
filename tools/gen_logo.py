# SPDX-License-Identifier: GPL-3.0-or-later

# /// script
# requires-python = ">=3.11"
# ///
"""Writes the project's picture, the app icon with a dew drop on it, in the forms it is
used in:

  app/res/drawable/ic_launcher_foreground.xml   the launcher icon: the blue icon, the drop
                                                white
  app/res/drawable/ic_launcher_monochrome.xml   one colour for themed icons: the drop is a
                                                hole in the icon
  assets/idroid-logo.svg                        the same picture for the web
  assets/idroid-boot.svg                        the app's boot animation for the web: an
                                                animated SVG (SMIL, no script, so it also
                                                runs in an <img>), in a loop

The shapes, numbers and the story's timing are those of
app/src/dev/idroid/panel/BootAnimation.java, in its units (the icon 136 wide, its middle
at the origin); change them there and here together.

usage: uv run tools/gen_logo.py      (from anywhere; writes into the repository)
"""

import os
import re

LIGHT, DEEP = "#5AB0FF", "#0B47C4"
TILE, GLYPH, BLACK = "#1E7BFF", "#EAF4FF", "#000000"
DROP_DEEP = "#BEDCFF"

# The icon: a rounded square, its middle at the origin, corner radius 30.
TILE_PATH = ("M-68,-38A30,30 0 0 1 -38,-68L38,-68A30,30 0 0 1 68,-38"
             "L68,38A30,30 0 0 1 38,68L-38,68A30,30 0 0 1 -68,38Z")
# The drop around its own origin: tip up at -104, round below with radius 44 (the same
# cubics BootAnimation builds).
DROP_PATH = ("M0,-104C7,-66 44,-18 44,0C44,24.3 24.3,44 0,44"
             "C-24.3,44 -44,24.3 -44,0C-44,-18 -7,-66 0,-104Z")
GLYPH_SCALE, GLYPH_Y = 0.42, 2

# The story, in seconds, as BootAnimation tells it.
INTRO = 3.4
ICON_IN = 0.45
FALL, LAND = 0.55, 1.15
LAND_END = LAND + 0.12
SPLASH, SPLASHED = 1.2, 1.75
RIPPLE, RIPPLED = 1.25, 1.95
SINK, SUNK = 1.3, 2.05
DROP_FROM, TILE_TOP = -330.0, -68.0
RIPPLE_MAX = 132.0
SPLASH_FLUNG = ((-62, -44, 6), (58, -50, 5), (-34, -76, 4), (36, -84, 4), (0, -96, 3))


def n(value):
    """A number as SVG writes it: no trailing zeros, no exponent."""
    text = ("%.2f" % value).rstrip("0").rstrip(".")
    return "0" if text in ("-0", "") else text


def apple():
    """The drop, as a closed subpath (the picture's subject)."""
    return [DROP_PATH]


def _placed(path, scale, dy):
    """A path of number pairs, scaled and moved down by dy: for callers that cannot scale."""
    numbers = [float(v) for v in re.findall(r"-?\d+(?:\.\d+)?", path)]
    placed = [n(v * scale + (dy if i % 2 else 0)) for i, v in enumerate(numbers)]
    order = iter(placed)
    return re.sub(r"-?\d+(?:\.\d+)?", lambda m: next(order), path)


def _glass():
    """The shine on the icon's face: two diagonal streaks, kept inside its rounded corners."""
    return ('<ellipse cx="0" cy="-50" rx="62" ry="26" fill="url(#sheen)"/>\n'
            '<ellipse cx="-28" cy="-56" rx="26" ry="12" fill="url(#sheen)" opacity="0.6"/>\n')


def _shine():
    """The drop's own light: one highlight up its left side, the way a drop holds light."""
    return ('<ellipse cx="-16" cy="-8" rx="9" ry="17" fill="#FFFFFF" opacity="0.55"'
            ' transform="rotate(-14 -16 -8)"/>\n')


def _bead():
    """A bead of the splash left on the icon's face, below and right of the drop."""
    return ('<g transform="translate(46 44) scale(0.17)"><path fill="#FFFFFF"'
            ' opacity="0.72" d="%s"/></g>\n' % DROP_PATH)


def _defs():
    """The two gradients and the tile's outline as a clip, for the still picture."""
    return (
        '<defs>'
        '<linearGradient id="body" x1="0" y1="%s" x2="0" y2="%s" gradientUnits="userSpaceOnUse">'
        '<stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>'
        '<linearGradient id="drop" x1="0" y1="-104" x2="0" y2="44" gradientUnits="userSpaceOnUse">'
        '<stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>'
        '<linearGradient id="sheen" x1="0" y1="-76" x2="0" y2="-24" gradientUnits="userSpaceOnUse">'
        '<stop offset="0" stop-color="#FFFFFF" stop-opacity="0.30"/>'
        '<stop offset="1" stop-color="#FFFFFF" stop-opacity="0"/></linearGradient>'
        '<clipPath id="tile"><path d="%s"/></clipPath>'
        '</defs>\n'
        % (n(TILE_TOP), n(-TILE_TOP), LIGHT, DEEP, GLYPH, DROP_DEEP, TILE_PATH)
    )


def _icon():
    """The app icon: its body, the shine on it, its rim, the drop with its light and a bead."""
    return (
        '<path fill="url(#body)" d="%s"/>\n'
        '<g clip-path="url(#tile)">%s</g>\n'
        '<path fill="none" stroke="#FFFFFF" stroke-opacity="0.22" stroke-width="3" d="%s"/>\n'
        '%s'
        '<g transform="translate(0 %s) scale(%s)"><path fill="url(#drop)" d="%s"/>%s</g>\n'
        % (TILE_PATH, _glass(), TILE_PATH, _bead(), n(GLYPH_Y), n(GLYPH_SCALE), DROP_PATH, _shine())
    )


def logo_svg():
    """The still picture: the app icon, on black."""
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="-200 -200 400 400"'
        ' width="400" height="400" role="img"'
        ' aria-label="iDroid: a blue app icon with a dew drop on it">\n'
        "<!-- Written by tools/gen_logo.py. -->\n"
        "<title>iDroid: a blue app icon with a dew drop on it</title>\n"
        '<desc>The icon and the drop are the project\'s own drawings.</desc>\n'
        '%s'
        '<rect x="-200" y="-200" width="400" height="400" rx="44" fill="%s"/>\n'
        "%s</svg>\n" % (_defs(), BLACK, _icon())
    )


def _at(seconds):
    """A moment of the story as a fraction of the loop."""
    return max(0.0, min(1.0, seconds / INTRO))


def _fall_keyframes():
    """The drop's foot on its way down, sampled so the curve reads as a fall."""
    times, values = [], []
    for step in range(0, 9):
        u = step / 8.0
        times.append(_at(FALL + u * (LAND - FALL)))
        values.append("0 %s" % n(DROP_FROM + (TILE_TOP - DROP_FROM) * u * u))
    return ";".join(n(t) for t in times), ";".join(values)


def boot_svg():
    """The boot animation: a dew drop falls on the icon, splashes and sinks into it."""
    fall_times, fall_values = _fall_keyframes()
    squash = ("%s;%s;%s" % (n(_at(LAND)), n(_at(LAND_END)),
                            n(_at(LAND_END + 0.02))))

    tile = (
        '<path fill="url(#body)" d="%s">'
        '<animate attributeName="opacity" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;1" values="0;1;1"/></path>\n'
        % (TILE_PATH, n(INTRO), n(_at(ICON_IN)))
    )
    glyph = (
        '<g transform="translate(0 %s) scale(%s)">'
        '<path fill="%s" d="%s" opacity="0">'
        '<animate attributeName="opacity" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;%s;1" values="0;0;1;1"/></path></g>\n'
        % (n(GLYPH_Y), n(GLYPH_SCALE), GLYPH, DROP_PATH, n(INTRO),
           n(_at(SINK)), n(_at(SUNK)))
    )
    falling = (
        '<g opacity="0.95">'
        '<animateTransform attributeName="transform" type="translate" dur="%ss"'
        ' repeatCount="indefinite" keyTimes="0;%s;1" values="0 %s;%s;%s"/>'
        '<animate attributeName="opacity" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;%s;%s;1" values="0;0.95;0.95;0;0"/>'
        '<g><animateTransform attributeName="transform" type="scale" dur="%ss"'
        ' repeatCount="indefinite" keyTimes="0;%s;1" values="1 1;2 0.5;1 1"/>'
        '<path fill="%s" d="%s"/></g></g>\n'
        % (n(INTRO), fall_times, n(DROP_FROM), "0 %s" % n(TILE_TOP), "0 %s" % n(TILE_TOP),
           n(INTRO), n(_at(FALL)), n(_at(SINK)), n(_at(SUNK)), n(INTRO), squash,
           GLYPH, DROP_PATH)
    )
    ripple = (
        '<ellipse cx="0" cy="%s" rx="8" ry="2" fill="none" stroke="%s"'
        ' stroke-width="3" opacity="0">'
        '<animate attributeName="rx" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;%s;1" values="8;%s;%s;%s"/>'
        '<animate attributeName="ry" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;%s;1" values="2;%s;%s;%s"/>'
        '<animate attributeName="opacity" dur="%ss" repeatCount="indefinite"'
        ' keyTimes="0;%s;%s;%s;1" values="0;0.8;0.4;0;0"/></ellipse>\n'
        % (n(TILE_TOP), GLYPH,
           n(INTRO), n(_at(RIPPLE)), n(_at(RIPPLED)),
           n(RIPPLE_MAX * 0.5), n(RIPPLE_MAX), n(RIPPLE_MAX),
           n(INTRO), n(_at(RIPPLE)), n(_at(RIPPLED)),
           n(RIPPLE_MAX * 0.13), n(RIPPLE_MAX * 0.26), n(RIPPLE_MAX * 0.26),
           n(INTRO), n(_at(RIPPLE)), n(_at(RIPPLE + 0.12)), n(_at(RIPPLED)))
    )
    splash = []
    for dx, dy, r in SPLASH_FLUNG:
        splash.append(
            '<circle cx="0" cy="%s" r="%s" fill="%s" opacity="0">'
            '<animate attributeName="cx" dur="%ss" repeatCount="indefinite"'
            ' keyTimes="0;%s;%s;1" values="0;%s;%s;%s"/>'
            '<animate attributeName="cy" dur="%ss" repeatCount="indefinite"'
            ' keyTimes="0;%s;%s;1" values="%s;%s;%s;%s"/>'
            '<animate attributeName="opacity" dur="%ss" repeatCount="indefinite"'
            ' keyTimes="0;%s;%s;%s;1" values="0;0.8;0.4;0;0"/></circle>\n'
            % (n(TILE_TOP), n(r), GLYPH,
               n(INTRO), n(_at(SPLASH)), n(_at(SPLASHED)), n(dx), n(dx), n(dx),
               n(INTRO), n(_at(SPLASH)), n(_at(SPLASHED)),
               n(TILE_TOP), n(TILE_TOP + dy), n(TILE_TOP + dy * 0.1 + 70),
               n(TILE_TOP + dy * 0.1 + 70),
               n(INTRO), n(_at(SPLASH)), n(_at(SPLASH + 0.2)), n(_at(SPLASHED)))
        )
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="-200 -200 400 400"'
        ' width="400" height="400" role="img"'
        ' aria-label="iDroid boot animation: a dew drop falls on the app icon and'
        ' sinks into it">\n'
        "<!-- Written by tools/gen_logo.py. -->\n"
        "<title>iDroid boot animation: a dew drop falls on the app icon and sinks"
        " into it</title>\n"
        '<desc>The icon and the drop are the project\'s own drawings.</desc>\n'
        '<defs><linearGradient id="body" x1="0" y1="%s" x2="0" y2="%s"'
        ' gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="%s"/>'
        '<stop offset="1" stop-color="%s"/></linearGradient></defs>\n'
        '<rect x="-200" y="-200" width="400" height="400" rx="44" fill="%s"/>\n'
        "%s%s%s%s%s</svg>\n"
        % (n(TILE_TOP), n(-TILE_TOP), LIGHT, DEEP, BLACK,
           tile, glyph, ripple, "".join(splash), falling)
    )


FOREGROUND = """<?xml version="1.0" encoding="utf-8"?>
<!-- Written by tools/gen_logo.py: the app icon, in its colours. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <group
        android:translateX="54"
        android:translateY="54"
        android:scaleX="0.29"
        android:scaleY="0.29">
        <path android:pathData="%s">
            <aapt:attr name="android:fillColor">
                <gradient
                    android:type="linear"
                    android:startX="0"
                    android:startY="%s"
                    android:endX="0"
                    android:endY="%s"
                    android:startColor="%s"
                    android:endColor="%s" />
            </aapt:attr>
        </path>
        <group>
            <clip-path android:pathData="%s" />
            <path android:pathData="M-62,-50 a62,26 0 1 0 124,0 a62,26 0 1 0 -124,0 z">
                <aapt:attr name="android:fillColor">
                    <gradient
                        android:type="linear"
                        android:startX="0"
                        android:startY="-76"
                        android:endX="0"
                        android:endY="-24"
                        android:startColor="#4DFFFFFF"
                        android:endColor="#00FFFFFF" />
                </aapt:attr>
            </path>
            <path
                android:pathData="M-54,-56 a26,12 0 1 0 52,0 a26,12 0 1 0 -52,0 z"
                android:fillAlpha="0.6">
                <aapt:attr name="android:fillColor">
                    <gradient
                        android:type="linear"
                        android:startX="0"
                        android:startY="-76"
                        android:endX="0"
                        android:endY="-24"
                        android:startColor="#4DFFFFFF"
                        android:endColor="#00FFFFFF" />
                </aapt:attr>
            </path>
        </group>
        <path
            android:fillColor="#00000000"
            android:strokeColor="#FFFFFF"
            android:strokeAlpha="0.22"
            android:strokeWidth="3"
            android:pathData="%s" />
        <group
            android:translateX="46"
            android:translateY="44"
            android:scaleX="0.17"
            android:scaleY="0.17">
            <path
                android:fillColor="#FFFFFF"
                android:fillAlpha="0.72"
                android:pathData="%s" />
        </group>
        <group
            android:translateY="%s"
            android:scaleX="%s"
            android:scaleY="%s">
            <path android:pathData="%s">
                <aapt:attr name="android:fillColor">
                    <gradient
                        android:type="linear"
                        android:startX="0"
                        android:startY="-104"
                        android:endX="0"
                        android:endY="44"
                        android:startColor="%s"
                        android:endColor="%s" />
                </aapt:attr>
            </path>
            <path
                android:fillColor="#FFFFFF"
                android:fillAlpha="0.55"
                android:pathData="M-25,-8 a9,17 0 1 0 18,0 a9,17 0 1 0 -18,0 z" />
        </group>
    </group>
</vector>
""" % (TILE_PATH, n(TILE_TOP), n(-TILE_TOP), LIGHT, DEEP, TILE_PATH, TILE_PATH, DROP_PATH,
       GLYPH_Y, GLYPH_SCALE, GLYPH_SCALE, DROP_PATH, GLYPH, DROP_DEEP)


MONOCHROME = """<?xml version="1.0" encoding="utf-8"?>
<!-- Written by tools/gen_logo.py: the app icon, in one colour. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">
    <group
        android:translateX="54"
        android:translateY="54"
        android:scaleX="0.29"
        android:scaleY="0.29">
        <path
            android:fillColor="%s"
            android:fillType="evenOdd"
            android:pathData="%s%s" />
    </group>
</vector>
""" % (GLYPH, TILE_PATH, _placed(DROP_PATH, GLYPH_SCALE, GLYPH_Y))


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    written = (
        ("assets/idroid-logo.svg", logo_svg()),
        ("assets/idroid-boot.svg", boot_svg()),
        ("app/res/drawable/ic_launcher_foreground.xml", FOREGROUND),
        ("app/res/drawable/ic_launcher_monochrome.xml", MONOCHROME),
    )
    for rel, text in written:
        path = os.path.join(root, rel)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as f:
            f.write(text)
        print("wrote %s" % rel)


if __name__ == "__main__":
    main()
