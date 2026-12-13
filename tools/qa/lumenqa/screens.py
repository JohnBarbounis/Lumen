"""Walk every major screen from a known base and capture it (baselines or a regression run).

Base state (set it once by hand before the first run; every recipe returns to it):
  Lumen in front, Spotlight mode, source All, filter All games, the row's first card (Captures) focused.
`reset_base()` re-establishes the mode and the focus (B out, View if in Collection, hold Left to the first card) but
cannot see the source or filter: recipes undo their own L1/R1/L2/R2.

Recipe steps are physical_burst items ('R'/'L'/'U'/'D' = hat D-pad, 'A', 'B', 'X', 'Y', 'START', 'SELECT', 'L1'...,
'hold:START:0.8', 'wait:1.5'). Never A on a game tile; never A in the Start menu except on a named item.
Private data (account names) is blacked out in saved baselines by REDACT boxes (960x540 coordinates).
"""
from __future__ import annotations

import json
import time
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

from . import media, visual
from .device import LUMEN_PKG, Device

REFS = Path(__file__).resolve().parent.parent / "refs"

# The row's cards (Steam signed in): Captures, Activity, Achievements, Surprise me, News, Store, Collection, then games.
# Without a Steam sign-in there is no Achievements card: set LUMEN_QA_NO_ACHIEVEMENTS=1.
import os as _os
CARDS = ["captures", "activity"] + ([] if _os.environ.get("LUMEN_QA_NO_ACHIEVEMENTS") else ["achievements"]) +     ["surprise", "news", "store", "collection"]
G = ["R"] * len(CARDS)  # from the first card to the first game


def to_card(name: str) -> list[str]:
    return ["R"] * CARDS.index(name)

# name: (steps to reach, settle seconds, steps to undo)
RECIPES: dict[str, tuple[list[str], float, list[str]]] = {
    # Spotlight row
    **{f"home-spotlight-{c}-card": (to_card(c), 1.5, []) for c in CARDS},
    "home-spotlight-game": (G, 1.0, []),
    "home-spotlight-pills": (G + ["D"], 1.2, []),
    "home-spotlight-screenshots": (G + ["D", "D"], 1.5, []),
    "viewer": (G + ["D", "D", "A"], 2.5, ["B"]),
    # Spotlight filters (L2/R2 from the first game; R2 x5 is a full cycle)
    "home-spotlight-filter-favourites": (G + ["R2"], 1.5, ["L2"]),
    "home-spotlight-filter-not-played": (G + ["R2", "wait:0.6", "R2"], 1.5, ["L2", "wait:0.6", "L2"]),
    "home-spotlight-filter-installed": (G + ["L2", "wait:0.6", "L2"], 1.5, ["R2", "wait:0.6", "R2"]),
    "home-spotlight-filter-recent": (G + ["L2"], 1.5, ["R2"]),
    # sources (L1/R1)
    "home-spotlight-source-android": (G + ["R1"], 1.5, ["L1"]),
    "home-spotlight-source-moonlight": (G + ["R1", "wait:0.6", "R1"], 1.5, ["L1", "wait:0.6", "L1"]),
    "home-spotlight-source-emulators": (G + ["R1", "wait:0.6", "R1", "wait:0.6", "R1"], 1.5, ["L1", "wait:0.6", "L1", "wait:0.6", "L1"]),
    "home-spotlight-source-droiddeck": (G + ["L1"], 1.5, ["R1"]),
    "home-spotlight-source-gamenative": (G + ["L1", "wait:0.6", "L1"], 1.5, ["R1", "wait:0.6", "R1"]),
    # Collection
    "home-collection": (G + ["SELECT"], 1.8, ["SELECT"]),
    "home-collection-filter-favourites": (G + ["SELECT", "wait:1.2", "R2"], 1.5, ["L2", "wait:0.6", "SELECT"]),
    "home-collection-filter-not-played": (G + ["SELECT", "wait:1.2", "R2", "wait:0.6", "R2"], 1.5, ["L2", "wait:0.6", "L2", "wait:0.6", "SELECT"]),
    "home-collection-filter-installed": (G + ["SELECT", "wait:1.2", "L2", "wait:0.6", "L2"], 1.5, ["R2", "wait:0.6", "R2", "wait:0.6", "SELECT"]),
    "home-collection-filter-recent": (G + ["SELECT", "wait:1.2", "L2"], 1.5, ["R2", "wait:0.6", "SELECT"]),
    # game pages
    "details": (G + ["X"], 2.5, ["B"]),
    "details-lower": (G + ["X", "wait:2.0", "D", "wait:0.5", "D"], 1.5, ["B"]),
    "game-options": (G + ["Y"], 2.0, ["B"]),
    # menus and pages
    "start-menu": (["START"], 1.5, ["B"]),
    "search": (["hold:SELECT:0.8"], 2.0, ["B"]),
    **{page: (to_card(page) + ["A"], 3.0, ["B"]) for page in ("captures", "activity", "achievements", "surprise", "news", "store")
       if page in CARDS},
    # Start menu items (D-6: it opens on Search): profile, edit profile, Apps, [Search], Settings, Sound
    "apps": (["START", "wait:1.0", "L", "A"], 2.5, ["B"]),
    "profile-edit": (["START", "wait:1.0", "L", "L", "A"], 2.5, ["B"]),
    "profiles": (["START", "wait:1.0", "L", "L", "L", "A"], 2.5, ["B"]),
    # Settings (Start held reopens the last section; 'section:N' walks Down to section N, read from the highlight)
    "settings-search": (["hold:START:0.8", "wait:1.5", "section:0"], 1.2, ["B"]),
    "settings-changed": (["hold:START:0.8", "wait:1.5", "section:1"], 1.2, ["B"]),
    "settings-startup": (["hold:START:0.8", "wait:1.5", "section:2"], 1.2, ["B"]),
    "settings-spotlight": (["hold:START:0.8", "wait:1.5", "section:3"], 1.2, ["B"]),
    "settings-notifications": (["hold:START:0.8", "wait:1.5", "section:4"], 1.2, ["B"]),
    "settings-sound": (["hold:START:0.8", "wait:1.5", "section:5"], 1.2, ["B"]),
    "settings-look": (["hold:START:0.8", "wait:1.5", "section:6"], 1.2, ["B"]),
    "settings-games": (["hold:START:0.8", "wait:1.5", "section:7"], 1.2, ["B"]),
    "settings-advanced": (["hold:START:0.8", "wait:1.5", "section:8"], 1.2, ["B"]),
}

