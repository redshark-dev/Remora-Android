"""Draws the launcher icon. From the root of the repo: nix develop .#icon -c python3 design/icon.py"""

import numpy as np
import shapely
from PIL import Image
from shapely import Polygon
from shapely.affinity import scale, translate

RES = "app/src/main/res"
PX, DP = 864, 108  # drawn at twice the size of xxxhdpi
RADIUS, LOWER = 30, 2  # dp from the middle; together below 33, where launchers may cut
TOP, BOTTOM = 252, 158
BEVEL = 0.65
LIGHT = -0.5, -0.86

x, y = np.meshgrid(*[(np.arange(PX) + 0.5) * DP / PX] * 2)
points = shapely.points(x, y)


def smooth(t):
    t = np.clip(t, 0, 1)
    return t * t * (3 - 2 * t)


def curve(a, b, c, d):
    t = np.linspace(0, 1, 60)[:, None]
    a, b, c, d = map(np.array, (a, b, c, d))
    return [*((1 - t) ** 3 * a + 3 * (1 - t) ** 2 * t * b + 3 * (1 - t) * t * t * c + t**3 * d)]


def rounded(shape, r):
    return shape.buffer(-r, quad_segs=32).buffer(r, quad_segs=32)


def shapes():
    """The shark and its remora: the same fin twice, the big one with a play sign cut out."""
    front = curve((40, 430), (104, 262), (214, 88), (452, 56))
    back = curve((452, 56), (358, 148), (336, 280), (400, 430))
    fin = Polygon(front + back[1:])
    a = np.radians([0, 120, 240])
    play = rounded(Polygon(np.c_[226 + 79 * np.cos(a), 303 + 79 * np.sin(a)]), 9)
    big = rounded(fin, 8) - play
    small = rounded(translate(scale(fin, 0.54, 0.54, origin=(400, 430)), 108), 7)
    circle = shapely.minimum_bounding_circle(big | small)
    k = RADIUS / shapely.minimum_bounding_radius(big | small)
    c = circle.centroid
    return [translate(scale(s, k, k, origin=c), DP / 2 - c.x, DP / 2 - c.y + LOWER) for s in (big, small)]


def blur(a, dp):
    s = dp * PX / DP
    r = int(3 * s) + 1
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / s) ** 2)
    for axis in 0, 1:
        a = np.apply_along_axis(lambda v: np.convolve(np.pad(v, r, "edge"), k / k.sum(), "valid"), axis, a)
    return a


def depth(shape):
    """Distance to the edge in dp, positive inside, cut off where the surface is flat."""
    limit = 2
    near = shapely.contains_xy(shape.boundary.buffer(limit), x, y)
    out = np.where(shapely.contains_xy(shape, x, y), limit, -limit).astype(float)
    edge = shape.boundary
    shapely.prepare(edge)
    out[near] = np.sign(out[near]) * shapely.distance(edge, points[near])
    return out


def cover(d):
    return np.clip(d * PX / DP + 0.5, 0, 1)


def surface(shape, whole):
    """1 gradient on a flat face; the bevel is lit by the direction its edge faces."""
    d = depth(shape)
    down = 0.75 * along(shape.bounds) + 0.25 * along(whole)
    face = TOP + (BOTTOM - TOP) * smooth(down * 0.92 + 0.04)
    dy, dx = np.gradient(blur(d, 0.12), DP / PX)
    facing = -(dx * LIGHT[0] + dy * LIGHT[1])
    lit = np.where(facing > 0, face + (255 - face) * facing, face * (1 + 0.16 * facing))
    slope = 1 - smooth((d - BEVEL * 0.62) / (BEVEL * 0.38))
    v = face + (lit - face) * slope
    v += (255 - v) * 0.3 * np.exp(-(((d - BEVEL) / 0.155) ** 2)) * np.clip(0.4 + facing, 0, 1)
    return v, cover(d)


def along(b):
    return (y - b[1]) / (b[3] - b[1]) * 0.93 + (x - b[0]) / (b[2] - b[0]) * 0.07


def foreground(big, small):
    whole = (big | small).bounds
    back, a = surface(big, whole)
    front, b = surface(small, whole)
    back *= 1 - 0.5 * blur(cover(depth(translate(small, -0.56, 0.28))), 1.7)
    alpha = a * (1 - b) + b
    grey = (back * a * (1 - b) + front * b) / np.maximum(alpha, 1e-6)
    grey, alpha = np.where(alpha > 0, grey, 0).clip(0, 255), alpha * 255
    half = lambda v: v.reshape(PX // 2, 2, PX // 2, 2).mean((1, 3))
    a = half(alpha)
    g = half(grey * alpha) / np.maximum(a, 1e-6)
    return Image.fromarray(np.dstack([g, g, g, a]).round().astype("uint8"))


def monochrome(big, small):
    path = ""
    big = rounded(big - small.buffer(1.85, quad_segs=32), 1)
    for s in big, small:
        s = s.simplify(0.015)
        for ring in s.exterior, *s.interiors:
            path += "M" + "L".join(f"{px:.2f},{py:.2f}" for px, py in ring.coords[:-1]) + "Z"
    return f"""<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{DP}dp"
    android:height="{DP}dp"
    android:viewportWidth="{DP}"
    android:viewportHeight="{DP}">
    <path
        android:fillColor="#fff"
        android:fillType="evenOdd"
        android:pathData="{path}" />
</vector>
"""


fins = shapes()
foreground(*fins).save(f"{RES}/drawable-xxxhdpi/ic_launcher_foreground.webp", lossless=True, method=6)
with open(f"{RES}/drawable/ic_launcher_monochrome.xml", "w") as f:
    f.write(monochrome(*fins))
