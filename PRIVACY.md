# Privacy

Lumen has no account of its own, no analytics, no ads and no telemetry. Nothing about you or your device is sent to
Lumen's author. Your library, play history, profiles, captures and settings stay on your device.

Lumen goes online to fetch things for the screens you open or actions you request. Each request goes from your device to the
service named below, which sees your IP address as with any website.

Game art downloads by default, so your library has its art from the start. Game art includes separate
SteamGridDB wide grids for Spotlight when available, or IGDB / RAWG artwork when there is no wide grid. Turn it off, or
stop downloads altogether, in Settings > Art and Downloads.

## What goes online, and why

| What | Sent to | What they receive |
|---|---|---|
| Game artwork, details and screenshots | Steam's public store pages and CDN (`store.steampowered.com`, `api.steamcmd.net`), SteamGridDB | A game's name (including a custom lookup name you set) or Steam app ID |
| Game details, artwork and screenshots | Lumen's game-info relay (a Cloudflare Worker, `lumen-game-info.mattxslv.workers.dev`), which asks Playnite's IGDB service (`api2.playnite.link`) and, if needed, [RAWG](https://rawg.io); pictures from IGDB (`images.igdb.com`) or RAWG's CDN (`media.rawg.io`) | Lumen's relay receives a game's name, or the IGDB / RAWG id it gave for it, and passes only that on (never your IP address or anything about you). The relay stores nothing about you; it only caches the answers |
| More artwork for games Steam doesn't cover | Lumen's artwork server (a Cloudflare Worker that forwards to SteamGridDB, `lumen-art.mattxslv.workers.dev`), or SteamGridDB directly with your own key | A game's name or SteamGridDB / Steam ID. The server stores nothing about you; it only caches SteamGridDB's answers |
| Store (free games, sales, top sellers) | Steam, Epic Games, GOG, Microsoft Store, CheapShark | Nothing about you; the lists are the same for everyone (plus your chosen currency's country) |
| News | PC Gamer, Rock Paper Shotgun, PCGamesN and any feed you add | Nothing about you |
| Check for updates (when selected in Settings > System) | GitHub (`api.github.com`, `github.com` and GitHub's download hosts) | Your IP address; downloads occur only when you choose to update |
| ROM achievements (only if you sign in during setup or in Settings) | RetroAchievements (`retroachievements.org`, badges from `media.retroachievements.org`) | Your RetroAchievements username and Web API key, and matched game IDs. The achievements hub and Activity screen can check library ROMs; Lumen hashes ROMs on the device, without uploading them |
| Discord account, friends, game activity, and direct messages (only after you sign in during setup or in Settings; game activity sharing only when enabled in Settings > Users and Accounts > Discord or Quick Controls) | Discord, through its Social SDK and OAuth sign-in; avatar images from `cdn.discordapp.com` | Discord receives the account-link request and friend-list requests. When sharing is enabled, it also receives the title and public HTTPS cover URL (or the per-game image URL you chose) of the game Lumen launched while it is open. If you grant the separate messaging permission, Lumen can load recent DM history and receive new messages while connected; messages are sent to Discord only when you choose Send. Lumen loads friend avatars from Discord's CDN |

## On your device only

- **Previous Steam sign-ins:** older versions may have stored encrypted Steam credentials and cached owned-game lists.
  Lumen no longer uses the credentials; a cached list can still identify games offline. These remain on the device and
  are removed if you uninstall Lumen or clear its app data.
- **Your SteamGridDB key**, if you add one: encrypted using Android's Keystore.
- **Your PC's web-page login** (PC streaming), if you set it up: stored encrypted the same way, sent only to that PC on
  your network, and left out of backups and problem reports.
- **Your RetroAchievements username and Web API key**, if you sign in: stored encrypted the same way. Backups hold
  the username, never the key.
- **Your Discord sign-in**, if you link an account: its access and refresh tokens are encrypted with Android's Keystore
  key and left out of backups. Sign out removes the saved tokens.
- **Discord profile details**, while connected: friend names, usernames, avatars, statuses, and available activity
  details are shown in Quick Controls, and avatars may also appear in notices. Lumen does not save these details or send them anywhere else.
- **Discord messages**, while connected: recent conversation messages are held in memory and shown in Quick Controls.
  Discord conversation summaries are used to order friends by their latest message and held in memory.
  New messages and available friend activity changes appear as Lumen notices while Lumen is on screen, or over a game
  when the optional accessibility service is enabled. Notices are not delivered while Discord is disconnected during sleep.
  Lumen does not save message history or create system notifications for Discord messages.
- **Usage access** (play time and recently played): read on the device, never uploaded.
- **Previous layout previews**: older versions may have saved home layout screenshots in Lumen's app storage. They are
  no longer used or created, were never uploaded, and are removed if you uninstall Lumen or clear its app data.
- **Captures** (your screenshots and clips): read from your photos and videos when you allow it, never uploaded.
- **Pictures chosen for a game** are copied into Lumen's own storage and cut to size, so the originals can be deleted.
  The copies are kept when the art cache is cleared. Choosing online artwork asks SteamGridDB (or Lumen's artwork server)
  for that game's pictures, and the game-info
  relay when SteamGridDB has none. Emulator apps you add (Settings > Games > Custom emulators) are kept
  as the app's name and package name, on the device and in your backups.
- **Per-game information overrides** (lookup name, details, genres, screenshots and an optional Discord image URL) are kept
  on the device. Images you add as screenshots are copied into Lumen's storage. A custom lookup name is sent to the same
  game-information and artwork providers as the game's original name when you refresh its information. Overrides are
  removed if you uninstall Lumen or clear its app data.
- **Backups** you make in Settings > System are files you choose where to save. They hold your settings, favourites,
  hidden games and apps, collections, chosen emulators and PC runners, the kids' PIN as a salted hash, your RetroAchievements username and
  your play history (each session's game, app, start and end time). Restoring adds the sessions the device doesn't
  have and never removes any. Lumen is left out of Android's cloud backup; a device-to-device transfer can copy its data, but never your keys or sign-ins.
- **Report a problem** (Settings > System) builds a short text report only when you choose it and puts it on the
  clipboard; nothing is sent. It holds Lumen's version, the device model, Android version and screen, the theme and
  changed settings, how many games each source has, which sign-ins and permissions are on (yes/no), and Lumen's recent
  warnings and last crash. No names, accounts, keys, IDs, addresses, file paths or game titles.

## Permissions

Lumen asks only for what a feature needs, when you first use it: Usage access (play time), photos and videos
(Captures), notifications (download and update notices), and optionally Shizuku (to pause games completely). The
accessibility service (the "loading screen" in setup) watches which window is in front and what a launching game's
app shows, so the cover lifts when the game is ready or a dialog needs you; it handles the Home button in games; and it
takes the picture of your game that Lumen fades from when you pause.
With Shizuku allowed, Lumen turns this service on by itself (only its own, leaving other accessibility services as they
are) whenever it finds it off; turn off Loading screen over games in Lumen's Settings to stop that.
While GameNative is in front, the service also reads GameNative's own screens (its library's Installed marks, a game's page with Play or Install,
its "not installed" and "uninstalled" messages) and, once at setup or when you choose Rescan in Settings > Game
sources, opens GameNative behind a cover to read which games in its library carry its Installed mark. With notification access, Lumen also reads
GameNative's download notification to see when a download finishes. All of this only tells Lumen which of your owned
Steam games GameNative has installed: Lumen keeps just each game's Steam app number, installed or not, how it knew and
when, on the device (not in backups), and no screen or notification text. Nothing else it sees is stored, and nothing
leaves the device. For Quick settings, Lumen can also change the screen
brightness and auto-rotate once you allow it in Android's settings, and reads
whether Wi-Fi and Bluetooth are on. The home screen also reads Wi-Fi signal strength for its indicator; it is not stored or sent.
Its connection rows open Android's Wi-Fi and Bluetooth controls without requiring location or nearby-device permissions. On an AYN handheld whose built-in root service (PServer) Lumen can use,
Quick settings also allows those for Lumen itself, switches Wi-Fi and Bluetooth, shows the
connected Wi-Fi network's name, reads and sets the device's performance mode, fan mode and vibration strength, and reads the
frame rate, CPU and GPU load, memory in use and temperatures for its Performance page and overlay. A game's own performance
profile (its performance mode, fan and refresh rate) is stored on the device for that game only, with the values to put back
when it closes. It shows your profile's picture and the battery's time left, worked out from Android's battery readings.
Nothing of this leaves the device.

## Questions

Open an issue on this repository.
