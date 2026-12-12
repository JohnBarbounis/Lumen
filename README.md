<p align="center"><img src="docs/logo/icon-512.png" width="128" alt="Lumen logo"></p>

<h1 align="center">Lumen</h1>

<p align="center">
  <a href="https://github.com/mattxslv/Lumen/releases/latest"><img src="https://img.shields.io/github/v/release/mattxslv/Lumen?style=for-the-badge&amp;label=Get%20Lumen&amp;labelColor=202938&amp;color=9CCBFF" height="28" alt="Get the latest Lumen release"></a> <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-9CCBFF?style=for-the-badge&amp;labelColor=202938" height="28" alt="Code license: MIT"></a> <a href="https://github.com/mattxslv/Lumen/releases"><img src="https://img.shields.io/github/downloads/mattxslv/Lumen/total?style=for-the-badge&amp;label=Total%20downloads&amp;labelColor=202938&amp;color=9CCBFF" height="28" alt="Total file downloads across currently available releases; excludes removed files"></a> <a href="https://github.com/mattxslv/Lumen/releases/latest"><img src="https://img.shields.io/github/downloads/mattxslv/Lumen/latest/total?style=for-the-badge&amp;label=Latest%20release%20downloads&amp;labelColor=202938&amp;color=9CCBFF" height="28" alt="File downloads from the latest version only"></a>
</p>

<p align="center">
  <b>A calm, console-style home launcher for Android devices</b>, made for the controller.<br>
  <a href="https://github.com/mattxslv/Selene">Selene</a> on Android: your GameNative, DroidDeck, Moonlight, emulator and Android games in one library,<br>
  with four home layouts to choose from: Spotlight, Library, Shelf and Art Book.
</p>

<p align="center">
  <a href="#install">Install</a> ·
  <a href="#themes">Themes</a> ·
  <a href="PRIVACY.md">Privacy</a> ·
  <a href="#building-from-source">Building</a> ·
  <a href="CHANGELOG.md">Changelog</a>
</p>

<p align="center">
  <img src="docs/readme/layouts.gif" alt="Lumen's four home layouts: Spotlight, Library, Shelf and Art Book" width="100%">
</p>

## Install

