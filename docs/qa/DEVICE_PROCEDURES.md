# Device procedures (Odin 3 Portal)

Steps and pass/fail criteria for checks on the real device. Automated parts run with `tools/qa/` (see
`tools/qa/README.md`); `qa` below means `tools/qa/qa` (Git Bash) or `python tools/qa/qa.py`.

## 0. Rules for every device session
- One agent owns the device at a time. `qa check` first: adb reachable, `screen_off_timeout` = 60000, Lumen's
  accessibility service enabled, battery >= 20 % (or on AC). Fail any of these: stop and fix first.
- Never force-stop Lumen (Android removes its accessibility service; recover with `qa restore-a11y`). Force-stop games
  (not Lumen) after each test: `adb shell am force-stop <pkg>`.
- Never press A on a game tile unless the step says so; never A in the Start menu except on a named item (it opens on
  Power; Restart and Shut down reboot the device). Never answer GameNative's Brotato "Save Conflict" dialog.
- No reboot over Wi-Fi ADB (port 5555 does not come back by itself): reboot checks are run by the user (section 9).
- Leave the device on Lumen's home when done. Record results with date, build (commit) and evidence paths.
- The AYN "Burn-in Protection Refresher" (noise screen, "Refresh in progress, tap to exit (Ns)") appears by itself
  from time to time; a capture taken during it is retaken, not reported.

## 1. Controller focus after source and filter changes
Automated: `qa scenario filter_after_scroll 0,2,4,6,8,12` (Spotlight), then View to Collection and run it again;
`qa scenario focus_on_strip 18 mixed`; `qa scenario filter_dpad 12`.
Manual equivalent (Spotlight, source All, filter Not played yet, first game focused):
1. Right x8. 2. R2 (filter Installed). 3. Right. 4. Down. 5. L1 then R1.
- **Pass:** after step 2 the first game of the new filter is focused with its ring visible and the row scrolled to the
  start; the hint bar shows the game's hints (X Details, Y Game options, A Play); step 3 moves to the second game.
  Same in Collection. Same for 0-12 Rights before the trigger, for L2, and for L1/R1.
- **Fail:** the hint bar shows only "A Browse" (focus on the source/filter strip), no ring in the row, the row stays
  scrolled, Right/Left/Down do nothing, or focus lands on another tile than the first.

## 2. Spotlight motion: title under the focused tile, row glide, bounce
Automated: focus a game in Spotlight, `qa scenario overshoot 6` (records 1920x1080 at the display's 120 Hz and checks
every frame after each move).
- **Pass:** `title_flash.flashes` = 0: the title is never drawn away from its settled place (x = 832 at 1920 wide for
  the default UI size); it disappears on the move and fades in at its place about 0.43 s later. The focus ring moves
  monotonically to its place (no overshoot past the settled x, no slide back).
- **Fail:** any frame shows the new title one tile to the right (Right) or left (Left) of its settled place, or the ring
  passes its target and comes back.
Manual check of a recording: `qa frames <mp4> <dir> --crop 1100:300:400:130 --start <t> --end <t+0.1> --sheet`.

## 3. Rapid input and held directions
Automated: `qa scenario rapid_lr 40 0.06`, `qa scenario held_dirs`, `qa scenario tabs_stress`, `qa scenario triggers_stress`.
- **Pass:** Lumen stays in front with the same pid, no crash/ANR lines in `logcat.txt`, focus visible after every
  burst; while a direction is held the focus keeps moving and accelerates, and stops within one step of the release.
- **Fail:** any `problems` in `result.json`, a frozen or invisible focus, input lost after the burst.

## 4. Menus, pages and transitions
Automated: `qa scenario start_menu`, `qa scenario mode_switch`, `qa scenario details_cycle`,
`qa scenario settings_cycle`, `qa scenario back_during_anim`.
- **Pass:** every open/close pair ends on the home with the focus where it was; B during an entrance animation returns
  cleanly (no half-drawn page, no double back to another screen); View switches Spotlight <-> Collection and the hint
  bar names the other mode ("Collection" in Spotlight, "Spotlight" in Collection); no crash/ANR lines.
- **Fail:** a page stays half-visible, the focus is lost or on a different game, the hint bar names the wrong mode,
  any crash/ANR.

## 5. Visual regression of every major screen
1. Base state: Lumen in front, Spotlight, source All, filter All games.
2. `qa screens --dest <dir>`; `qa compare <dir>`.
- **Pass:** every screen `ok` (changed <= 8 % of pixels after masks), and every difference in the diff sheets is
  explained (library changed, artwork downloaded, an intended design change).
