#!/usr/bin/env python3
"""
Draws the island cat: every frame as a PNG, every animation as an <animation-list>, and the Kotlin
table the app picks them from. Change the cat here, then run it from the repo root:

    python3 scripts/cat_frames.py

Why prebuilt animations: vivo's island plays an AnimationDrawable icon by itself, smoothly, but
every time a card's icon changes it fades and shrinks it out and back in. So the card only changes
when the cat changes what it's doing, and the frames in between live in the APK.

Writes (and replaces):
  app/src/main/res/drawable-nodpi/cat_*.png   frames, 24x24 art pixels scaled 3x without smoothing
  app/src/main/res/drawable/cat_anim_*.xml    one animation per coat, side and activity, and the yarn
  app/src/main/java/com/originisle/android/cat/CatAnimations.kt
"""
import glob
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRAMES_DIR = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
ANIMS_DIR = os.path.join(ROOT, "app/src/main/res/drawable")
KOTLIN = os.path.join(ROOT, "app/src/main/java/com/originisle/android/cat/CatAnimations.kt")

# The island's icon slots are square and vivo stretches whatever it gets to fill them, so every
# frame is the same square, paws on the same floor row: otherwise a wide pose would shrink the cat.
SLOT = 24
FLOOR_ROW = 21  # two rows above the bottom: the slot's rounded corners would clip the tail
SCALE = 3

