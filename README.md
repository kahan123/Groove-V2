# Groove

A music app for Windows and Android that looks like it is standing on water. One account, one library, and a room where everybody hears the same second of the same song.

## What it does

- **Home** picks from what you play and like. Search covers songs, albums, artists and playlists.
- **Player** with words that follow the singer, a sing-along with points, a queue, and songs that flow into each other on the beat.
- **Carry on.** Stop on the PC and the phone offers the same song at the same second.
- **Jam.** A room with a code: everyone hears the same moment, adds songs and votes on what is next.
- **Friends, messages, Blend, community charts and battles.**
- **Groove AI.** Ask for a mood, a playlist from a sentence, or what a song means.
- **Bring music in** from Spotify, YouTube Music, Apple Music, JioSaavn, a CSV or a plain list.
- **Sound.** Slowed and reverb, nightcore, bass, speed, pitch, a quieter singer.
- **Your year** in minutes, songs and hours, as pictures to share.

## How it is built

| Folder | What it is |
| --- | --- |
| `desktop/` | The Windows app: Electron, React, TypeScript. `src/water` is the interface, drawn over a WebGL water surface; `electron/` finds and streams songs, keeps the library and syncs |
| `desktop/phone/` | The same interface, built for the phone |
| `app/` | The Android app: Kotlin, Media3, Hilt, Room. It plays, saves and syncs natively and shows the shared interface |
| `backend/` | Accounts, sync, history, Jam, Blend, AI: serverless functions over MongoDB |
| `services/social/` | Friends, messages, notifications, community |
| `website/` | The download page and shared links (Next.js) |

## Run it

```bash
cd desktop && npm install && npm start                 # Windows app
cd desktop && npm run build:phone                      # the phone's interface, needed before Android builds
./gradlew assembleProdDebug                            # Android, JDK 17
```

The server needs `MONGODB_URI` and `JWT_SECRET`. To use one on your own PC:

```bash
GROOVE_API_BASE=http://127.0.0.1:5190 npm start                     # Windows
./gradlew assembleProdDebug -PgrooveApi=http://10.0.2.2:5190        # Android emulator, debug builds only
```

```bash
cd desktop && npm test          # 118 tests
cd backend && npm test          # 60 tests
cd services/social && npm test  # 13 tests
./gradlew testProdDebugUnitTest # 72 tests
```

Groove plays music from public catalogues and hosts none itself. It is a personal project, not affiliated with YouTube, Spotify, Apple or any label.

Made by [Kahan Sanghani](https://kahan-sanghani.me), with Claude as the pair programmer.
