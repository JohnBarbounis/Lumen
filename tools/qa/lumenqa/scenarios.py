"""Stress and measurement scenarios. Each one starts from Lumen's home, runs under a logcat capture, writes
screenshots and a result.json into OUT/scenarios/<name>-<time>/, and prints a verdict.

Never pressed here: A on a game tile (would launch a game) except in scenarios that say so, and A inside the Start
menu (it opens on Power: Restart / Shut down would reboot the device).

Run: python tools/qa/qa.py scenario <name> [args]   (list: python tools/qa/qa.py scenario list)
"""
from __future__ import annotations

import json
import random
import time
from pathlib import Path

import numpy as np

from . import media, motion, perf
from .device import LUMEN_PKG, Device
from .logs import LogCapture

SCENARIOS = {}


def scenario(fn):
    SCENARIOS[fn.__name__] = fn
    return fn


class Run:
    def __init__(self, dev: Device, out: Path, name: str):
        self.dev = dev
        self.dir = out / "scenarios" / f"{name}-{time.strftime('%m%d-%H%M%S')}"
        self.dir.mkdir(parents=True, exist_ok=True)
        self.result: dict = {"scenario": name, "steps": [], "problems": []}
        self.n = 0

    def shot(self, label: str):
        self.n += 1
        img = media.grab(self.dev)
        p = self.dir / f"{self.n:03d}_{label}.jpg"
        img.resize((960, 540)).save(p, quality=85)
        return img, p

    def step(self, **kw):
        self.result["steps"].append(kw)
        print(json.dumps(kw))

    def problem(self, msg: str, **kw):
        self.result["problems"].append({"msg": msg, **kw})
        print("PROBLEM:", msg, kw)

    def check_alive(self, where: str):
        top = self.dev.top_package()
        if top != LUMEN_PKG:
            self.problem(f"Lumen not on top after {where}", top=top)
        if not self.dev.pidof():
            self.problem(f"Lumen process gone after {where}")
        return top == LUMEN_PKG


def small(img) -> np.ndarray:
    return np.asarray(img.resize((480, 270)).convert("L"), dtype=np.float32)


