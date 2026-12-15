"""Cuts the frameless in-app ForenSim mark out of the round badges.

Reads  art/logo/forensim_badge_{light,dark}.png  (detective on a disc)
Writes app/src/main/res/drawable-nodpi/forensim_mark_{light,dark}.png   (detective only, transparent)

Light mark: black ink whose opacity is the darkness of the badge. Dark mark: white ink whose
opacity is the brightness above the disc colour. Greys stay as see-through ink, so the mark sits
on any surface without a halo. Run from anywhere: python art/scripts/make_marks.py (Pillow, numpy)
"""
import pathlib

import numpy as np
from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parents[2]
BADGES = ROOT / "art/logo"
RES = ROOT / "app/src/main/res/drawable-nodpi"
MARGIN = 6


def cut(name: str, ink: int) -> tuple[np.ndarray, Image.Image]:
    img = np.asarray(Image.open(BADGES / f"forensim_badge_{name}.png").convert("RGBA")).astype(float)
    lum = img[..., :3] @ [0.299, 0.587, 0.114]
    h, w = lum.shape
    paper = lum[h // 2, 12]  # the empty disc, left of the detective
    alpha = np.clip((lum - paper) / (ink - paper), 0, 1)
    # Drop the disc itself: everything outside it, its edge, and faint noise.
    y, x = np.mgrid[:h, :w]
    alpha[np.hypot(x - w / 2 + 0.5, y - h / 2 + 0.5) > w / 2 - 8] = 0
    alpha = np.clip((alpha - 0.04) / 0.92, 0, 1)
    out = np.zeros((h, w, 4), np.uint8)
    out[..., :3] = ink
    out[..., 3] = np.round(alpha * 255)
    return alpha > 0.1, Image.fromarray(out, "RGBA")


def main():
    marks = {"light": cut("light", 0), "dark": cut("dark", 255)}
    # One square crop for both, so the mark keeps its place when the theme changes.
    solid = marks["light"][0] | marks["dark"][0]
    ys, xs = np.where(solid.any(1))[0], np.where(solid.any(0))[0]
    side = max(ys[-1] - ys[0], xs[-1] - xs[0]) + 1 + 2 * MARGIN
    left, top = (xs[0] + xs[-1] + 1 - side) // 2, (ys[0] + ys[-1] + 1 - side) // 2
    for name, (_, img) in marks.items():
        img.crop((left, top, left + side, top + side)).save(RES / f"forensim_mark_{name}.png", optimize=True)
    print(f"marks written, {side} px")


if __name__ == "__main__":
    main()
