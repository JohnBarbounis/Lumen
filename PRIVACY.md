# Privacy

Lumen has no account of its own, no analytics, no ads and no telemetry. Nothing about you or your device is sent to
Lumen's author. Your library, play history, profiles, captures and settings stay on your device.

Lumen goes online only to fetch things for the screens you open. Each request goes straight from your device to the
service named below, which sees your IP address as with any website.

Game art and trailers download by default, so your library has its art from the start. Game art includes separate
SteamGridDB wide grids for Spotlight when available. Turn either off, or stop downloads altogether, in Settings > Art
and Downloads.

## What goes online, and why

| What | Sent to | What they receive |
|---|---|---|
| Game artwork, details, screenshots and trailers | Steam's public store pages and CDN (`store.steampowered.com`, `api.steamcmd.net`), SteamGridDB | A game's name or Steam app ID |
| Details, backgrounds and screenshots for games that aren't on Steam | Lumen's game-info relay (a Cloudflare Worker, `lumen-game-info.mattxslv.workers.dev`), which asks Playnite's IGDB service (`api2.playnite.link`) and, if needed, [RAWG](https://rawg.io); pictures from IGDB (`images.igdb.com`) or RAWG's CDN (`media.rawg.io`) | Lumen's relay receives a game's name, or the IGDB / RAWG id it gave for it, and passes only that on (never your IP address or anything about you). The relay stores nothing about you; it only caches the answers |
| More artwork for games Steam doesn't cover | Lumen's artwork server (a Cloudflare Worker that forwards to SteamGridDB, `lumen-art.mattxslv.workers.dev`), or SteamGridDB directly with your own key | A game's name or SteamGridDB / Steam ID. The server stores nothing about you; it only caches SteamGridDB's answers |
| Trailers | Steam's CDN, YouTube (`youtube-nocookie.com`) | The video being played |
| Store (free games, sales, top sellers) | Steam, Epic Games, GOG, Microsoft Store, CheapShark | Nothing about you; the lists are the same for everyone (plus your chosen currency's country) |
| News | PC Gamer, Rock Paper Shotgun, PCGamesN and any feed you add | Nothing about you |
| Achievements (only if you sign in) | Steam (`api.steampowered.com`, `steamcommunity.com`) | Your Steam sign-in, to read your achievements |
| Games installed on your PC (only with PC streaming and a Steam sign-in) | Steam (`api.steampowered.com`) | Your Steam sign-in, to list the computers signed in to your Steam account and the games installed on your PC, so only those are added to it |
| Your Steam Family's shared games (only with a Steam sign-in) | Steam (`api.steampowered.com`) | Your Steam sign-in, to list the games your Steam Family shares with you, so one you installed in GameNative shows in Lumen; kept in memory only |
| ROM achievements (only if you sign in during setup or in Settings) | RetroAchievements (`retroachievements.org`, badges from `media.retroachievements.org`) | Your RetroAchievements username and Web API key, and the RetroAchievements ids of the games you open. Your ROM files never leave the device: Lumen hashes them on the device |
| Discord account, friends, game activity, and direct messages (only after you sign in during setup or in Settings; game activity sharing only when enabled in Settings > Users and Accounts > Discord) | Discord, through its Social SDK and OAuth sign-in; avatar images from `cdn.discordapp.com` | Discord receives the account-link request and friend-list requests. When sharing is enabled, it also receives the title and public HTTPS cover URL of the game Lumen launched while it is open. If you grant the separate messaging permission, Lumen can load recent DM history and receive new messages while connected; messages are sent to Discord only when you choose Send. Lumen loads friend avatars from Discord's CDN |
| Update check (can be turned off in Settings > Notifications) | GitHub (`api.github.com`) | Nothing about you |

## On your device only

- **Steam sign-in:** optional, by QR code. The sign-in is stored encrypted with a key held by Android's Keystore.
  A profile can have its own Steam sign-in and Web API key (encrypted the same way) and its own owned-games list;
  removing the profile or signing it out of Steam deletes them.
- **Your SteamGridDB key**, if you add one: stored encrypted the same way.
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
- **Layout previews**: a screenshot of each home layout, taken by Lumen itself for Settings > Home Screen > Layout, kept
  in Lumen's own app storage and never shared or uploaded. Retake there replaces one; uninstalling removes them.
- **Captures** (your screenshots and clips): read from your photos and videos when you allow it, never uploaded.
- **Pictures you choose for a game** (Game options > Artwork) are copied into Lumen's own storage, cut to size, and kept
  when the art cache is cleared. Choosing "Next ... from SteamGridDB" asks SteamGridDB (or Lumen's artwork server) for
  that game's pictures as the automatic art does. Emulator apps you add (Settings > Games > Custom emulators) are kept
  as the app's name and package name, on the device and in your backups.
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
brightness, screen timeout, touch vibration, auto-rotate and Do Not Disturb once you allow each in Android's settings, and reads
whether Wi-Fi and Bluetooth are on. With notification access, its Notifications page lists your current notifications and can
clear them; their text is only shown, never stored. On an AYN handheld whose built-in root service (PServer) Lumen can use,
Quick settings also allows those for Lumen itself, switches Wi-Fi, Bluetooth, airplane mode and battery saver, shows the
connected Wi-Fi network's name, reads and sets the device's performance mode, fan mode and vibration strength, and reads the
frame rate, CPU and GPU load, memory in use and temperatures for its Performance page and overlay. A game's own performance
profile (its performance mode, fan and refresh rate) is stored on the device for that game only, with the values to put back
when it closes. It shows your profile's picture and the battery's time left, worked out from Android's battery readings.
Nothing of this leaves the device.

## Questions

Open an issue on this repository.
