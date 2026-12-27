# Changelog

## Unreleased

- Choose individual game artwork images from the device and keep a copy in Lumen.
- Use IGDB or RAWG artwork in the artwork picker when SteamGridDB has none, including automatic Spotlight artwork.
- Show live Wi-Fi signal strength beside the home battery when connected.
- Hide the DroidDeck and Emulators tabs when platforms are sorted automatically.
- Use a Steam icon for the PC platform, show a controller for PlayStation 2, and remove the duplicate Android tab.

## 3.0.9

- Add a Spotlight setting for placing the game row at the top or bottom.
- Move the Spotlight game row below the game details and keep screenshots on the details page.
- Match the launch artwork transition to its return animation.

## 3.0.8

- Fix Discord activity sharing staying out of sync between Quick Controls and Settings.
- Reduce Discord callback CPU use while a game is running.
- Smooth the launch animation and slow Spotlight navigation.
- Show the game logo on the quit screen and animate the artwork back to its Spotlight position.
- Simplify Quick Controls by removing mono audio, refresh rate, screen timeout, keep screen on, airplane mode,
  button layout, triggers, controller as mouse, screenshot, charging speed and sleep controls.

## 3.0.7

- Fix Discord Rich Presence fallback index guard when sharing is disabled.
- Reduce background CPU usage in Discord Rich Presence callback interval.
- Reset Discord retry delay on manual sign-in/reconnect.
- Fix GameDao updateAndroidApp to preserve null componentClass values.
- Improve Quick Panel Discord focus handling when sharing is toggled.

## 3.0.6

- Restore Discord connections after interruptions and save refreshed sign-ins more reliably.
- Toggle Discord activity sharing in Quick Controls.
- Stop counting play time while the screen is off or locked.
- Keep hidden Android apps hidden after library scans.
- Remove Appearance and Notifications from Quick Controls, and Battery saver from its Battery page.

## 3.0.5

- Edit game information and screenshots, refresh with a custom lookup name, and choose a Discord Rich Presence image.
- Make the Now Playing indicator green.

## 3.0.4.1

- Reveal the game after 20 seconds if the loading screen is still waiting.
- Refresh manually added Android games after app updates or uninstalling.

## 3.0.4

- Smooth Spotlight artwork and row transitions.
- Allow navigation to your Discord profile in quick controls.
- Remove vibration and touch vibration controls from quick settings.
- Open Wi-Fi networks and Bluetooth devices from their quick-settings rows with Right.
- Show Discord's offline state and restore the connection when internet access returns.

## 3.0.3

- Keep Spotlight as the only home layout; remove Library, Shelf and Art Book.
- Match the Odin 3 Portal's Android brightness slider in quick controls.
- Keep Discord friends visible while navigating with the D-pad.
- Let touches pass through the loading screen outside the Cancel hint.
- Press Back on the loading screen to cancel and close the launching game.
- Removed Metadata source from game options.

## 3.0.2

- Removed Steam sign-in and Steam achievements. RetroAchievements remains available for supported games.
- Removed Steam account credential handling. Previously saved encrypted credentials are left on the device.

## 3.0.1

- Open the menu on Apps, with Settings to its left and Achievements to its right.

## 3.0.0

- **Simpler look:** Vantablack is the sole theme; removed selectable themes, wallpapers, parallax and trailer playback/audio.
- **Achievements:** RetroAchievements is available for supported games.
- **Smaller menu:** centered Apps, Settings and Achievements; removed Activity, Sound and Captures shortcuts.
- **Per-game music:** disabled and removed its setting.
- **Updates:** manually check for releases in Settings > System.

## 2.1.1

- **Fixed:** with a GameNative game open, Play on another GameNative game brought the open one back (Hades running,
  Play on Persona 5 showed Hades). It now asks to close the open game first; with root, Lumen reads which game GameNative
  has open, even after Lumen restarted.

## 2.1.0