def img_diff(a, b, box=None) -> float:
    """Mean abs luminance diff at 480x270 (box in 960x540 coords halves)."""
    x, y = small(a), small(b)
    if box:
        x0, y0, x1, y1 = (v // 2 for v in box)
        x, y = x[y0:y1, x0:x1], y[y0:y1, x0:x1]
    return round(float(np.abs(x - y).mean()), 2)


def run(dev: Device, name: str, out: Path, args: list[str]) -> int:
    if name == "list":
        for k, fn in SCENARIOS.items():
            print(f"{k:<18} {(fn.__doc__ or '').strip().splitlines()[0]}")
        return 0
    fn = SCENARIOS[name]
    dev.check()
    dev.wake()
    r = Run(dev, Path(out), name)
    with LogCapture(dev, r.dir / "logcat.txt") as cap:
        fn(dev, r, *args)
    r.result["logcat_problems"] = cap.lumen_hits()
    r.result["logcat_all_problems"] = len(cap.hits)
    r.result["lumen_warnings"] = cap.warnings()[-50:]
    if r.result["logcat_problems"]:
        r.problem("crash/ANR lines involving Lumen in logcat", count=len(r.result["logcat_problems"]))
    r.result["accessibility_ok"] = dev.accessibility_ok()
    if not r.result["accessibility_ok"]:
        r.problem("Lumen accessibility service missing after the run")
    (r.dir / "result.json").write_text(json.dumps(r.result, indent=1))
    print(f"\n{name}: {len(r.result['problems'])} problem(s); evidence in {r.dir}")
    return 1 if r.result["problems"] else 0


# ----------------------------------------------------------------------------------------------- scenarios

@scenario
def filter_dpad(dev: Device, r: Run, trials: str = "12", style: str = "physical"):
    """L2/R2 then the D-pad: does Right still move the focus (and not land on the filter strip)?

    Each trial: 1-3 random trigger pulls (button + analog axis, like the real triggers) 40-400 ms apart, then Right
    after a random 50-1200 ms, screenshot (a); one more Right, screenshot (b). If (b) equals (a) the D-pad was dead
    (or the row really ended: check the screenshots). style=keyevent uses `input keyevent` instead."""
    rnd = random.Random(7)
    for i in range(int(trials)):
        pulls = [rnd.choice(["L2", "R2"]) for _ in range(rnd.randint(1, 3))]
        gaps = [rnd.choice([0.04, 0.1, 0.2, 0.4]) for _ in pulls]
        wait = rnd.choice([0.05, 0.1, 0.2, 0.35, 0.6, 1.2])
        seq = []
        for p, g in zip(pulls, gaps):
            seq += [p, f"sleep:{g}"]
        seq += [f"sleep:{wait}", "H:RIGHT"]
        if style == "keyevent":
            dev.burst([s if s.startswith("sleep:") else s.replace("H:", "") for s in seq])
        else:
            dev.physical_burst(seq, gap=0.0)
        time.sleep(1.0)
        a, pa = r.shot(f"t{i:02d}_a")
        dev.physical_burst(["H:RIGHT"]) if style != "keyevent" else dev.key("RIGHT", 0)
        time.sleep(1.0)
        b, pb = r.shot(f"t{i:02d}_b")
        d = img_diff(a, b)
        dead = d < 2.0
        r.step(trial=i, pulls=pulls, gaps=gaps, right_after=wait, second_right_diff=d, dead=dead, a=str(pa), b=str(pb))
        if dead:
            r.problem("Right did nothing after a filter change (check: empty filter or row end?)", trial=i, a=str(pa), b=str(pb))
    r.check_alive("filter_dpad")


def hint_bar_right_x(img) -> int | None:
    """x (960 scale) where the right-hand hints start in the hint bar (y 492-524). A lone short hint such as
    'A Browse' (focus on the source/filter strip) starts past ~820; a game's 'X Details  Y Game options  A Play'
    starts near 640."""
    from .motion import white_mask
    a = np.asarray(img.resize((960, 540)).convert("RGB"), dtype=np.float32)[492:524, 480:960]
    cols = np.where(white_mask(a, 190, 60).sum(axis=0) >= 2)[0]
    return int(480 + cols[0]) if len(cols) else None


def row_present(img) -> bool:
    """True when the tile row area (y 70-180 at 960x540) is mostly drawn content, not an empty-state background."""
    a = np.asarray(img.resize((960, 540)).convert("L"), dtype=np.float32)[70:180, 40:920]
    return float((a > 70).mean()) > 0.15


@scenario
def focus_on_strip(dev: Device, r: Run, trials: str = "16", kind: str = "mixed"):
    """Source (L1/R1) and filter (L2/R2) changes, alternating so the row keeps changing. After each change: is the
    focus on the source/filter strip ('A Browse' alone in the hint bar, no ring in the row)? If so, Right is pressed
    to show it does nothing and Down recovers."""
    rnd = random.Random(11)
    pairs = {"tabs": [("R1", "L1")], "filters": [("L2", "R2")], "mixed": [("R1", "L1"), ("L2", "R2")]}[kind]
    hits = 0
    for i in range(int(trials)):
        fwd, back = pairs[i % len(pairs)]
        key = fwd if (i // len(pairs)) % 2 == 0 else back
        dev.physical_burst([key])
        time.sleep(1.0)
        img, p = r.shot(f"t{i:02d}_{key}")
        x = hint_bar_right_x(img)
        has_row = row_present(img)
        on_strip = x is not None and x > 800 and has_row
        r.step(trial=i, key=key, hint_x=x, row=has_row, on_strip=on_strip, shot=str(p))
        if on_strip:
            hits += 1
            dev.physical_burst(["H:RIGHT"])
            time.sleep(0.9)
            img2, p2 = r.shot(f"t{i:02d}_then_right")
            dev.physical_burst(["H:DOWN"])
            time.sleep(0.9)
            img3, p3 = r.shot(f"t{i:02d}_then_down")
            r.problem("focus landed on the source/filter strip after a change; Right does nothing",
                      trial=i, key=key, shot=str(p), right_diff=img_diff(img, img2), after_right=str(p2), after_down=str(p3))
    r.result["on_strip"] = f"{hits}/{trials}"
    r.check_alive("focus_on_strip")


@scenario
def filter_after_scroll(dev: Device, r: Run, depths: str = "0,2,4,6,8,12", key: str = "R2"):
    """Deterministic repro of 'D-pad dead / focus on the filter after L2/R2': scroll the row Right N tiles, change the
    filter (R2), then check where the focus is and whether Right moves it; the opposite trigger goes back.
    Start on the first game of a row with 13+ games on both filters (e.g. All · Not played yet <-> Installed)."""
    back = "L2" if key == "R2" else "R2"
    for n in [int(x) for x in depths.split(",")]:
        if n:
            dev.physical_burst(["H:RIGHT"] * n, gap=0.18)
        time.sleep(0.8)
        pre, pp = r.shot(f"n{n:02d}_scrolled")
        dev.physical_burst([key])
        time.sleep(1.2)
        a, pa = r.shot(f"n{n:02d}_{key}")
        x = hint_bar_right_x(a)
        on_strip = x is not None and x > 800 and row_present(a)
        dev.physical_burst(["H:RIGHT"])
        time.sleep(1.0)
        b, pb = r.shot(f"n{n:02d}_then_right")
        moved = img_diff(a, b) > 2.0
        r.step(depth=n, hint_x=x, on_strip=on_strip, right_moved=moved, after_filter=str(pa), after_right=str(pb))
        if on_strip or not moved:
            r.problem(f"after {n} Rights and {key}: focus {'on the filter/source strip' if on_strip else 'lost'}, Right "
                      f"{'moved' if moved else 'did nothing'}", depth=n, after_filter=str(pa), after_right=str(pb))
        dev.physical_burst([back])  # back to the first filter
        time.sleep(1.2)
        # D-pad, B and L1/R1 do not get out of the stuck state; View twice (mode and back) rebuilds the row
        dev.physical_burst(["SELECT", "sleep:1.3", "SELECT"])
        time.sleep(1.5)
    r.check_alive("filter_after_scroll")


@scenario
def tabs_stress(dev: Device, r: Run, rounds: str = "6"):
    """Repeated L1/R1 bursts (fast, real controller), then the D-pad: Lumen alive, focus moves."""
    for i in range(int(rounds)):
        seq = [random.choice(["L1", "R1"]) for _ in range(8)]
        dev.raw_burst(seq, gap=0.07)
        time.sleep(1.2)
        a, _ = r.shot(f"r{i}_after_tabs")
        dev.physical_burst(["H:RIGHT"])
        time.sleep(1.0)
        b, pb = r.shot(f"r{i}_after_right")
        r.step(round=i, tabs=seq, right_diff=img_diff(a, b))
    r.check_alive("tabs_stress")


@scenario
def triggers_stress(dev: Device, r: Run, rounds: str = "6"):
    """Repeated fast L2/R2 pulls, then Right/Down/Up/Left: Lumen alive, focus valid (screenshots per round)."""
    for i in range(int(rounds)):
        seq = [random.choice(["L2", "R2"]) for _ in range(6)]
        dev.physical_burst(seq, gap=0.06)
        dev.physical_burst(["H:RIGHT", "H:RIGHT", "H:DOWN", "H:UP", "H:LEFT"], gap=0.25)
        time.sleep(1.0)
        r.shot(f"r{i}")
        r.step(round=i, pulls=seq)
    r.check_alive("triggers_stress")


@scenario
def rapid_lr(dev: Device, r: Run, presses: str = "40", gap: str = "0.06"):
    """Rapid Left/Right through the games (real controller keys) with frame stats; ends where it started."""
    fc = perf.FrameCollector(dev)
    fc.reset()
    poll = media.Poller(fc.poll, 0.7)
    poll.start()
    n = int(presses)
    dev.raw_burst(["RIGHT"] * (n // 2) + ["LEFT"] * (n // 2), gap=float(gap))
    time.sleep(1.5)
    poll.stop()
    fc.poll()
    r.result["frames"] = fc.summary(float(dev.refresh_rate()))
    r.shot("end")
    r.step(frames=r.result["frames"])
    r.check_alive("rapid_lr")


@scenario
def held_dirs(dev: Device, r: Run, seconds: str = "2.5"):
    """Held Right then held Left (key and hat), then a single Right: the focus keeps moving while held and stops on release."""
    s = float(seconds)
    a, _ = r.shot("start")
    dev.hold("RIGHT", s)
    time.sleep(0.8)
    b, _ = r.shot("after_hold_right")
    dev.hold("LEFT", s)
    time.sleep(0.8)
    c, _ = r.shot("after_hold_left")
    dev.hat("RIGHT", s)
    time.sleep(0.8)
    d_, _ = r.shot("after_hat_right")
    dev.hat("LEFT", s + 1)
    time.sleep(0.8)
    e, _ = r.shot("after_hat_left")
    time.sleep(1.0)
    f, _ = r.shot("settled")
    r.step(moved_right=img_diff(a, b), moved_left=img_diff(b, c), hat_right=img_diff(c, d_), hat_left=img_diff(d_, e),
           still_after_release=img_diff(e, f))
    r.check_alive("held_dirs")


@scenario
def start_menu(dev: Device, r: Run, rounds: str = "10"):
    """Start menu open/close repeatedly at speed (Start, then B or Start), never A. Ends closed on the home."""
    base, _ = r.shot("home")
    for i in range(int(rounds)):
        gap = [0.05, 0.15, 0.4, 0.8][i % 4]
        close = "B" if i % 2 == 0 else "START"
        dev.raw_burst(["START", f"sleep:{gap}", close], gap=0.0)
        time.sleep(0.2)
    time.sleep(1.2)
    end, pe = r.shot("after")
    r.step(home_vs_after=img_diff(base, end, box=(0, 0, 960, 470)))
    dev.raw_burst(["START"])
    time.sleep(1.0)
    r.shot("menu_open")
    dev.raw_burst(["B"])
    time.sleep(1.0)
    r.shot("menu_closed")
    r.check_alive("start_menu")


@scenario
def mode_switch(dev: Device, r: Run, rounds: str = "8"):
    """View (Select) toggles Spotlight <-> Collection: screenshot each (hint bar must name the other mode), then a fast burst."""
    for i in range(int(rounds)):
        dev.raw_burst(["SELECT"])
        time.sleep(1.4)
        r.shot(f"switch{i}")
    dev.raw_burst(["SELECT"] * 7, gap=0.09)
    time.sleep(1.5)
    r.shot("after_burst_odd")
    dev.physical_burst(["H:RIGHT"])
    time.sleep(1.0)
    r.shot("after_burst_right")
    r.check_alive("mode_switch")


@scenario
def details_cycle(dev: Device, r: Run, rounds: str = "8"):
    """X opens Details on the focused game, B closes; alternating slow and during the entrance animation."""
    for i in range(int(rounds)):
        gap = 1.6 if i % 2 == 0 else 0.15
        dev.raw_burst(["X", f"sleep:{gap}", "B"], gap=0.0)
        time.sleep(1.2)
        r.shot(f"r{i}_gap{gap}")
        r.check_alive(f"details round {i}")
    dev.raw_burst(["X"])
    time.sleep(1.8)
    r.shot("details_open")
    dev.raw_burst(["B"])
    time.sleep(1.2)
    r.shot("closed")


@scenario
def settings_cycle(dev: Device, r: Run, rounds: str = "5"):
    """Start held (Settings) and B out, slow and fast; then Settings sections Down x N and back."""
    for i in range(int(rounds)):
        dev.hold("START", 0.8)
        time.sleep(1.5 if i % 2 == 0 else 0.2)
        r.shot(f"r{i}_in")
        dev.raw_burst(["B"])
        time.sleep(1.2)
        r.shot(f"r{i}_out")
        r.check_alive(f"settings round {i}")


@scenario
def back_during_anim(dev: Device, r: Run):
    """B pressed during transitions: Details entrance, mode switch, Settings entrance, Search entrance."""
    seqs = {
        "details": ["X", "sleep:0.08", "B"],
        "mode": ["SELECT", "sleep:0.05", "B", "sleep:0.05", "SELECT"],
        "settings": None,
        "search": None,
    }
    for name, seq in seqs.items():
        if name == "settings":
            dev.hold("START", 0.7)
            dev.raw_burst(["sleep:0.05", "B"])
        elif name == "search":
            dev.hold("SELECT", 0.7)
            dev.raw_burst(["sleep:0.05", "B"])
        else:
            dev.raw_burst(seq, gap=0.0)
        time.sleep(1.5)
        r.shot(name)
        r.check_alive(name)


@scenario
def overshoot(dev: Device, r: Run, presses: str = "6"):
    """Spotlight Left/Right: record at 1920x1080 and find frames where the title under the focused tile is drawn
    away from its settled place (the reported 'overshoot'). Start with a game tile focused in Spotlight."""
    rec = r.dir / "overshoot.mp4"
    n = int(presses)
    with media.ScreenRecord(dev, rec, size="1920x1080", seconds=40):
        seq = []
        for k in range(n):
            seq += ["RIGHT" if k < n // 2 else "LEFT", "sleep:1.1"]
        dev.raw_burst(seq, gap=0.0)
    res = analyse_title_flash(rec, r.dir)
    r.result["title_flash"] = res
    for e in res["events"]:
        if e["flash"]:
            r.problem("tile title drawn away from its settled place right after a move", **e)


TITLE_BAND = (0, 368, 1920, 404)  # full-res y range of the title under the focused Spotlight tile


def analyse_title_flash(video: Path, work: Path, settle_x_min: int = 822, min_match: float = 0.33) -> dict:
    """For every move (a burst of motion in the tile row), take the title as it finally settles (its pixels just
    before the next move), then look for that same title image in the first 150 ms after the move anywhere in the
    band (white-pixel overlap, min of recall and precision). A clear match (>= min_match and >= 1.8x the window's median)
    more than 20 px from the settled x is a frame drawn with the new title at the wrong place."""
    work = Path(work)
    rows = media.extract_frames(video, work / "rowband", crop="1920:200:0:150", width=480)
    ts = [t for t, _ in rows]
    segs = motion.motion_segments(ts, motion.diff_series([p for _, p in rows]), eps=1.0, min_gap=0.25)
    band = media.extract_frames(video, work / "titleband", crop=f"1920:{TITLE_BAND[3] - TITLE_BAND[1]}:0:{TITLE_BAND[1]}")
    bt = [t for t, _ in band]
    events = []
    starts = [s for s, _ in segs]
    for k, s0 in enumerate(starts):
        nxt = starts[k + 1] if k + 1 < len(starts) else bt[-1] + 1
        settled = [i for i, t in enumerate(bt) if s0 + 0.6 <= t < nxt - 0.02]
        if not settled:
            continue
        ref = band[settled[-1]][1]
        ext = motion.text_extent(ref, (settle_x_min, 0, 1900, TITLE_BAND[3] - TITLE_BAND[1]), level=215)
        if not ext or ext[1] - ext[0] < 30:
            continue
        x0, x1 = int(ext[0]), int(min(ext[1], ext[0] + 260))
        h_ = TITLE_BAND[3] - TITLE_BAND[1]
        tpl = motion.white_mask(motion.load_rgb(ref, (x0, 0, x1 + 1, h_)), 215)
        tw, tn = tpl.shape[1], max(1, int(tpl.sum()))
        hits = []
        for i, t in enumerate(bt):
            if not (s0 - 0.01 <= t <= s0 + 0.15):
                continue
            g = motion.white_mask(motion.load_rgb(band[i][1], (300, 0, 1800, h_)), 215)
            # share of the title's white pixels found white at each offset (text on art: grey matching fails)
            # and the share of white pixels in the window that belong to the title (a white tile is not text)
            scores = []
            for x in range(0, g.shape[1] - tw, 2):
                win = g[:, x:x + tw]
                both = float((win & tpl).sum())
                scores.append(min(both / tn, both / max(1.0, float(win.sum()))))
            j = int(np.argmax(scores))
            hits.append({"t": round(t, 4), "x": 300 + 2 * j, "match": round(scores[j], 2), "file": str(band[i][1])})
        # the title drawn whole in one frame stands out against the moving row's incidental white pixels
        med = float(np.median([h["match"] for h in hits])) if hits else 0.0
        wrong = [h for h in hits if h["match"] >= min_match and h["match"] >= 1.8 * med and abs(h["x"] - x0) > 20]
        events.append({"move_t": round(s0, 3), "settled_x": x0, "flash": bool(wrong), "flash_frames": len(wrong),
                       "flash_x": [h["x"] for h in wrong], "flash_t": [h["t"] for h in wrong],
                       "flash_files": [h["file"] for h in wrong]})
    return {"moves": len(events), "flashes": sum(1 for e in events if e["flash"]), "events": events}


@scenario
def perf_spotlight(dev: Device, r: Run, rounds: str = "3"):
    """Spotlight frame timing during row movement: 20 presses (10 Right, 10 Left) 250 ms apart per round, like the
    :benchmark SpotlightScrollBenchmark, plus a fast round (80 ms). Reports framestats percentiles."""
    res = {}
    for label, gap in (("paced_250ms", 0.25), ("fast_80ms", 0.08)):
        fc = perf.FrameCollector(dev)
        fc.reset()
        poll = media.Poller(fc.poll, 0.6)
        poll.start()
        for _ in range(int(rounds)):
            dev.raw_burst(["RIGHT"] * 10 + ["LEFT"] * 10, gap=gap)
        time.sleep(1.0)
        poll.stop()
        fc.poll()
        res[label] = {"framestats": fc.summary(float(dev.refresh_rate())), "gfxinfo": perf.gfx_summary_text(dev)}
        r.step(**{label: res[label]})
    res["meminfo"] = perf.meminfo(dev)
    res["battery"] = dev.battery()
    res["refresh_hz"] = dev.refresh_rate()
    r.result["perf"] = res
    r.check_alive("perf_spotlight")


@scenario
def start_times(dev: Device, r: Run, runs: str = "5"):
    """`am start -W` WARM/HOT starts: Launcher3 is brought to the front, then Lumen is started. Lumen is never
    force-stopped (that removes its accessibility service), so a true COLD start is not measured here."""
    hot = []
    for i in range(int(runs)):
        dev.shell("am start -W -a android.intent.action.MAIN -c android.intent.category.HOME -n com.android.launcher3/.uioverrides.QuickstepLauncher")
        time.sleep(1.5)
        hot.append(perf.start_time(dev))
        time.sleep(2.0)
    r.result["starts"] = hot
    r.result["total_ms"] = perf.stats([h["TotalTime"] for h in hot if h["TotalTime"] >= 0])
    r.step(starts=[(h["LaunchState"], h["TotalTime"], h["WaitTime"]) for h in hot], summary=r.result["total_ms"])
    r.shot("after")
    r.check_alive("start_times")


@scenario
def sleep_wake(dev: Device, r: Run, label: str = "home", off_seconds: str = "5"):
    """KEYCODE_SLEEP, wait, KEYCODE_WAKEUP: screenshots before/after, top activity, Lumen pid unchanged."""
    before, _ = r.shot(f"{label}_before")
    pid, top = dev.pidof(), dev.top_activity()
    dev.shell("input keyevent KEYCODE_SLEEP")
    time.sleep(float(off_seconds))
    asleep = dev.wakefulness()
    dev.shell("input keyevent KEYCODE_WAKEUP")
    time.sleep(2.0)
    after, _ = r.shot(f"{label}_after")
    r.step(label=label, wakefulness_while_off=asleep, top_before=top, top_after=dev.top_activity(),
           pid_before=pid, pid_after=dev.pidof(), screen_diff=img_diff(before, after, box=(0, 60, 960, 540)))
    if pid != dev.pidof():
        r.problem("Lumen process changed across sleep/wake", before=pid, after=dev.pidof())
