# DevilRouletteWear (恶魔轻量转盘)

[简体中文](README.md) | **English**

A minimalist remake of *Buckshot Roulette* for **devices with under 500 MB of RAM** and WearOS. A single APK covers both phones and watches, everything is drawn with Canvas vectors, and there are zero third-party dependencies. Features LAN two-player multiplayer, six single-player difficulty levels, and three themed backgrounds.

Current version: **v1.0.0** (versionCode 7)

## Install Directly

The root of this repository ships `app-release-v1.0.0-signed.apk` (261 KB, versionCode 7, signature verified):

```bash
adb install -r app-release-v1.0.0-signed.apk
```

On a WearOS watch you can sideload via the companion phone app, or enable developer options and install directly over adb.

Signing: keystore `app/devilroulette-release.jks`, alias `devilroulette`, store/key password `devilroulette2026`, self-signed certificate CN=DevilRouletteWear. Self-signed certificates sideload fine; a Play Store release would require an official signing key.

## Single-Player Difficulty (6 Levels)

Cycle through it in "Main Menu → Settings → Difficulty". The choice persists and applies when a single-player game starts. Online play is fixed at level 3 (standard) health for both sides.

| Level | Name | Player lives | Dealer lives | Dealer miss rate | Live-round bonus |
| --- | --- | --- | --- | --- | --- |
| 1 | Rookie | 6 | 3 | 35% | none |
| 2 | Easy | 5 | 4 | 28% | none |
| 3 | Standard | 4 | 4 | 20% | none |
| 4 | Hard | 4 | 5 | 12% | none |
| 5 | Nightmare | 3 | 6 | 6% | +1 live round |
| 6 | Hell | **2** | 7 | 0% | +1 live round |

The health bar is drawn from the actual life counts of the current level instead of a fixed 4 slots.

## Themed Backgrounds (3 Sets)

Cycle through them in "Settings → Background"; changes apply instantly and persist:

1. **Red Velvet Table**: dark red wooden frame, red felt, pentagram, chips, cards, blood stains and candles (default).
2. **Blood Moon Hell**: blood moon, demon-horn silhouettes, chains, blood stains and embers.
3. **Golden Casino**: green felt, golden roulette ring, chips, cards and gold dust.

All vector-drawn, no bitmap assets. The About page can still set the demon-themed wallpaper in one tap.

## How Multiplayer Works

No accounts, no internet, no Google Play services:

1. Connect both devices to the **same Wi-Fi**, or turn on a **hotspot** on one phone and connect the other to it.
2. Install this APK on both devices and open "Main Menu → Multiplayer" on both.
3. One device taps "**Create Room**" (host); on the other, wait a few seconds, then tap the room that appears to join (guest). If it doesn't show up, tap "Rescan".
4. The host taps "Start Round 1"; once the guest sees the synced screen, take turns playing.
5. Host = player seat, guest = dealer seat. Only the player whose turn it is can tap "Shoot self / Shoot opponent" or use items.

The host page shows the **local IP**; the room list shows room code, nickname and reachable IP. Connection failures state the concrete reason (timeout / refused / invalid address) and automatically rescan afterwards. If TCP port 43721 is taken on the host, it falls back to a free port automatically.

Limitations: **LAN only**; some ROMs isolate UDP broadcasts so rooms may not be discoverable (switch to a hotspot); no room passwords or encryption — meant for face-to-face play. No two real devices were available locally, so dual-device testing was never done.

## Settings

"Main Menu → Settings" contains: sound toggle, vibration toggle, **random 3-digit nickname** (tap to reroll), **difficulty 1–6**, **background 1–3**, and an About entry. Settings persist via SharedPreferences across restarts.

The 4-page illustrated tutorial has working prev/next/exit buttons. The system back button returns to the main menu from any page.

## How the Constraints Are Met

| Requirement | Implementation |
| --- | --- |
| RAM < 500 MB | zero third-party libraries, zero Compose, zero bundled bitmaps; pre-allocated Paint / Path / RectF; single Activity + single View; R8 + resource shrinking, 261 KB APK |
| WearOS | same APK; watch hardware declared as not required; short-edge cutout drawing; vibration + sound |
| Small watch screens | 8dp round-screen safe margin, content size factor 1.414, text at 112%, touch targets auto-expand by cell width |
| Multiplayer | native `java.net`: UDP directed-broadcast discovery + TCP line-delimited protocol + JSON state + 2s heartbeat; authoritative host, guest sends actions only; all network I/O on background threads |
| Gameplay | live/blank shells, self-shot on blank grants another turn, per-round escalation, five items, dealer AI (single player) / remote player (multiplayer) |
| Visuals | demon face, items and all three backgrounds are pure vector paths, no image files |

## Repository Layout

```
DevilRouletteWear/
├── app-release-v1.0.0-signed.apk      # current signed installer
├── app/src/main/java/com/devilroulette/wear/
│   ├── MainActivity.kt
│   ├── game/GameEngine.kt              # rules engine (6 difficulties, 2-player item pool, remote dealer seat)
│   ├── net/
│   │   ├── NetSession.kt               # UDP discovery / TCP session / heartbeat (all background threads)
│   │   └── GameStateCodec.kt           # state snapshot JSON codec
│   └── ui/
│       ├── GameView.kt                 # six pages + three backgrounds + animations + touch + multiplayer rendering
│       ├── SoundManager.kt             # 12 WAVs, SoundPool
│       └── SettingsStore.kt            # SharedPreferences: sound / vibration / nickname / difficulty / background
├── app/src/main/res/raw/               # 12 short WAVs (~181 KB)
├── app/src/main/res/values*/           # default / round / notround / sw240dp qualifiers
└── CHANGELOG.md                        # version history
```

## Building from Source

A real build has been completed locally: AGP 8.5.2 / Gradle 8.7 / JDK 17 / Android SDK 34, command `gradle assembleRelease`. compileSdk 34 / minSdk 23 / targetSdk 34. The Gradle Wrapper `.jar` is not bundled with this repository; command-line users should run `gradle wrapper` first.

## Version History

See [CHANGELOG.md](CHANGELOG.md). Developer: **巴西烤龟 & WorkBuddy**.