1. Download the APK from the [latest release](../../releases/latest) and open it on your device. Or add this repository
   to [Obtainium](https://github.com/ImranR98/Obtainium) for automatic updates.
2. Open Lumen from your app drawer. It runs as a normal app and walks you through the rest: your game sources, Usage
   access for play time, and the loading cover.
3. To make it your home screen: Lumen's **Settings → Use Lumen as home**.

Works on Android 13 or newer, best with a controller. The layout scales to fit handhelds, phones and tablets, from
small 4:3 screens to large 16:10 ones. Nothing to root, unlock or flash. [Shizuku](https://shizuku.rikka.app) is optional.

Where games come from: Android games and any app you add from Apps, GameNative, DroidDeck, PC streaming through
Moonlight or Artemis (Sunshine, Apollo, Vibepollo, with Playnite and folder games added for you), a ROMs folder for
emulators (RetroArch, Dolphin, DuckStation, NetherSX2, ARMSX3 for PS3, PPSSPP, melonDS, Azahar, Flycast, Eden, and
Switch ports in Peanuts Native or Banana Native) or Bannerlator's exported Windows shortcuts, a RomM server, and any
app's home screen shortcuts. All apps lists your tools and other non-game apps; games stay in the library. Group games
your way with platforms of your own (Game options → Platform).

Back to the stock launcher: Android **Settings → Apps → Default apps → Home app**. If Lumen stops several times in a
row, a recovery screen opens instead. No account, no telemetry: [PRIVACY.md](PRIVACY.md) lists what goes online.

## In motion

<table>
  <tr>
    <td width="50%"><img src="docs/readme/spotlight.gif" alt="Spotlight"><p align="center"><sub><b>Spotlight</b> One row: your cards, then your games</sub></p></td>
    <td width="50%"><img src="docs/readme/trailer.gif" alt="Trailers"><p align="center"><sub><b>Trailers</b> Rest on a game in Shelf or Art Book and its trailer plays</sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/collection.gif" alt="Shelf"><p align="center"><sub><b>Shelf</b> The whole library on one row, filtered with L2 / R2</sub></p></td>
    <td width="50%"><img src="docs/readme/sources.gif" alt="Sources"><p align="center"><sub><b>Sources</b> L1 / R1: Android, GameNative, DroidDeck, Moonlight, emulators</sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/launch.gif" alt="Play"><p align="center"><sub><b>Play</b> The game's art fades in at once and stays until the game is really on screen</sub></p></td>
    <td width="50%"><img src="docs/readme/store.gif" alt="Store"><p align="center"><sub><b>Store</b> Free games and sales from Steam, Epic, GOG and Xbox</sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/readme/profile.gif" alt="Profile and achievements"><p align="center"><sub><b>Your profile</b> Achievements, switching and editing from the top bar</sub></p></td>
    <td width="50%"><img src="docs/readme/search.gif" alt="Find a game"><p align="center"><sub><b>Find a game</b> Type and it's there</sub></p></td>
  </tr>
</table>

## Screens

Four home layouts, picked in Settings → Home Screen → Layout (with a full-screen preview of each):

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/spotlight.png" alt="Spotlight"><p align="center"><sub><b>Spotlight</b> Your cards and games on one row, with wide grid artwork you can choose when available</sub></p></td>
    <td width="50%"><img src="docs/screenshots/library.png" alt="Library"><p align="center"><sub><b>Library</b> A PS5-style grid with the focused game's logo, figures and achievements</sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/shelf.png" alt="Shelf"><p align="center"><sub><b>Shelf</b> Selene's Collection: the game's art, logo and figures over a row of covers</sub></p></td>
    <td width="50%"><img src="docs/screenshots/artbook.png" alt="Art Book"><p align="center"><sub><b>Art Book</b> Slanted pixel-art panels for every source, console and collection</sub></p></td>
  </tr>
</table>

<table>
  <tr>
    <td width="50%"><img src="docs/screenshots/details.png" alt="Game details"><p align="center"><sub><b>Details</b></sub></p></td>
    <td width="50%"><img src="docs/screenshots/store.png" alt="Store"><p align="center"><sub><b>Store</b></sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/profile-menu.png" alt="Profile menu"><p align="center"><sub><b>Profile menu</b></sub></p></td>
    <td width="50%"><img src="docs/screenshots/achievements.png" alt="Achievements"><p align="center"><sub><b>Achievements</b></sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/trophies.png" alt="A game's achievements"><p align="center"><sub><b>A game's achievements</b></sub></p></td>
    <td width="50%"><img src="docs/readme/intro.gif" alt="Lumen starting up"><p align="center"><sub><b>Start-up</b></sub></p></td>
  </tr>
  <tr>
    <td width="50%"><img src="docs/screenshots/activity.png" alt="Activity"><p align="center"><sub><b>Activity</b></sub></p></td>
    <td width="50%"><img src="docs/screenshots/themes.png" alt="Themes"><p align="center"><sub><b>Themes</b></sub></p></td>
  </tr>
</table>

## Themes

**23 color themes**, dark and light, each with its own wallpaper (Lumen's own has a moving backdrop). Pick one per
profile; every screen follows it.

![All themes](docs/readme/themes-strip.jpg)

![Avatars](docs/readme/avatars.jpg)

## Building from source

JDK 17 or newer and the Android SDK with platform 37.2.

```bash
./gradlew :app:assembleDebug   # installs next to a release build as dev.odinportal.lumen.home.dev
```

Release builds: [docs/RELEASING.md](docs/RELEASING.md).

## Development

Lumen started as a personal project: the Selene experience I wanted on my handheld. I shared it in case others would enjoy
it too.

I'll keep fixing bugs and improving stability as time allows. Suggestions are welcome, but new features aren't
promised, and there is no fixed release schedule.

## Credits

Lumen's look recreates [Selene](https://github.com/mattxslv/Selene) (MIT), by the same author. Sounds: Selene's menu
sounds from SQUARE ENIX games, (c) SQUARE ENIX. Music: Selene's soundtrack. Avatars: Xbox gamer pictures, property of
Microsoft and the respective game publishers. Wallpapers: Selene's, from the theme collection of
[Omarchy](https://github.com/basecamp/omarchy) and its contributors, each the property of its artist. Font:
[Noto Sans](https://notofonts.github.io) (SIL OFL 1.1). Game info from [IGDB](https://www.igdb.com) (via Playnite's
service) and [RAWG](https://rawg.io) through Lumen's own relay, artwork from Steam and
[SteamGridDB](https://www.steamgriddb.com), deals from [CheapShark](https://www.cheapshark.com), GameNative
compatibility from GameNative's public [compatibility list](https://github.com/GameNative/gamenative-compat). The AYN
PServer connection is adapted from [ClusterTune](https://github.com/AurelioB/ClusterTune) by Aurelio Bernal (MIT, see
[privileged/NOTICE](privileged/NOTICE)). Built with AndroidX and Jetpack Compose, Media3, Coil, Room, ZXing
(Apache-2.0) and the Shizuku API. Lumen is not affiliated with or endorsed by AYN, Valve/Steam, Sony, SQUARE ENIX,
Microsoft, Epic Games or GOG. All trademarks and game art belong to their owners.

The Art Book layout recreates [Art Book Next](https://github.com/anthonycaccese/art-book-next-es-de) by Anthony
Caccese and ships its system artwork and logos (most logos modified from Dan Patrick's redrawn console logos; some
artwork by theUnBurn) under [CC BY-NC-SA 2.0](https://creativecommons.org/licenses/by-nc-sa/2.0/), not MIT: see
[app/src/main/assets/artbook/LICENSE.txt](app/src/main/assets/artbook/LICENSE.txt).

## License

The code is [MIT](LICENSE). Copyright (c) 2026 Matthew Silva. The Art Book artwork and logos in
`app/src/main/assets/artbook/` are CC BY-NC-SA 2.0 (see Credits).