# Pixels: . none, k outline, b fur, s stripes, w muzzle/chest/socks, p ears and nose, e/E the top
# and bottom of an eye (a blink drops the top one). All face right; the anchor is the column under
# the middle of the face, which is where a frame places the cat.
SPRITES = {
    "STAND": (12, [
        ".kk......k.....k.",
        "kbbk....kpk...kpk",
        "kbk.....kbbkkkbbk",
        "kbk.....kbsbsbsbk",
        "kbk.....kbebbbebk",
        ".kbkkkkkkbEbpbEbk",
        "..kbbbbbbkbwwwbk.",
        "..kbsbbsbbkkkkk..",
        "..kbsbbsbbbbbk...",
        "..kbbbkkkkbbbk...",
        "..kwkwk..kwkwk...",
        "...k.k....k.k....",
    ]),
    "WALK0": (12, [
        ".kk......k.....k.",
        "kbbk....kpk...kpk",
        "kbk.....kbbkkkbbk",
        "kbk.....kbsbsbsbk",
        "kbk.....kbebbbebk",
        ".kbkkkkkkbEbpbEbk",
        "..kbbbbbbkbwwwbk.",
        "..kbsbbsbbkkkkk..",
        "..kbsbbsbbbbbk...",
        "..kbkkbkkbkkbk...",
        ".kwk.kwkkwk.kwk..",
        "..k...k..k...k...",
    ]),
    "WALK1": (12, [
        ".........k.....k.",
        "kk......kpk...kpk",
        "kbk.....kbbkkkbbk",
        "kbk.....kbsbsbsbk",
        "kbk.....kbebbbebk",
        ".kbkkkkkkbEbpbEbk",
        "..kbbbbbbkbwwwbk.",
        "..kbsbbsbbkkkkk..",
        "..kkbbkkkkbbkk...",
        "...kwwk..kwwk....",
        "....kk....kk.....",
    ]),
    "SIT0": (14, [
        "...........k.....k.",
        "..........kpk...kpk",
        "..........kbbkkkbbk",
        "..........kbsbsbsbk",
        "..........kbebbbebk",
        "..........kbEbpbEbk",
        ".........kkkbwwwbkk",
        "........kbbbkkkkkbk",
        ".......kbbbbbbwwwbk",
        ".......kbsbbbbwwwbk",
        "kk....kbbsbbbbbwwbk",
        "kbk...kbsbbbbbkbkbk",
        "kbk...kbsbbbbbkbkbk",
        ".kbkkkkbbbbbbbkbkbk",
        "..kbbbkbbbbbbbkwkwk",
        "...kkkkkkkkkkk.k.k.",
    ]),
    "SIT1": (14, [
        "...........k.....k.",
        "..........kpk...kpk",
        "..........kbbkkkbbk",
        "..........kbsbsbsbk",
        "..........kbebbbebk",
        "..........kbEbpbEbk",
        ".........kkkbwwwbkk",
        "........kbbbkkkkkbk",
        ".......kbbbbbbwwwbk",
        ".......kbsbbbbwwwbk",
        "......kbbsbbbbbwwbk",
        "kkk...kbsbbbbbkbkbk",
        "kbbk..kbsbbbbbkbkbk",
        ".kbbkkkbbbbbbbkbkbk",
        "..kbbbkbbbbbbbkwkwk",
        "...kkkkkkkkkkk.k.k.",
    ]),
    "PAW0": (14, [
        "...........k.....k...",
        "..........kpk...kpk..",
        "..........kbbkkkbbk..",
        "..........kbsbsbsbk..",
        "..........kbebbbebk..",
        "..........kbEbpbEbk..",
        "...........kbwwwbk...",
        ".........kkkkkkkkbk..",
        "........kbbbbbwwwbk..",
        ".......kbbbbbbwwwbk..",
        ".......kbsbbbbwwwbkk.",
        "kk....kbbsbbbbbwwbbwk",
        "kbk...kbsbbbbbkbkkkk.",
        "kbk...kbsbbbbbkbk....",
        ".kbkkkkbbbbbbbkbk....",
        "..kbbbkbbbbbbbkwk....",
        "...kkkkkkkkkkk.k.....",
    ]),
    "PAW1": (14, [
        "...........k.....k.....",
        "..........kpk...kpk....",
        "..........kbbkkkbbk....",
        "..........kbsbsbsbk....",
        "..........kbebbbebk....",
        "..........kbEbpbEbk....",
        "...........kbwwwbk.....",
        ".........kkkkkkkkbk....",
        "........kbbbbbwwwbkkkk.",
        ".......kbbbbbbwwwbbbbwk",
        ".......kbsbbbbwwwbkkkk.",
        "......kbbsbbbbbwwbk....",
        "kkk...kbsbbbbbkbkk.....",
        "kbbk..kbsbbbbbkbk......",
        ".kbbkkkbbbbbbbkbk......",
        "..kbbbkbbbbbbbkwk......",
        "...kkkkkkkkkkk.k.......",
    ]),
    "CROUCH0": (16, [
        ".............k.....k.",
        "............kpk...kpk",
        "............kbbkkkbbk",
        "............kbsbsbsbk",
        "kkkk...kkkk.kbebbbebk",
        "bbbk.kkbbbbkkbEbpbEbk",
        "kkk.kbbsbbsbbkbwwwbk.",
        "....kbbsbbsbbbkkkkk..",
        "....kbbbbbbbbbbbbk...",
        ".....kwkkkkkkkkwwk...",
    ]),
    "CROUCH1": (16, [
        ".............k.....k.",
        "............kpk...kpk",
        "............kbbkkkbbk",
        "............kbsbsbsbk",
        "k.....kkkk..kbebbbebk",
        "bkkk.kbbbbkkkbEbpbEbk",
        "kbbkkbbsbbsbbkbwwwbk.",
        ".kk.kbbsbbsbbbkkkkk..",
        "....kbbbbbbbbbbbbk...",
        ".....kwkkkkkkkkwwk...",
    ]),
    "JUMP": (16, [
        ".............k.....k.",
        "............kpk...kpk",
        "............kbbkkkbbk",
        "............kbsbsbsbk",
        "kk..........kbebbbebk",
        "kbkk..kkkkkkkbEbpbEbk",
        ".kbbkkbbbbbbbkbwwwbk.",
        "..kkbbbsbbsbbbkkkkkk.",
        "...kbbbsbbsbbbbbbbwwk",
        "..kwbkkbbbbbbbbbkkkk.",
        "..kk..kkkkkkkkk......",
    ]),
    "SLEEP0": (12, [
        ".........k.....k.",
        "....kkkkkpk...kpk",
        "..kkbbbbkbbkkkbbk",
        ".kbbsbbskbsbsbsbk",
        "kbbbsbbskbbbbbbbk",
        "kbbbbbbbkbkkpkkbk",
        "kbkkkkkkkkkkkkkk.",
        "kkbbbbbbbbbbbbbbk",
        ".kkkkkkkkkkkkkkk.",
    ]),
    "SLEEP1": (12, [
        ".........k.....k.",
        "........kpk...kpk",
        "...kkkkkkbbkkkbbk",
        ".kkbsbbskbsbsbsbk",
        "kbbbsbbskbbbbbbbk",
        "kbbbbbbbkbkkpkkbk",
        "kbkkkkkkkkkkkkkk.",
        "kkbbbbbbbbbbbbbbk",
        ".kkkkkkkkkkkkkkk.",
    ]),
}