- **Fail:** an unexplained difference: investigate before accepting a new baseline (`qa screens --baseline --only <screen>`).

## 6. Image sharpness (strip, viewer, trailers, art)
1. Spotlight: focus a game with screenshots, Down x2 (screenshot strip); `qa shot strip --png`.
2. A (viewer); `qa shot viewer --png`. 3. Return to the game row and capture a game with a SteamGridDB wide grid; check that the full image keeps its proportions,
   changes immediately on Left / Right, and can be turned off in Layouts > Spotlight. A game without a wide grid keeps its
   normal tile.
4. Open Game options > Artwork > Choose spotlight artwork from SteamGridDB, select another grid, and return to Spotlight.
   Check that it changes without changing the tile or background. Use automatic art restores the downloaded grid.
- Inspect the PNGs at 1:1 (crop, do not scale).
- **Pass:** text and edges in the screenshots are crisp at 1:1 (the viewer image is the full-size screenshot, at least
  1280 px wide for Steam games); the expanded game artwork is sharp.
- **Fail:** visible blur or blockiness compared with the source image at the same scale.

## 7. Performance
Conditions to record: battery or AC, battery level and temperature, refresh rate (`dumpsys display`), Wi-Fi ADB
connected, build. Do not compare runs taken under different conditions.
- Frame timing: `qa scenario perf_spotlight 3`. **Pass (target):** paced row movement cpu_ms p90 <= 8.33 ms (one 120 Hz
  frame), missed deadlines <= 1 %; report p50/p90/p95/p99 next to the previous benchmark
  (Macrobenchmark, R8 build: CPU p50 8.3 / p90 9.6 / p99 13.4 ms).
- Start time: `qa scenario start_times 5` (Launcher3 in front, then Lumen: HOT/WARM). Lumen is never force-stopped,
  so a cold start is measured only with the `:benchmark` module on a separate `.bench` install.
- Memory: `qa mem` on the idle home, after 2 minutes of navigation and while a game runs (Lumen in the background).
- Idle: `qa gfx --reset`, leave the home untouched for 10 s, `qa gfx`. **Pass:** 0 new frames when no trailer or
  animated background is playing.

## 8. Sleep and wake
`qa scenario sleep_wake <label> 5` in each state: home, Settings, a dialog open (for example Game options > Remove on
a hand-added game, never confirmed), a game in front, a game paused with double Home.
- **Pass:** after wake the same screen is shown, focus visible where it was, Lumen pid unchanged, no crash/ANR; in a
  game the game is in front and responsive; a paused game stays paused (Lumen in front, game frozen) until resumed.
- **Fail:** a different screen, lost focus, Lumen restarted, a game resumed by itself or killed.

## 9. Reboot (user-run: Blocked for agents over Wi-Fi ADB)
1. Note the Lumen screen, then restart the Odin from its power menu.
2. After boot: Launcher3 (the HOME role holder) or Lumen opens as configured; open Lumen.
3. Check: Settings > Start-up values unchanged, the library (games count on the Collection card) unchanged, the
   accessibility service still enabled (Settings > Accessibility), no "Session" left open for a game that was running.
4. Re-enable Wi-Fi ADB on port 5555 for the agent if needed (`adb tcpip 5555` over USB).
- **Pass:** all of step 3 holds and Lumen opens within 3 s of being chosen.