# Black boxes over private data before a capture is saved (960x540): the Steam account name in Settings > Games.
REDACT = {"settings-games": [[728, 104, 885, 146]]}

# Settings' left column: the highlight's top edge (960x540) for Search, Changed, Start-up, Spotlight, Notifications,
# Sound & music, Look, Games, Advanced. Down wraps from Advanced to Search.
SETTINGS_ROWS = [98, 136, 186, 224, 263, 302, 340, 379, 417]


def settings_section(dev: Device) -> int | None:
    # the focused group is an accent-filled pill (orange by default): strong red, little blue
    rgb = np.asarray(media.grab(dev).resize((960, 540)).convert("RGB"), dtype=np.float32)[:, 60:200]
    a = (rgb[:, :, 0] - rgb[:, :, 2]).mean(axis=1)
    ys = np.where(a > 90)[0]
    if not len(ys):
        return None
    top = int(ys.min())
    return int(np.argmin([abs(top - y) for y in SETTINGS_ROWS]))


def go_section(dev: Device, target: int):
    cur = settings_section(dev)
    if cur is None:
        # Settings reopen where they were left, possibly with the focus in the rows: Left goes back to the groups
        run_steps(dev, ["L"], gap=0.4)
        time.sleep(0.8)
        cur = settings_section(dev)
    if cur is None:
        raise RuntimeError("Settings highlight not found")
    n = (target - cur) % len(SETTINGS_ROWS)
    if n:
        dev.physical_burst(["H:DOWN"] * n, gap=0.35)


def _items(steps):
    out = []
    for s in steps:
        if s in ("R", "L", "U", "D"):
            out.append("H:" + {"R": "RIGHT", "L": "LEFT", "U": "UP", "D": "DOWN"}[s])
        elif s.startswith("wait:"):
            out.append("sleep:" + s[5:])
        else:
            out.append(s)
    return out