COATS = [  # key, label, outline, fur, stripes, muzzle, pink, eyes. The first is the default.
    ("gray", "Gray", "2b2724", "a7a19a", "6e6862", "f2efea", "d9928f", "2b2724"),
    ("ginger", "Ginger", "3b2216", "f39a4b", "d06b2c", "fff1dc", "f59aa3", "2a1a10"),
    # Yellow eyes and a grey muzzle carry a black cat on the island's black.
    ("black", "Black", "0e0e12", "3a3a44", "2e2e37", "5a5a66", "e58c9c", "f5d547"),
    ("white", "White", "4a3b33", "fff6ea", "ead9c4", "ffffff", "f7a8b0", "2a2320"),
]

# The cat's yarn ball, in the left slot while the cat's round the other side (vivo draws a border
# round that slot's icon even when it's empty). Same in every coat.
YARN = [
    "...kkkkk...",
    "..krrrddk..",
    ".krhrrrrdk.",
    "krhrdddrrdk",
    "kddrrrrddrk",
    "krrrrrrrrdk",
    "krdddrrrrrk",
    "krrrrddddrk",
    ".kdrrrrrrk.",
    "..krdddrk..",
    "...kkkkk...",
]
YARN_COLORS = {"k": "3b1f2b", "r": "d9566e", "d": "a63a52", "h": "f6a9b6"}
# The loose end trailing along the floor, from the ball's bottom left: (x, rows up), two ways it lies.
THREAD = {
    "a": [(2, 0), (1, 0), (0, 1), (-1, 1), (-2, 0), (-3, 0), (-4, 1), (-5, 1)],
    "b": [(2, 0), (1, 0), (0, 0), (-1, 1), (-2, 1), (-3, 1), (-4, 0), (-5, 0)],
}
YARN_LEFT = 8

Z = ["wwww", "..w.", ".w..", "wwww"]
ALERT = ["w", "w", "w", ".", "w"]
WHITE = (255, 255, 255)


# --- sides ---------------------------------------------------------------------------------------

class Side:
    def __init__(self, name, toward, home, edge):
        self.name = name
        self.toward = toward  # which way the camera is: +1 right, -1 left
        self.home = home      # the face's column at rest, near the camera edge
        self.edge = edge      # the column a cat coming past the camera shows up at

LEFT = Side("left", 1, 15, SLOT - 1)
RIGHT = Side("right", -1, SLOT - 1 - 15, 0)
SIDES = [LEFT, RIGHT]


class Shot:
    """One frame: a pose at face column x, facing right or left, and what's drawn over it."""

    def __init__(self, pose, x, right, blink=False, lift=0, z=-1, mark=None):
        self.pose, self.x, self.right, self.blink, self.lift, self.z, self.mark = pose, x, right, blink, lift, z, mark

    def name(self, coat):
        x = f"m{-self.x}" if self.x < 0 else str(self.x)
        n = f"cat_{coat}_{self.pose.lower()}_{x}{'r' if self.right else 'l'}"
        if self.blink: n += "_blink"
        if self.lift: n += f"_up{self.lift}"
        if self.z >= 0: n += f"_z{self.z}"
        if self.mark: n += f"_{self.mark}"
        return n


