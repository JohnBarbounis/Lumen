# tools/qa: Lumen device QA framework

Drives an Android handheld over ADB like a player, captures screenshots and screen recordings, analyses motion frame by
frame, scans logcat for crashes and ANRs, measures frame pacing, memory and start time, and compares every major screen
against the baselines in `docs/qa/baselines/`. Device procedures with pass/fail criteria: `docs/qa/DEVICE_PROCEDURES.md`.

## Requirements
- `adb` on PATH (or `$ADB`), the device reachable (`adb connect <device-ip>:5555` for Wi-Fi ADB).
- Python 3.9+ with `numpy` and `Pillow`; `ffmpeg` and `ffprobe` on PATH.
- On Windows use `tools/qa/qa` (Git Bash wrapper: finds a real Python, sets `MSYS_NO_PATHCONV=1`) or
  `python tools/qa/qa.py`. The Store `python3` alias is a stub.

## Configuration
| Variable | Default | Meaning |
|---|---|---|
| `LUMEN_QA_SERIAL` (or `ANDROID_SERIAL`) | `tools/qa/serial.txt`, else the only connected device | adb serial |
| `LUMEN_QA_OUT` | `tools/qa/out/` (gitignored) | screenshots, recordings, logs, scenario results |
| `LUMEN_QA_NO_ACHIEVEMENTS` | unset | set to `1` when Steam is not signed in (the Spotlight row then has no Achievements card) |

## Commands
```
tools/qa/qa check                      # connection, screen timeout (must be 60000), accessibility service, battery
tools/qa/qa launch                     # am start -W Lumen (singleTask: brings it forward)
tools/qa/qa key R2 RIGHT RIGHT         # input keyevent: A B X Y L1 R1 L2 R2 L3 R3 START SELECT GUIDE UP DOWN LEFT RIGHT BACK
tools/qa/qa key L2 RIGHT --burst --delay 0.1   # one adb call, 0.1 s apart on the device
tools/qa/qa hold RIGHT 2.5             # a real held key on the controller node (sendevent), so Lumen's own repeat runs
tools/qa/qa hat LEFT --times 3         # D-pad through the hat axis, as the physical D-pad reports it
tools/qa/qa home 2                     # real controller Home (KEY_HOME via sendevent); 2 = double Home
tools/qa/qa guide [--raw]              # KEYCODE_BUTTON_MODE (--raw: BTN_MODE via sendevent)
tools/qa/qa wake | sleep               # KEYCODE_WAKEUP / KEYCODE_SLEEP
tools/qa/qa shot NAME [--full] [--png] # screenshot: 960-wide JPEG; --full 1920; --png also a lossless full-size PNG
tools/qa/qa record NAME --seconds 4 --keys RIGHT LEFT --gap 1.0   # screenrecord 1920x1080 while sending keys
tools/qa/qa frames VIDEO OUTDIR [--crop w:h:x:y] [--start s --end s] --sheet   # every frame + motion segments + contact sheet
tools/qa/qa logcat 60                  # stream logcat 60 s (no buffer clear) and report crash/ANR/FATAL lines
tools/qa/qa scan FILE                  # scan a saved logcat
tools/qa/qa gfx [--reset]              # gfxinfo framestats summary (cpu/gpu/total/overrun percentiles, missed deadlines)
tools/qa/qa mem                        # dumpsys meminfo summary
tools/qa/qa starttime                  # one am start -W
tools/qa/qa restore-a11y               # re-enable Lumen's accessibility service (Android drops it on a force-stop of Lumen)
tools/qa/qa steps NAME "R2:R2;right:H:RIGHT;wait:sleep:2"   # labelled step-through, one screenshot per step on a sheet
tools/qa/qa scenario list              # stress and measurement scenarios (below)
tools/qa/qa scenario NAME [args]
tools/qa/qa screens [--only a b] [--dest DIR] [--baseline]   # walk every major screen; --baseline rewrites docs/qa/baselines
tools/qa/qa compare DIR [--fail 8]     # per-screen scores vs the baselines; diff images in out/compare/ (gitignored)
```

## Library (`tools/qa/lumenqa/`)
| Module | What it does |
|---|---|
| `device.py` | `Device`: adb/shell/exec-out, `check()`, `launch_lumen()`, `key/keys/burst` (input keyevent), `hold`, `press_raw`, `raw_burst` (fast real presses), `hat`, `physical_burst` (trigger pulls with button + analog axis, hat D-pad), `home(n)`, `wake/sleep_screen`, `force_stop` (refuses Lumen), `restore_accessibility`, `logcat_since` |
| `media.py` | `screenshot`, `grab`, `ScreenRecord` (context manager; pulls and deletes the device file), `frame_times`, `extract_frames` (every frame with its real timestamp, optional crop/trim), `contact_sheet`, `Poller` |
| `motion.py` | `diff_series`, `motion_segments`, `white_mask`, `text_extent`, `match_x` (template tracking), `overshoot()` (peak past the settled position, settle time) |
| `logs.py` | `LogCapture` (streams logcat to a file for a `with` block, then scans), `scan()` patterns: FATAL EXCEPTION, AndroidRuntime, ANR, native crash, am_crash, Lumen process death, accessibility unbind |
| `perf.py` | `FrameCollector` (polls framestats, dedupes by IntendedVsync: gfxinfo keeps only ~120 frames), `summarize`, `gfx_summary_text`, `meminfo`, `start_time` |
| `visual.py` | baselines (960x540 JPEG), masks (`docs/qa/baselines/masks.json`), `compare_images` (mean diff, changed %, SSIM, diff sheet), `compare_dirs` |
| `screens.py` | recipes to reach every major screen from the base state, `reset_base`, `capture` (redacts private data) |
| `scenarios.py` | the scenarios below; each writes `OUT/scenarios/<name>-<time>/` with screenshots, `logcat.txt`, `result.json` |

