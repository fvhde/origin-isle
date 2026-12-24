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
  app/src/main/res/drawable*/cat_room_*       the big card's room, its animations and button icons
  app/src/main/res/layout/island_cat_*.xml    one view per room animation (see ROOM below)
  app/src/main/java/com/originisle/android/cat/CatAnimations.kt
"""
import glob
import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FRAMES_DIR = os.path.join(ROOT, "app/src/main/res/drawable-nodpi")
ANIMS_DIR = os.path.join(ROOT, "app/src/main/res/drawable")
LAYOUT_DIR = os.path.join(ROOT, "app/src/main/res/layout")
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


def render(shot, palette, width=SLOT, height=SLOT, floor=FLOOR_ROW):
    px = [[None] * width for _ in range(height)]

    def put(x, y, c):
        if 0 <= x < width and 0 <= y < height:
            px[y][x] = c

    anchor, rows = SPRITES[shot.pose]
    d = 1 if shot.right else -1
    top = floor + 1 - len(rows) - shot.lift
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


# --- the room on the big card --------------------------------------------------------------------
# The big card's cat has a room to itself, ROOM_W x ROOM_H art pixels. The room (day or night, bowl
# full or empty) is one picture, a PNG pixel each, scaled up unfiltered; the cat, its yarn and what
# floats up are frames over it, drawn larger: once playing, they're smoothed whatever they ask for.
#
# vivo doesn't start an animation in an ImageView of a big card, but an indeterminate ProgressBar
# starts its own drawable. RemoteViews can't swap that drawable, so each animation has its own layout.

ROOM_W, ROOM_H, ROOM_FLOOR = 72, 27, 24
ROOM_SCALE = 4
HOME_X = 40   # the face's column where the cat sits; every animation starts and ends there
YARN_X = 57   # the yarn's left column at rest
BOWL_X = 5
EAT_X = 20

HEART = [".r.r.", "rrrrr", "rrrrr", ".rrr.", "..r.."]
FISH = ["......bbb....", "k...bbbbbbb..", "bk.bbbbbbbbb.", "bbbbbbbbbkbbb", "bbbbdbdbbbbbb", "bk.bbbbbbbbb.",
        "k...bbbbbbb..", "......bbb...."]
ICON_COLORS = {"r": "f0647c", "b": "7cc4f0", "d": "4f98c8", "k": "4f98c8"}


def rgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def render_room(night, full):
    wall, wall2, skirt, floor, plank = [rgb(c) for c in (
        ("2b2d45", "303350", "1f2034", "3d2f35", "33272d") if night else
        ("e9d5b7", "e2cba9", "c9a98a", "b98058", "a56f4a"))]
    px = [[wall2 if (x // 6) % 2 else wall for x in range(ROOM_W)] for _ in range(ROOM_H)]

    def box(x0, y0, x1, y1, c):
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                px[y][x] = rgb(c) if isinstance(c, str) else c

    box(0, 19, ROOM_W - 1, 19, skirt)
    box(0, 20, ROOM_W - 1, ROOM_H - 1, floor)
    for y, off in ((22, 0), (25, 9)):
        box(0, y, ROOM_W - 1, y, plank)
        for x in range(off, ROOM_W, 18):
            px[y - 1][x] = plank
    # The window, and what's outside.
    box(24, 2, 41, 14, "5b4a5e" if night else "fff8ea")
    box(25, 3, 40, 13, "141a3a" if night else "9fd8f5")
    if night:
        box(35, 4, 38, 7, "f6e9b0")
        box(35, 4, 36, 5, "141a3a")
        for x, y in ((27, 5), (30, 9), (28, 11), (37, 11), (33, 4)):
            px[y][x] = rgb("dfe6ff")
    else:
        box(35, 4, 38, 7, "ffdc6b")
        box(27, 7, 31, 8, "ffffff")
        box(28, 6, 30, 6, "ffffff")
        box(25, 12, 40, 13, "8ccf86")
    box(32, 3, 32, 13, "5b4a5e" if night else "fff8ea")
    box(23, 15, 42, 15, "463a4a" if night else "f3e3c8")
    # A picture of a fish, and a plant.
    box(8, 5, 18, 12, "6d4c3d" if not night else "4a3640")
    box(9, 6, 17, 11, "fdf3df" if not night else "57506b")
    for x, y in ((11, 8), (11, 9), (12, 8), (13, 8), (14, 8), (12, 9), (13, 9), (14, 9), (15, 9), (10, 7), (10, 10), (13, 7), (13, 10)):
        px[y][x] = rgb("5fa8d3" if not night else "7f9cc4")
    leaf, leaf2 = ("5da55a", "458446") if not night else ("3c6b52", "2f5642")
    for x, y0, y1 in ((60, 6, 13), (62, 4, 13), (64, 5, 13), (66, 7, 13)):
        box(x, y0, x, y1, leaf)
        box(x + 1, y0 + 2, x + 1, y1, leaf2)
    box(60, 14, 67, 14, "d97b54" if not night else "8a5148")
    box(61, 15, 66, 18, "c4663f" if not night else "74423c")
    # The rug under the cat, and its bowl.
    box(26, 24, 54, 26, "d98c8c" if not night else "6e4a63")
    box(28, 25, 52, 25, "f0b9a8" if not night else "8b6179")
    if full:
        box(BOWL_X + 2, 21, BOWL_X + 7, 21, "e2703a")
        box(BOWL_X + 3, 20, BOWL_X + 6, 20, "f4a259")
    box(BOWL_X, 22, BOWL_X + 9, 22, "8fd0ee" if not night else "6590b5")
    box(BOWL_X + 1, 23, BOWL_X + 8, 24, "5fa8d3" if not night else "47719a")
    return px


class RoomShot:
    """The cat, its yarn (left column, how far it's turned) and the hearts floating up (x, y, fade)."""

    def __init__(self, cat, yarn=YARN_X, turn=0, hearts=()):
        self.cat, self.yarn, self.turn, self.hearts = cat, yarn, turn % 4, tuple(hearts)

    def key(self):
        c = self.cat
        return (c.pose, c.x, c.right, c.blink, c.lift, c.z, self.yarn, self.turn, self.hearts)

    def render(self, palette):
        px = render(self.cat, palette, ROOM_W, ROOM_H, ROOM_FLOOR)

        def put(x, y, c):
            if 0 <= x < ROOM_W and 0 <= y < ROOM_H:
                px[y][x] = c

        color = {k: rgb(v) for k, v in YARN_COLORS.items()}
        ball = YARN
        for _ in range(self.turn):
            ball = ["".join(r[i] for r in reversed(ball)) for i in range(len(ball[0]))]
        for y, row in enumerate(ball):
            for x, c in enumerate(row):
                if c != ".":
                    put(self.yarn + x, ROOM_FLOOR + 1 - len(ball) + y, color[c])
        for hx, hy, fade in self.hearts:
            for y, row in enumerate(HEART):
                for x, c in enumerate(row):
                    if c != ".":
                        put(hx + x, hy + y, rgb(ICON_COLORS["r"]) + (fade,))
        return px


def at_home(pose="SIT0", **kw):
    return Shot(pose, HOME_X, True, **kw)


def walk(start, end, ms, step=2, **kw):
    d = 1 if end > start else -1
    return [(RoomShot(Shot("WALK0" if i % 2 == 0 else "WALK1", x, d > 0), **kw), ms)
            for i, x in enumerate(range(start + step * d, end + d, step * d))]


def floating(x, n, top=1):
    """Hearts rising off the head in turn, frame n."""
    out = []
    for i in range(2):
        up = (n + i * 5) % 10
        if n + i * 5 >= 5 * i and (i == 0 or n >= 5):
            y = 8 - up
            if y >= top - 3:
                out.append((x + (-3 if i else 3) + (up // 3) % 2, y, 255 - up * 20))
    return out


def room_idle():
    R = RoomShot
    left = Shot("SIT0", 24, False)
    left_tail = Shot("SIT1", 24, False)
    return [
        (R(at_home()), 1800), (R(at_home(blink=True)), 120), (R(at_home()), 900),
        (R(at_home("SIT1")), 140), (R(at_home()), 140), (R(at_home("SIT1")), 140), (R(at_home()), 1500),
        (R(at_home("PAW0")), 150), (R(at_home("PAW1")), 260), (R(at_home("PAW0")), 150), (R(at_home()), 1200),
        (R(Shot("STAND", HOME_X, False)), 220),
    ] + walk(HOME_X, 24, 120) + [
        (R(left), 1500), (R(Shot("SIT0", 24, False, blink=True)), 120), (R(left), 900),
        (R(left_tail), 140), (R(left), 140), (R(left_tail), 140), (R(left), 1600), (R(Shot("STAND", 24, True)), 220),
    ] + walk(24, HOME_X, 120)


def room_nap():
    return [(RoomShot(at_home("SLEEP0" if z < 5 else "SLEEP1", z=z % 5)), 350) for z in range(10)]


def room_eat():
    """Over to the bowl, a good meal, a heart, and back."""
    munch = []
    for i in range(12):
        munch.append((RoomShot(Shot("CROUCH0", EAT_X, False, blink=i % 2 == 1)), 190))
    full = [(RoomShot(Shot("SIT0", EAT_X, False, blink=True), hearts=[(EAT_X - 2, 5 - i, 255 - i * 35)]), 170) for i in range(6)]
    return [(RoomShot(Shot("STAND", HOME_X, False)), 120)] + walk(HOME_X, EAT_X, 85) + munch + full + \
        [(RoomShot(Shot("STAND", EAT_X, True)), 120)] + walk(EAT_X, HOME_X, 85) + [(RoomShot(at_home()), 400)]


def room_play():
    """Stalks the yarn, sends it across the room, chases it and brings it back."""
    out = [(RoomShot(at_home("CROUCH0" if i % 2 == 0 else "CROUCH1")), 130) for i in range(6)]
    out += [(RoomShot(Shot("JUMP", HOME_X + 4, True, lift=3)), 90), (RoomShot(Shot("JUMP", HOME_X + 9, True, lift=2)), 90)]
    out += [(RoomShot(Shot("PAW1", HOME_X + 10, True)), 180)]
    # Off it goes behind the cat, to the bowl's side of the room, the cat after it.
    yarn = list(range(YARN_X - 5, 17, -5))
    for i, y in enumerate(yarn):
        cat = max(HOME_X + 10 - i * 3, 34)
        out.append((RoomShot(Shot("WALK0" if i % 2 == 0 else "WALK1", cat, False), yarn=y, turn=i), 85))
    y = yarn[-1]
    out += [(RoomShot(Shot("CROUCH0" if i % 2 == 0 else "CROUCH1", 35, False), yarn=y), 120) for i in range(4)]
    out += [(RoomShot(Shot("JUMP", 33, False, lift=4), yarn=y), 110)]
    for i in range(3):
        out += [(RoomShot(Shot("PAW0", 35, False), yarn=y, turn=i), 120), (RoomShot(Shot("PAW1", 35, False), yarn=y, turn=i + 1), 150)]
    # A last swat rolls it home, and the cat trots after.
    back = list(range(y + 5, YARN_X, 5)) + [YARN_X]
    for i, by in enumerate(back):
        cat = min(35 + max(0, i - 2), HOME_X)
        out.append((RoomShot(Shot("STAND" if i < 2 else ("WALK0" if i % 2 == 0 else "WALK1"), cat, True), yarn=by, turn=-i), 95))
    return out + [(RoomShot(at_home(blink=True), hearts=[(HOME_X - 2, 3, 255)]), 500), (RoomShot(at_home()), 300)]


def room_pet():
    """Eyes shut, tail going, hearts."""
    return [(RoomShot(at_home("SIT1" if (n // 3) % 2 else "SIT0", blink=True), hearts=floating(HOME_X - 2, n)), 170)
            for n in range(24)] + [(RoomShot(at_home()), 300)]


ROOM_ANIMS = [("IDLE", room_idle, True), ("NAP", room_nap, True), ("EAT", room_eat, False),
              ("PLAY", room_play, False), ("PET", room_pet, False)]


def glyph(rows, colors, size=13):
    """A button's icon, centred in a square."""
    px = [[None] * size for _ in range(size)]
    top, left = (size - len(rows)) // 2, (size - len(rows[0])) // 2
    for y, row in enumerate(rows):
        for x, c in enumerate(row):
            if c != ".":
                px[top + y][left + x] = rgb(colors[c])
    return px


def bitmap_xml(name):
    return ('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by scripts/cat_frames.py. -->\n'
            '<bitmap xmlns:android="http://schemas.android.com/apk/res/android"\n'
            f'    android:filter="false"\n    android:src="@drawable/{name}" />\n')


def write_room():
    """Everything the big card needs. Returns the Kotlin table's rows and each animation's length."""
    def picture(name, grid):
        write_png(os.path.join(FRAMES_DIR, name + "_px.png"), grid, 1)
        with open(os.path.join(ANIMS_DIR, name + ".xml"), "w") as f:
            f.write(bitmap_xml(name + "_px"))

    for night in (False, True):
        for full in (False, True):
            picture(f"cat_room_{'night' if night else 'day'}_{'full' if full else 'empty'}", render_room(night, full))
    big_heart = [".rrr.rrr.", "rrrrrrrrr", "rrrrrrrrr", "rrrrrrrrr", ".rrrrrrr.", "..rrrrr..", "...rrr...", "....r...."]
    picture("cat_room_icon_feed", glyph(FISH, ICON_COLORS))
    picture("cat_room_icon_play", glyph(YARN, YARN_COLORS))
    picture("cat_room_icon_pet", glyph(big_heart, ICON_COLORS))

    table, durations = [], {}
    for key, _label, *colors in COATS:
        palette = dict(zip("kbswpE", [rgb(c) for c in colors]))
        seen = {}
        for name, build, loops in ROOM_ANIMS:
            items = []
            frames = build()
            for shot, ms in frames:
                k = shot.key()
                if k not in seen:
                    seen[k] = f"cat_room_{key}_{len(seen):03d}"
                    write_png(os.path.join(FRAMES_DIR, seen[k] + ".png"), shot.render(palette), ROOM_SCALE)
                items.append(f'    <item android:drawable="@drawable/{seen[k]}" android:duration="{ms}" />')
            durations[name] = sum(ms for _, ms in frames)
            anim = f"cat_room_{key}_{name.lower()}"
            with open(os.path.join(ANIMS_DIR, anim + ".xml"), "w") as f:
                f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by scripts/cat_frames.py. -->\n'
                        '<animation-list xmlns:android="http://schemas.android.com/apk/res/android"\n'
                        f'    android:oneshot="{"false" if loops else "true"}">\n' + "\n".join(items) + "\n</animation-list>\n")
            layout = f"island_cat_{key}_{name.lower()}"
            with open(os.path.join(LAYOUT_DIR, layout + ".xml"), "w") as f:
                f.write('<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by scripts/cat_frames.py. -->\n'
                        '<ProgressBar xmlns:android="http://schemas.android.com/apk/res/android"\n'
                        '    style="@android:style/Widget.ProgressBar"\n'
                        '    android:layout_width="match_parent"\n    android:layout_height="match_parent"\n'
                        '    android:importantForAccessibility="no"\n'
                        '    android:indeterminate="true"\n'
                        f'    android:indeterminateDrawable="@drawable/{anim}"\n'
                        '    android:indeterminateOnly="true"\n'
                        '    android:maxWidth="2000dp"\n    android:maxHeight="2000dp" />\n')
            table.append(f"R.layout.{layout}")
    return table, durations


# --- output --------------------------------------------------------------------------------------

def write_png(path, grid, scale=SCALE):
    width = (len(grid[0]) if grid else SLOT) * scale
    height = (len(grid) if grid else SLOT) * scale
    raw = bytearray()
    for y in range(height):
        raw.append(0)
        for x in range(width):
            c = grid[y // scale][x // scale] if grid else None
            raw += bytes(c if c and len(c) == 4 else (c + (255,) if c else (0, 0, 0, 0)))

    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(bytes(raw), 9)) + chunk(b"IEND", b""))


def main():
    for f in glob.glob(os.path.join(FRAMES_DIR, "cat_*.png")) + \
            glob.glob(os.path.join(ANIMS_DIR, "cat_anim_*.xml")) + glob.glob(os.path.join(ANIMS_DIR, "cat_room_*.xml")) + \
            glob.glob(os.path.join(LAYOUT_DIR, "island_cat_*.xml")):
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

    room_table, room_ms = write_room()
    coats = ",\n".join(f'    {key.upper()}("{key}", "{label}")' for key, label, *_ in COATS)
    anims = ",\n".join(f"    {name}({'true' if loops else 'false'}, {durations[name]}L)" for name, _, loops in ANIMS)
    rows = ",\n".join(f"        {t}" for t in table)
    room_anims = ",\n".join(f"    {name}({'true' if loops else 'false'}, {room_ms[name]}L)" for name, _, loops in ROOM_ANIMS)
    room_rows = ",\n".join(f"        {t}" for t in room_table)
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

/** What it's doing in its room on the big card. A one-shot ends where [IDLE] starts. */
enum class RoomAnim(val loops: Boolean, val ms: Long) {{
{room_anims};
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

    /** The layout that plays [anim] in [coat], to put in the big card's room. */
    fun room(coat: CatCoat, anim: RoomAnim): Int = ROOM[coat.ordinal * RoomAnim.entries.size + anim.ordinal]

    private val ROOM = intArrayOf(
{room_rows},
    )
}}
''')
    frames = len(glob.glob(os.path.join(FRAMES_DIR, "cat_*.png")))
    print(f"{frames} frames, {len(table)} animations, durations {durations}")


if __name__ == "__main__":
    main()