EMPTY = None  # a frame with nothing in it: the cat is past the camera


def render(shot, palette):
    px = [[None] * SLOT for _ in range(SLOT)]

    def put(x, y, c):
        if 0 <= x < SLOT and 0 <= y < SLOT:
            px[y][x] = c

    anchor, rows = SPRITES[shot.pose]
    d = 1 if shot.right else -1
    top = FLOOR_ROW + 1 - len(rows) - shot.lift
    eye_top = next((i for i, r in enumerate(rows) if "e" in r), -1)
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c == ".":
                continue
            if shot.blink and c == "e" and y == eye_top:
                c = "b"
            put(shot.x + (x - anchor) * d, top + y, palette["E" if c == "e" else c])

    def ahead(offset, width):
        return shot.x + offset if d > 0 else shot.x - offset - width + 1

    def stamp(glyph, gx, gy, alpha=255):
        for y, row in enumerate(glyph):
            for x, c in enumerate(row):
                if c != ".":
                    put(gx + x, gy + y, WHITE + (alpha,))

    if shot.z >= 0:
        # Two z's drifting up and ahead off the sleeping head, fading as they go.
        for i in range(2):
            phase = (shot.z + i * 2) % 5
            stamp(Z, ahead(1 + phase, len(Z[0])), top - len(Z) - phase, 255 - phase * 40)
    if shot.mark == "alert":
        stamp(ALERT, ahead(4, 1), max(0, top - 2))
    return px


def render_yarn(thread, nudge=0):
    color = {k: tuple(int(v[i:i + 2], 16) for i in (0, 2, 4)) for k, v in YARN_COLORS.items()}
    px = [[None] * SLOT for _ in range(SLOT)]
    left = YARN_LEFT + nudge
    top = FLOOR_ROW + 1 - len(YARN)
    for y, row in enumerate(YARN):
        for x, c in enumerate(row):
            if c != ".":
                px[top + y][left + x] = color[c]
    for x, up in THREAD[thread]:
        if px[FLOOR_ROW - up][left + x] is None:
            px[FLOOR_ROW - up][left + x] = color["d"]
    return px


# The loose end twitches now and then, and once in a while the ball rocks.
YARN_ANIM = [("a", 0, 2500), ("b", 0, 150), ("a", 0, 150), ("b", 0, 150), ("a", 0, 2600),
             ("a", 1, 180), ("a", 0, 220), ("a", 1, 180), ("a", 0, 2000)]


# --- animations ----------------------------------------------------------------------------------
# Each is a list of (shot or EMPTY, ms) for one side. Loops repeat; one-shots stop on their last frame.

def sit(s, pose="SIT0", **kw):
    return Shot(pose, s.home, s.toward > 0, **kw)


def day(s):
    """Sitting by the camera: blinks, tail flicks, quick swats and a pounce at it."""
    t = s.toward
    return [
        (sit(s), 1600), (sit(s, blink=True), 120), (sit(s), 1000),
        (sit(s, "SIT1"), 120), (sit(s), 120), (sit(s, "SIT1"), 120), (sit(s), 900),
        (sit(s, "PAW0"), 140), (sit(s, "PAW1"), 200), (sit(s, "PAW0"), 140), (sit(s, "PAW1"), 200),
        (sit(s, "PAW0"), 140), (sit(s, "PAW1"), 260),
        (sit(s), 1000), (sit(s, blink=True), 120), (sit(s), 800),
    ] + wiggle(s, 6) + pounce(s) + [
        (sit(s), 1200), (sit(s, "SIT1"), 120), (sit(s), 1400),
    ]


def wiggle(s, n):
    """Crouched low, the back end wiggling."""
    return [(sit(s, "CROUCH0" if i % 2 == 0 else "CROUCH1"), 130) for i in range(n)]


def pounce(s):
    """A hop at the camera and a swipe on landing."""
    t, right = s.toward, s.toward > 0
    return [(Shot("JUMP", s.home + 1 * t, right, lift=2), 90), (Shot("JUMP", s.home + 3 * t, right, lift=3), 120),
            (Shot("JUMP", s.home + 2 * t, right, lift=1), 90), (sit(s, "PAW1"), 220)]