## Scenarios
| Name | Checks |
|---|---|
| `filter_after_scroll [depths] [R2]` | **Deterministic repro of "D-pad dead / focus on the filter after L2/R2"**: Right N tiles, R2, is the focus on the strip ("A Browse" alone in the hint bar) and does Right move it |
| `focus_on_strip [n] [tabs|filters|mixed]` | random-ish L1/R1 and L2/R2 changes; flags focus on the strip |
| `filter_dpad [n] [physical|keyevent]` | 1-3 trigger pulls at random gaps, then Right at 50-1200 ms: does the D-pad still move |
| `tabs_stress`, `triggers_stress` | fast L1/R1 or L2/R2 bursts then D-pad; Lumen alive, screenshots per round |
| `rapid_lr [presses] [gap]` | rapid Left/Right with frame stats |
| `held_dirs` | held Right/Left (key and hat): keeps moving while held, stops on release |
| `start_menu`, `mode_switch`, `details_cycle`, `settings_cycle`, `back_during_anim` | open/close loops at speed, B during transitions; Lumen alive, end state screenshots |
| `overshoot` | records Left/Right at 1920x1080 and finds frames where the tile title is drawn away from its settled place |
| `perf_spotlight [rounds]` | framestats during paced (250 ms) and fast (80 ms) row movement, plus meminfo |
| `start_times [runs]` | `am start -W` after Launcher3 is brought forward (WARM/HOT; Lumen is never force-stopped) |
| `sleep_wake [label] [off_s]` | KEYCODE_SLEEP / WAKEUP: screenshots, top activity and Lumen pid before/after |

Every scenario runs under a logcat capture; `result.json` lists `problems` (exit code 1 if any) and Lumen
warnings (`Log.w`; this device drops Lumen's `Log.i`/`Log.d`).

## Visual regression
1. Put the device in the base state: Lumen in front, Spotlight, source **All**, filter **All games**.
2. `tools/qa/qa screens --dest /tmp/run1` captures every screen in `screens.RECIPES` (about 12 minutes).
3. `tools/qa/qa compare /tmp/run1` prints mean diff, changed % (pixels > 24 levels apart) and SSIM per screen and
   writes `out/compare/<screen>-diff.jpg` (baseline | current | heat map) and `report.json`.
4. Investigate every FAIL; artwork, clock and battery are masked in `masks.json`, the rest should match.
   Only after review: `tools/qa/qa screens --baseline` (or `--baseline --only <screen>`) to accept new baselines.
The 2026-12-05 baselines (build `5e4c89b`) record two known bugs on purpose: `home-spotlight-source-droiddeck` and
`-gamenative` show the focus stuck on the source strip (finding B1 in `docs/qa/findings/device-qa.md`); after the fix
they must differ, and are then re-baselined.
Baselines depend on the library and account on the device (games, artwork, Steam sign-in), so compare runs from the
same device state; a different library shows up as large diffs on the home screens, not as a regression.

## Safety rails (binding; see docs/qa/DEVICE_PROCEDURES.md)
- Never force-stop Lumen (`Device.force_stop` refuses): Android then removes its accessibility service.
  Recovery: `tools/qa/qa restore-a11y`.
- Never press A on a game tile unless the test launches that game on purpose, never A inside the Start menu except on
  a named item (it opens on Power: Restart / Shut down reboot the device). Take a screenshot and check the focus (or use
  `screens.reset_base()`, which verifies Spotlight mode) before any A: on the pills, A is Play or Resume, and "Close
  Game" on a Now-playing entry makes Lumen force-stop that app through App info.
- `input keyevent` is not seen by Lumen's accessibility key filter: test Home and Guide with `qa home` / `qa guide --raw`.
- A launch cover that never reveals can hide a system dialog (ANR): stop sending input if the top activity is not the
  app you expect.
- Never reboot (Wi-Fi ADB on 5555 does not come back by itself), never touch game saves or answer GameNative's Brotato
  "Save Conflict" dialog; force-stop games after a test.
- Keep the screen timeout at 60000 ms; `check` warns otherwise. Stop below 20 % battery on battery power.
- The AYN system shows a "Burn-in Protection Refresher" overlay (noise, "Refresh in progress, tap to exit") now and
  then; captures taken during it are not Lumen bugs (logcat: `VRI[Burn-in Protection Refresher0]`).
- Screenshots that go into the repo are redacted (`screens.REDACT`): no account names, host names or serials.
