"""Visual regression: named baselines (960-wide JPEG in docs/qa/baselines/) and per-screen difference scores.

Scores (computed at 960x540 on luminance, after masking):
  mean_diff   mean absolute difference, 0..255
  changed_pct share of pixels that differ by more than 24 levels (a JPEG round trip stays well under 1 %)
  ssim        global structural similarity (1.0 = identical), from 8x8 block statistics
Masks (docs/qa/baselines/masks.json) blank regions that always change: the clock and battery. Coordinates are in
960x540 pixels: {"screen": [[x0, y0, x1, y1], ...], "*": [...]}.
"""
from __future__ import annotations

import json
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

REPO = Path(__file__).resolve().parents[3]
BASELINES = REPO / "docs" / "qa" / "baselines"
OUT = REPO / "tools" / "qa" / "out"
SIZE = (960, 540)


def load(path: Path) -> Image.Image:
    im = Image.open(path).convert("RGB")
    return im if im.size == SIZE else im.resize(SIZE, Image.LANCZOS)


def masks_for(name: str, masks_file: Path = BASELINES / "masks.json") -> list[list[int]]:
    if not masks_file.exists():
        return []
    m = json.loads(masks_file.read_text())
    return m.get("*", []) + m.get(name, [])


def apply_masks(a: np.ndarray, boxes) -> np.ndarray:
    a = a.copy()
    for x0, y0, x1, y1 in boxes:
        a[y0:y1, x0:x1] = 0
    return a


def ssim(a: np.ndarray, b: np.ndarray, block: int = 8) -> float:
    h, w = (a.shape[0] // block) * block, (a.shape[1] // block) * block
    a, b = a[:h, :w], b[:h, :w]
    A = a.reshape(h // block, block, w // block, block).swapaxes(1, 2).reshape(-1, block * block)
    B = b.reshape(h // block, block, w // block, block).swapaxes(1, 2).reshape(-1, block * block)
    mu_a, mu_b = A.mean(1), B.mean(1)
    va, vb = A.var(1), B.var(1)
    cov = ((A - mu_a[:, None]) * (B - mu_b[:, None])).mean(1)
    c1, c2 = (0.01 * 255) ** 2, (0.03 * 255) ** 2
    s = ((2 * mu_a * mu_b + c1) * (2 * cov + c2)) / ((mu_a ** 2 + mu_b ** 2 + c1) * (va + vb + c2))
    return float(s.mean())


def compare_images(base: Path, cur: Path, name: str, diff_out: Path | None = None, threshold: int = 24) -> dict:
    a_rgb, b_rgb = load(base), load(cur)
    a = np.asarray(a_rgb.convert("L"), dtype=np.float32)
    b = np.asarray(b_rgb.convert("L"), dtype=np.float32)
    boxes = masks_for(name)
    a, b = apply_masks(a, boxes), apply_masks(b, boxes)
    d = np.abs(a - b)
    res = {"screen": name, "mean_diff": round(float(d.mean()), 2),
           "changed_pct": round(float((d > threshold).mean() * 100), 2), "ssim": round(ssim(a, b), 4)}
    if diff_out:
        diff_out.parent.mkdir(parents=True, exist_ok=True)
        heat = np.clip(d * 3, 0, 255).astype(np.uint8)
        red = Image.merge("RGB", (Image.fromarray(heat), Image.new("L", SIZE), Image.new("L", SIZE)))
        overlay = Image.blend(b_rgb.convert("L").convert("RGB"), red, 0.6)
        draw = ImageDraw.Draw(overlay)
        for box in boxes:
            draw.rectangle(box, outline=(80, 80, 255))
        sheet = Image.new("RGB", (SIZE[0] * 3, SIZE[1]))
        sheet.paste(a_rgb, (0, 0))
        sheet.paste(b_rgb, (SIZE[0], 0))
        sheet.paste(overlay, (SIZE[0] * 2, 0))
        ImageDraw.Draw(sheet).text((8, 8), f"baseline | current | diff  {name}  mean {res['mean_diff']}  changed {res['changed_pct']}%  ssim {res['ssim']}", fill="yellow")
        sheet.save(diff_out, quality=85)
        res["diff_image"] = str(diff_out)
    return res


def compare_dirs(current_dir: Path, baseline_dir: Path = BASELINES, out_dir: Path = OUT / "compare",
                 fail_changed_pct: float = 8.0) -> list[dict]:
    """Every baseline with a same-named capture in current_dir. A screen 'fails' above fail_changed_pct."""
    results = []
    for base in sorted(Path(baseline_dir).glob("*.jpg")):
        cur = Path(current_dir) / base.name
        if not cur.exists():
            results.append({"screen": base.stem, "missing": True})
            continue
        r = compare_images(base, cur, base.stem, Path(out_dir) / f"{base.stem}-diff.jpg")
        r["status"] = "FAIL" if r["changed_pct"] > fail_changed_pct else "ok"
        results.append(r)
    return results


def save_baseline(img: Image.Image, name: str, baseline_dir: Path = BASELINES, quality: int = 80) -> Path:
    baseline_dir.mkdir(parents=True, exist_ok=True)
    out = baseline_dir / f"{name}.jpg"
    (img if img.size == SIZE else img.resize(SIZE, Image.LANCZOS)).save(out, quality=quality, optimize=True)
    return out