- **Quick Access Menu** (hold Home in a game): Quick settings grew into seven pages, switched with L1 / R1, each keeping
  its place: Quick settings (sound, display, connections, controller, lights), Performance, Battery, Appearance, External
  display (while one is connected), Notifications and Power.
  - New controls: screen timeout, touch vibration, airplane mode and battery saver (root), the Wi-Fi network's name,
    home layout, background, theme, interface size, reduce motion and tilt parallax.
  - Performance shows the frame rate, frame time, CPU and GPU load, GPU clock, memory, temperatures and power (root),
    and opens PULSE for CPU and GPU limits when it is installed.
  - **Performance overlay**: Off, FPS, Basic, Detailed or Full, over the game.
  - **This game only**: a game keeps its own performance mode, fan and refresh rate; yours come back when it closes.
  - Battery shows the time to full and the power going in or out. Notifications lists and clears notifications once
    allowed. Power has Sleep, Restart and Shut down (root, press A twice), Return to Android and Restart Lumen.
- **Fixed:** with root, a paused game whose launcher process Android had closed (Peanuts, after a while in the
  background) stayed frozen: Resume and Play then timed out until the game was closed in Recents.
- **Quick settings**: with a game to switch to, the game playing and Switch to share one card side by side, meeting at a
  slanted edge, each with its own art; the focus outline now sits exactly on Switch to.
- **Fixed:** with root, resuming a GameNative game could send GameNative a new launch, which put "Launching game..."
  over the running game; its window is now brought back as it was.
- **Home twice** reaches Lumen in half the time.
- **Quick settings** is larger (text, icons and rows), and its window now fits it: it was cut to Android's dialog width.
  The focus is Settings' outline and sheen with no fill, and its bottom edge is no longer hidden under the row's line.
  The Battery card is redone, with the battery in green. Every page shows at once when the panel opens.
- **Going home from a game** (Home twice, Guide) and **back to it** (Resume, Home) is a slow soft dissolve: the screen
  you leave blurs a little and fades, with no shrink, no slide, and no frame of the game flashing back at its end.
- **Press Home twice to go home** shows at the first press, centred, and goes when Lumen opens. With it on screen, the
  second press counts for 3 seconds, so there is time to read it.
- **Quick settings in Lumen**: hold Home in Lumen to open it there too, in one press: with root, Lumen takes over the
  device's "Prevent pressing Home accidentally" while Lumen is open too, as it does in games. A tap is still Home.
- A tall game logo (Zelda's sword) is no longer cut off at the top while the home screen fades in.
- **Play** on an emulator game that is still open from before (Lumen restarted, say) brings it back as it was left,
  instead of doing nothing until it was closed from Recents. Another game open in that emulator asks to be closed first.
- **Quick settings**: going back up to the first row shows the page's top again (Now playing). Performance's figures
  sit three across, centred, with the GPU clock in full. Notifications lists ongoing ones too (a running game, PULSE).
- Lumen no longer calls itself an Odin app: the app, README, privacy policy and store listing say "device" or
  "handheld".
- **Stick lights** (Settings → System → Stick lights, root): the lights fade out when the screen turns off and fade
  back in on wake, in step with the screen (Lights after wake: at once, or wait up to 5 seconds).
- **Trailer audio** (Settings → Sound → Music): one choice for what plays with a trailer: the game's music, the
  trailer's own sound, or nothing. It replaces the separate Trailer sound and Songs for each game switches.
- **Source logos** (Settings → Home Screen → Top bar): show the top bar's source logos always, only with the
  source's name, or never.
- **Hide games not installed** (Settings → Home Screen → Games shown): an owned Steam game that isn't on the device stays off
  the home. It stays in Search.
- **Show on home** (Game options): leave a game out of the All tab and the filters, but keep it in its own source tab,
  platforms, collections and Search. Hidden still takes it out of every list.
- **Pin to home** (Apps, View button): put any app in the home's All tab without making it a game. Unpin it the same
  way, or from its Game options.
- **Play on**: a game in more than one source (GameNative, DroidDeck, a Moonlight stream) is one tile; Play asks where to
  start it, the copy on the device first. Game options → Play on… does it too. Their play time adds up.
- **PC runners**: a game pinned from Winlator, BannerHub or GameHub joins the same game from GameNative, DroidDeck or
  Moonlight. Game options → Play with… picks the runner Play starts it in, or Ask each time.
- **Android wallpaper** as the background (Settings → Theme and Display → Background → Android), live wallpapers too.
- **Tab order** (Settings → Home → Tab order): put the home's tabs where you want them.
- **Top bar** (Settings → Home Screen → Top bar): hide the clock or the battery.
- **Spotlight order** gains Recently added.
- **Custom emulators** (Settings → Games → Emulators → Custom emulators): add an emulator app Lumen doesn't list (an Eden
  nightly, Gopher64, a fork) to a system, then pick it in Play with or Emulators.