def run_steps(dev: Device, steps, gap: float = 0.35):
    chunk = []
    for s in steps:
        if s.startswith("section:"):
            if chunk:
                dev.physical_burst(_items(chunk), gap=gap)
                chunk = []
            time.sleep(0.5)
            go_section(dev, int(s.split(":")[1]))
        elif s.startswith("hold:"):
            if chunk:
                dev.physical_burst(_items(chunk), gap=gap)
                chunk = []
            _, key, sec = s.split(":")
            dev.hold(key, float(sec))
        else:
            chunk.append(s)
    if chunk:
        dev.physical_burst(_items(chunk), gap=gap)


def _text_mask(img: Image.Image) -> np.ndarray:
    a = np.asarray(img.convert("L"), dtype=np.float32)
    return a > 120  # hint labels are light (ink ~70 %) on any background behind the dark hint bar


def home_mode(dev: Device, tries: int = 3) -> str | None:
    for _ in range(tries):
        m = _home_mode_once(dev)
        if m:
            return m
        time.sleep(0.5)
    return None


def _home_mode_once(dev: Device) -> str | None:
    """'spotlight' or 'collection' from the hint bar's first label ("Collection" in Spotlight, "Spotlight" in
    Collection), poked awake with Up first (the hints hide when idle). Text masks compared with a small shift search
    (IoU), so the background behind the hint bar does not matter. None when neither label is found."""
    dev.physical_burst(["H:UP"])
    time.sleep(1.2)
    cur = _text_mask(media.grab(dev).resize((960, 540)).crop((52, 482, 144, 528)))
    scores = {}
    for mode in ("spotlight", "collection"):
        ref = _text_mask(Image.open(REFS / f"hint_{mode}_mode.png"))
        best = 0.0
        for dy in range(0, cur.shape[0] - ref.shape[0] + 1):
            for dx in range(0, cur.shape[1] - ref.shape[1] + 1):
                win = cur[dy:dy + ref.shape[0], dx:dx + ref.shape[1]]
                union = float((win | ref).sum())
                if union:
                    best = max(best, float((win & ref).sum()) / union)
        scores[mode] = best
    mode = max(scores, key=scores.get)
    return mode if scores[mode] >= 0.35 and scores[mode] - min(scores.values()) >= 0.12 else None


def reset_base(dev: Device):
    dev.ensure_lumen()
    run_steps(dev, ["B", "B", "B"], gap=0.4)
    time.sleep(0.6)
    mode = home_mode(dev)
    # View twice rebuilds the row (gets out of the stuck focus-on-strip state); a third press if in Collection
    run_steps(dev, ["SELECT", "wait:1.3", "SELECT"] + (["wait:1.3", "SELECT"] if mode == "collection" else []))
    time.sleep(1.5)
    dev.hold("LEFT", 3.5)
    time.sleep(1.0)
    after = home_mode(dev)
    if after != "spotlight":
        raise RuntimeError(f"base state not reached (mode={after}); stopping before any A press")
    return mode


def redact(img: Image.Image, name: str) -> Image.Image:
    boxes = REDACT.get(name)
    if not boxes:
        return img
    img = img.resize((960, 540)) if img.size != (960, 540) else img.copy()
    d = ImageDraw.Draw(img)
    for b in boxes:
        d.rectangle(b, fill="black")
    return img


def capture(dev: Device, dest: str, only: list[str] | None = None, baseline: bool = False) -> int:
    dest_dir = Path(dest)
    dest_dir.mkdir(parents=True, exist_ok=True)
    names = [n for n in RECIPES if not only or n in only]
    log = []
    for name in names:
        steps, settle, undo = RECIPES[name]
        mode = reset_base(dev)
        run_steps(dev, steps)
        time.sleep(settle)
        img = redact(media.grab(dev).resize((960, 540)), name)
        if baseline:
            p = visual.save_baseline(img, name)
        else:
            p = dest_dir / f"{name}.jpg"
            img.save(p, quality=85)
        top = dev.top_package()
        if top != LUMEN_PKG:
            (dest_dir / "screens.json").write_text(json.dumps(log, indent=1))
            raise RuntimeError(f"{name}: {top} is in front, not Lumen; stopping (check whether a game was launched)")
        log.append({"screen": name, "file": str(p), "top": top, "mode_before": mode})
        print(f"{name:<36} -> {p}  (top={top})", flush=True)
        if undo:
            run_steps(dev, undo)
            time.sleep(1.0)
    (dest_dir / "screens.json").write_text(json.dumps(log, indent=1))
    reset_base(dev)
    return 0