## 10. Guide button in a game launched from Lumen
1. Launch RetroArch content (or an installed Android game, never Brotato) from Lumen with A.
2. In the game press Guide (`qa guide --raw`, the controller's BTN_MODE; or the real button).
- **Pass:** Guide behaves as the design says (pause overlay / back to Lumen, the same as double Home), never passes
  through to the game as a stray input, and the game is not killed. Force-stop the game afterwards.
3. With the accessibility service enabled, launch a game, press Home once to return to Lumen, then press Home twice.
   Repeat after returning to Lumen with Guide, and check that holding Home in Lumen still opens Quick Controls.
- **Pass:** double Home returns to the same running or paused game without restarting it; single Home and the hold retain
  their normal behavior.

## 11. Moonlight
1. `pm list packages | grep limelight` (installed?). 2. In Moonlight, check whether a host is listed and online.
3. From Lumen's Moonlight source: with no games the empty state offers "Open Moonlight"; with a host app, A launches it
   behind the launch cover.
- **Pass:** the cover hides Moonlight's connection screens and reveals the stream; when the host is unreachable Lumen
  shows Moonlight's own error (or a clear failure) and B returns to Lumen; nothing is left frozen or covered.
- Never pair, unpair or change Moonlight hosts in a test.

## 12. Close game in another language, and its clean give-up
1. Lumen loading screen on. Android Settings > System > Languages: put Deutsch first. Launch a game from Lumen (never
   Brotato), double Home, Close game.
- **Pass:** the closing screen covers App info, the game ends (not in Recents, Now playing gone), Lumen is in front, and
  no Settings page is left open (Recents shows no App info card on top).
2. Repeat in 日本語. Put English back afterwards.
3. Give-up: with an App info that has no Force stop (e.g. Close game on a game already ended by the system) or by
   killing Settings' window mid-way, wait 7 s.
- **Pass:** Lumen returns with "Couldn't close <game>. Close it from Recents.", no confirmation dialog or App info is left
  in front, and the game is never ended any other way.
4. Setup (Settings > Setup check) and Settings > Loading screen over games: A opens the accessibility settings (the
   Lumen loading screen page, or the list with it highlighted); coming back shows On/Off correctly.

## 13. Launch cover reveal and drift (GameNative intro, silent games)
1. Lumen loading screen on, nothing else playing sound. Launch Cult of the Lamb (GameNative) from Lumen and record the
   screen with sound (`screenrecord` captures no audio: watch it, or film the device).
- **Pass:** the cover stays through GameNative's dialogs, library and booting splash, and starts fading within about
  a quarter of a second of the game's first sound (its studio-logo intro): no game audio plays for longer than the
  900 ms fade behind a cover. `logcat -s LumenLaunch` shows `launch cover: reveal (the game is on screen)`.
2. With music playing in another app, launch the same game.
- **Pass:** the cover still waits for GameNative's splash to end; it goes on the intro's picture or at most 6 s after
  the X server view is alone (never at once over GameNative's splash).
3. A silent game with a dark start (or mute the game in its settings): the cover goes at most 6 s after the game's
   window is up. A Moonlight stream still reveals on its first picture or its sound, never on a black stream.
4. Leave a cover up for 60 s (a game that loads slowly, or hold a launch on a GameNative dialog with progress) and record
   at 120 Hz: the art never stops moving (slow zoom in and out with a slight sideways pan, no edge showing), and the
   logo breathes gently after 3 s. With Reduce motion on, the cover is completely still.
5. Volume under the cover: while a cover is up, press Volume up and down (and hold one).
- **Pass:** the volume changes (the game is louder or quieter once revealed), and a slim volume bar shows at the right
  edge of the cover with the new level, gone 1.5 s after the last press. Android's own panel can't show: the cover is an
  accessibility overlay, which Android draws above it. B still reveals; A and the D-pad still do nothing.

## 14. PC streaming (Sunshine / Apollo host import)
Needs a PC on the same network running Sunshine or Apollo, already paired with Moonlight on the Odin. Never change the
host's settings or pairing in a test; the Steam switch adds apps to the PC: use it only with the owner's agreement.
1. Settings > Game sources: Right to the PC streaming card, A. The PC shows in the list within a few seconds (mDNS);
   A on it, enter the web page's username and password (A opens the keyboard, D-pad Down to the next field and
   Connect, B hides the keyboard, then goes back).
- **Pass:** back on PC streaming the PC is Online with its game count; Moonlight's tab lists the host's games (not
  Desktop, Sleep PC and the like, which are in Settings > Hidden games); a wrong password says "Wrong username or
  password." and keeps the screen.
2. A on an imported game.
- **Pass:** the launch cover shows and Moonlight goes straight into the game's stream (no app grid, no error); B in
  Moonlight returns to Lumen. For a host that doesn't return app ids (Sunshine), open the host's app list in Moonlight
  once first.
3. Turn the PC off (or stop Sunshine), wait up to 60 s in Lumen (or leave and come back).
- **Pass:** the host's games show "PC offline" as their A action; A shows "PC offline: Turn on <host>, then try
  again." and Moonlight doesn't open. Turn the PC on: within 60 s they are playable again.
4. Add or remove an app on the host's web page, then come back to Lumen (or Sync now).
- **Pass:** the new app appears; the removed one leaves the library, and its play time is back if the app returns.