- **Artwork** (Game options → Artwork): your own picture for a game's cover, tile, background or logo, or the next of
  SteamGridDB's; Use automatic art gives them up.
- **Shortcuts** (Settings → Games → Game sources): says that Add to home screen shortcuts (Winlator, GameHub) reach Lumen
  only while it is the home app, and A makes it home. A shortcut made before then stays with the other launcher: add it
  again. Game options → Add to collection puts it on a platform of your own.
- **Steam account per profile** (Settings → Steam account for …): a profile can sign in to its own Steam account; the
  others keep the shared one. Signing it out goes back to the shared account. Nothing changes until someone does.
- **Steam Family** (Settings → Steam account): how many games your family shares, and why they're missing when Steam
  doesn't send them. They need the QR sign-in and show once GameNative or DroidDeck has them installed.
- Fix: GameNative read "Automatic" with no games when Lumen wasn't signed in to Steam. Its games then come only from
  Frontend Sync, so the card asks for folder access and says where to point Frontend Sync; the folder button is named
  Frontend Sync folder.
- Fix: DroidDeck's setup step for 0.8.0: press the sync icon at the top right of its Games page, then Sync all game files
  to folder. Game sources flags a DroidDeck folder that GameNative also uses, or one whose game files are a folder down,
  and the folder picker opens on Documents/Lumen.