def nap(s):
    """Curled up asleep: z's drift off, a slow breath."""
    return [(Shot("SLEEP0" if z < 5 else "SLEEP1", s.home, s.toward > 0, z=z % 5), 350) for z in range(10)]


def watch(s):
    """The front camera's on: swatting and pouncing at it."""
    return [
        (sit(s), 400), (sit(s, "PAW0"), 130), (sit(s, "PAW1"), 180), (sit(s, "PAW0"), 130), (sit(s, "PAW1"), 180),
        (sit(s, "PAW0"), 130), (sit(s, "PAW1"), 180), (sit(s), 350),
    ] + wiggle(s, 4) + pounce(s) + [(sit(s, "PAW0"), 130), (sit(s, "PAW1"), 180), (sit(s), 500)]


def alert(s):
    """The camera just came on: '!', then straight at it."""
    return [(sit(s, mark="alert"), 300), (sit(s), 150), (sit(s, mark="alert"), 300), (sit(s), 150),
            (sit(s, mark="alert"), 450), (sit(s), 250)] + watch(s) + watch(s)


WALK_MS = 110


def leave(s):
    """Up and off toward the camera at a trot, a pixel a step, out of this slot."""
    t, right = s.toward, s.toward > 0
    frames = [(Shot("STAND", s.home, right), 200)]
    for k, x in enumerate(range(1, 13)):
        frames.append((Shot("WALK0" if k % 2 == 0 else "WALK1", s.home + x * t, right), WALK_MS))
    return frames + [(EMPTY, 100)]


def arrive(s):
    """In from the camera's side, still going the same way, round to face it, and settle in."""
    away = -s.toward
    right = away > 0
    frames = [(EMPTY, 100)]
    for k, x in enumerate(range(-3, 9)):
        frames.append((Shot("WALK1" if k % 2 == 0 else "WALK0", s.edge + x * away, right), WALK_MS))
    # Then a spell of sitting and playing in the same animation: changing it would flash.
    return frames + [(Shot("STAND", s.edge + 9 * away, right), 200), (sit(s), 300)] + day(s)


def leap(s):
    """The wiggle, and a leap at the camera, out of this slot."""
    t, right = s.toward, s.toward > 0
    return wiggle(s, 4) + [
        (Shot("JUMP", s.home + 3 * t, right, lift=2), 80), (Shot("JUMP", s.home + 6 * t, right, lift=4), 80),
        (Shot("JUMP", s.home + 9 * t, right, lift=6), 80), (EMPTY, 100)]


def land(s):
    """Over the camera and down on this side, round to face it, and settle in."""
    away = -s.toward
    right = away > 0
    return [(EMPTY, 100), (Shot("JUMP", s.edge + 1 * away, right, lift=6), 80),
            (Shot("JUMP", s.edge + 4 * away, right, lift=4), 80), (Shot("JUMP", s.edge + 7 * away, right, lift=2), 80),
            (Shot("CROUCH0", s.edge + 8 * away, right), 200), (Shot("STAND", s.edge + 9 * away, right), 180),
            (sit(s), 300)] + day(s)


ANIMS = [  # name, builder, loops
    ("DAY", day, True), ("NAP", nap, True), ("WATCH", watch, True), ("ALERT", alert, False),
    ("LEAVE", leave, False), ("ARRIVE", arrive, False), ("LEAP", leap, False), ("LAND", land, False),
]


# --- output --------------------------------------------------------------------------------------

def write_png(path, grid):
    size = SLOT * SCALE
    raw = bytearray()
    for y in range(size):
        raw.append(0)
        for x in range(size):
            c = grid[y // SCALE][x // SCALE] if grid else None
            raw += bytes(c if c and len(c) == 4 else (c + (255,) if c else (0, 0, 0, 0)))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))