- Fix: with Trailer sound on, a trailer no longer stops a second in (the game's song no longer starts under it), and R3
  turns a trailer's sound on and off without it freezing. With Trailer sound off, the music you hear is the game's song
  (Settings → Sound → Songs for each game).
- Fix: in Spotlight, opening a game's page and leaving it quickly no longer moves focus to the row's first game.
- Fix: a game left off the home takes its copies from other sources with it, so one doesn't show up in its place.
- Fix: RetroAchievements sign-in could close Lumen. A Keystore that fails now shows a message, an unreadable saved key
  starts signed out, and a ROM RetroAchievements can't read no longer closes the Details page.
- Fix: RetroAchievements sign-in failed on Save (GitHub #3). Lumen asked RetroAchievements from the main thread, which
  Android refuses; every provider's requests now run in the background.
- Fix: Next art from SteamGridDB got stuck. It went round the three best pictures only, a new picture didn't show until
  Lumen restarted, a picture that wouldn't download stopped it, and two quick presses gave one picture. Next square art
  goes on from the square shown.
- **Choose from SteamGridDB** (Game options → Artwork): pick a cover, tile, background or logo from a grid of
  SteamGridDB's pictures, not only one at a time with Next.
- Fix: Eden Nightly and Eden's legacy builds weren't seen as Switch emulators, so Play asked to install Eden. They play
  Switch games now, and so does Kenji-NX.
- Fix: Switch games could go unseen. A Switch folder spelled Nintendo Switch, nsw or Peanuts Native counts, .nsz and
  .xcz dumps are games, a Switch folder picked as the ROMs folder is read as one, and an .nsp or .nup at the top of the
  ROMs folder is found.
- **More ROM folders** (Settings → Games → Game sources → ROMs → Add another folder): folders beyond the ROMs folder,
  each a folder per system or one system's own folder, are read with it. A removes one from its card.
- **Use for all <platform> games** (Game options → Play with…, once a game has its own emulator): makes it the
  platform's default, as Settings → Games → Emulators does. A game's own pick still comes first.
- **Platforms** (Settings → Games → Platforms): make, rename and delete your own platforms there too. A new one waits
  empty until games join it from Game options.
- Fix: in the Store's Browse grid, Left did nothing on the right-most column, so the selection stayed there.
- Fix: the Store's Browse tab, reached with L1 / R1, showed "Nothing here right now"; tapping its sort button did nothing.
- Settings > Games > Platforms > Sort automatically: each console's ROMs, PC games and Android games get a tab of their own. Platform tabs named after a console go in console order.
- A Steam game in both GameNative and DroidDeck downloads its art once; the second copy copies it.
- Fix: the Steam Family row sat under Settings > Advanced > More instead of under Steam.
- Settings: each layout's settings (Spotlight, Library, Shelf, Art Book) have their own Layouts group. Home Screen now holds what the home shows (Hide games not installed, Hidden games, Platforms, Collections, Play trailers) and the top bar. Play trailers was under System > More.
- **Second screen** (Settings → Theme and Display → Display, shown when there is one): on a handheld with a second
  screen such as the AYN Thor, it shows the selected game's art, name and play time, and the game's while it runs. On by
  default on the Thor only (on other handhelds a TV can count as a second screen).

## 2.0.0

- **Four home layouts.** Spotlight and Shelf (Selene's Collection) are joined by **Library**, a PS5-style grid with the
  focused game's logo, figures and achievements over its art, and **Art Book**, slanted panels for every source, console
  and collection with its game list beside them. Settings → Home Screen → Layout shows a full-screen screenshot of each
  (X retakes it with the game you have focused).
- **A new look**: glass button glyphs, PS5-style Settings, Store, Apps (five big tiles, search on Y, categories on L2 /
  R2), notices and dropdowns, a gliding focus outline and soft fades where a list goes on.
- **Art Book** panels are all pixel art now, and its list shows each game's description, genres and place in the list.
- **Logos** are sized alike everywhere: each one's empty border is trimmed and wide, tall and thin logos weigh the same.
- **Tilt parallax**: the background art shifts a little as you tilt the device (Settings → Theme and Display → Parallax
  and Parallax strength; off with Reduce motion and Battery saver).
- **Game songs** start with their muted trailer; Confirm and Back sounds are louder and play across Lumen.
- The Store shows your theme's wallpaper by default (game art is a setting); Library shows the focused game's art.
- SteamGridDB and Steam keys save as soon as a whole key is pasted.
- Fixes: Art Book's song following the home row, cards flickering to black in Art Book and the Store, Settings jumping on
  Up from the last row, the loading screen's dim stepping, the Spotlight outline left on an opening trailer card, the
  battery's charge sweep, downloads stopping while the device sleeps.

Also in 2.0.0 (from 1.1.0, never released on its own):


- **Your own platforms.** Make platforms like "PS4" or "Switch ports" (Game options > Add to collection > New platform):
  each is a tab of its own on the home with a console icon you can change.
- **Shortcuts as games.** Any app's "Add to home screen" shortcut (Peanuts Native's Switch ports, recomps) becomes a game,
  and Apps > Y adds any app to your games.
- **Switch.** Peanuts Native and Banana Native (`.nup`, Peanuts' `.nutshell` entries) and Eden or Eden Duo (`.nsp`,
  `.xci`) play your `switch` ROMs folder.
- **RomM.** Settings > Game sources > RomM server: your RomM library shows in Emulators, and Install downloads a game into
  your ROMs folder.
- **Artemis** works in place of Moonlight.
- **Emulators** get a filter per console on L2 / R2.
- **PC games through Vibepollo**: Playnite's games and games in the PC's own folders (standalone games and emulators)
  are added for you; double-Home over a stream opens the quick panel instead of ending it; ending a game closes it on the
  PC too.
- **Achievements** for any game also sold on Steam (a PC or Android one), and the achievements block beside Spotlight's
  buttons.
- **Art** as Selene's: square tiles from SteamGridDB (Next square art in Game options > Metadata source), official covers,
  logos and key art before community art, English art and trailers first. A SteamGridDB key is now part of the setup.
- **Your own wallpaper**: Settings > Theme and Display > Choose a picture.
- Downloads keep going while the device sleeps, with a progress bar in Settings; "Installed games only" downloads art just
  for games you have installed.
- GameNative: Install types the game's name into GameNative's search; installed games are checked again weekly.
- Lumen follows the system's auto-rotate setting.
- Fixes: the sources showing again right after a filter change, Settings' title and last group no longer cut, the full game
  name beside Spotlight's tile, the Store's tabs in Lumen's style.

## 1.0.0 (first public release)

The first release of Lumen for the AYN Odin 3 and Odin 3 Portal.

- Selene's Spotlight and Collection home views, with a live crossfade between them (Select).
- One library for Android, GameNative, DroidDeck, Moonlight and emulator games: L1 / R1 switch sources (each with its
  app's own logo), L2 / R2 filter.
- Automatic artwork, game details, screenshots and trailers from Steam, IGDB (through Playnite's service), RAWG and SteamGridDB, with no key needed.
- Double-Home pause and resume, a loading cover over launches, and clear messages when a game can't start.
- Spotlight cards: Captures, Activity, Surprise me, News and Store. Y on a card moves it along the row (A drops it,
  B puts it back), and the order stays.
- A profile menu under the signed-in profile's avatar in the top bar (Up from the row): Switch profile, Edit profile and
  Achievements (Steam, by QR sign-in, and RetroAchievements for ROMs).
- Your own collections, and four ways to sort Collection.
- The Steam QR sign-in now renews itself through Steam's browser sign-in, so achievements and owned games stay up to
  date with a private Steam profile too. One QR sign-in lasts about six months: two weeks before it runs out, Lumen says
  by when to sign in again, and the Steam account row offers it.
- Your own Steam Web API key (Settings > Users and Accounts, under the Steam account) is the fallback for a public profile when Steam
  won't renew the sign-in. The achievements screens say when your Steam game details are private.
- PC streaming (Settings > Game sources): Lumen finds your Sunshine or Apollo PC, imports its games and keeps them in
  sync, launches them in Moonlight straight into the game, shows "PC offline" when the PC is off, and can add the Steam
  games you've played to the PC. The host's certificate is pinned on first login.
- Pick the emulator for each system or game, and import favourites and hidden games from ES-DE.
- Kids' profiles with chosen games, a daily play-time limit and a parent's PIN.
- Hold Home in a game for the quick panel: play time today (and a kids' profile's time left), Screenshot (saved to
  Captures), volume, brightness, auto-brightness, Do Not Disturb, Wi-Fi and Bluetooth status, the notification shade,
  PULSE, and Close game in any system language.
- Profiles, themes, wallpapers, Selene's sounds and music, a 24-hour clock, and a passthrough-charging battery indicator.
- Touch support on every screen, text size and high contrast.
- Report a problem (Settings > System > Help) copies the details a bug report needs, with nothing personal in it.
- In-app update check against this repository's releases.
- Light on the device: memory stays flat while browsing, one trailer player is reused for every game, trailers play at
  720p, and video, image caches and timers are released while a game is in front.
- Layouts checked at 720p, 4:3, 16:10 and 20:9 and with Android's font size at 130 %.
- Lumen's data stays out of cloud backup, and problem reports leave out keys, network names and folder paths.