def main():
    for f in glob.glob(os.path.join(FRAMES_DIR, "cat_*.png")) + glob.glob(os.path.join(ANIMS_DIR, "cat_anim_*.xml")):
        os.remove(f)
    os.makedirs(FRAMES_DIR, exist_ok=True)
    write_png(os.path.join(FRAMES_DIR, "cat_empty.png"), None)
    yarn_items = []
    for thread, nudge, ms in YARN_ANIM:
        name = f"cat_yarn_{thread}{'_rock' if nudge else ''}"
        path = os.path.join(FRAMES_DIR, name + ".png")
        if not os.path.exists(path):
            write_png(path, render_yarn(thread, nudge))
        yarn_items.append(f'    <item android:drawable="@drawable/{name}" android:duration="{ms}" />')
    with open(os.path.join(ANIMS_DIR, "cat_anim_yarn.xml"), "w") as f:
        f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                '<!-- Generated by scripts/cat_frames.py. -->\n'
                '<animation-list xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:oneshot="false">\n' + "\n".join(yarn_items) + "\n</animation-list>\n")

    durations = {}
    table = []
    for key, _label, *colors in COATS:
        palette = dict(zip("kbswpE", [tuple(int(c[i:i + 2], 16) for i in (0, 2, 4)) for c in colors]))
        for side in SIDES:
            for name, build, loops in ANIMS:
                frames = build(side)
                items = []
                for shot, ms in frames:
                    if shot is EMPTY:
                        drawable = "cat_empty"
                    else:
                        drawable = shot.name(key)
                        path = os.path.join(FRAMES_DIR, drawable + ".png")
                        if not os.path.exists(path):
                            write_png(path, render(shot, palette))
                    items.append(f'    <item android:drawable="@drawable/{drawable}" android:duration="{ms}" />')
                durations[name] = sum(ms for _, ms in frames)
                anim = f"cat_anim_{key}_{side.name}_{name.lower()}"
                with open(os.path.join(ANIMS_DIR, anim + ".xml"), "w") as f:
                    f.write('<?xml version="1.0" encoding="utf-8"?>\n'
                            '<!-- Generated by scripts/cat_frames.py. -->\n'
                            '<animation-list xmlns:android="http://schemas.android.com/apk/res/android"\n'
                            f'    android:oneshot="{"false" if loops else "true"}">\n'
                            + "\n".join(items) + "\n</animation-list>\n")
                table.append(f"R.drawable.{anim}")

    coats = ",\n".join(f'    {key.upper()}("{key}", "{label}")' for key, label, *_ in COATS)
    anims = ",\n".join(f"    {name}({'true' if loops else 'false'}, {durations[name]}L)" for name, _, loops in ANIMS)
    rows = ",\n".join(f"        {t}" for t in table)
    with open(KOTLIN, "w") as f:
        f.write(f'''// Generated by scripts/cat_frames.py: change the cat there and run it, not here.
package com.originisle.android.cat

import com.originisle.android.R

enum class CatCoat(val key: String, val label: String) {{
{coats};

    companion object {{
        fun from(key: String?): CatCoat = entries.firstOrNull {{ it.key == key }} ?: entries.first()
    }}
}}

/** What the cat can be doing. [loops] or plays once and stops on its last frame, [ms] long. */
enum class CatAnim(val loops: Boolean, val ms: Long) {{
{anims};
}}

object CatAnimations {{
    /** The yarn ball the cat leaves in the left slot while it's round the other side. */
    val YARN = R.drawable.cat_anim_yarn

    /** The animation-list drawable for [anim] on [side] in [coat]. */
    fun drawable(coat: CatCoat, side: Side, anim: CatAnim): Int =
        TABLE[(coat.ordinal * Side.entries.size + side.ordinal) * CatAnim.entries.size + anim.ordinal]

    private val TABLE = intArrayOf(
{rows},
    )
}}
''')
    frames = len(glob.glob(os.path.join(FRAMES_DIR, "cat_*.png")))
    print(f"{frames} frames, {len(table)} animations, durations {durations}")


if __name__ == "__main__":
    main()
