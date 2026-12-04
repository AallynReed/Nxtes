<div align="center">

<img src="docs/play/graphics/icon-512.png" width="128" alt="Nxtes icon">

# Nxtes

<!-- Project status -->
[![GitHub Release](https://img.shields.io/github/v/release/AallynReed/Nxtes?style=for-the-badge&color=blue&cacheSeconds=21600)](https://github.com/AallynReed/Nxtes/releases/latest)
![GitHub Repo stars](https://img.shields.io/github/stars/AallynReed/Nxtes?style=for-the-badge&color=gold&cacheSeconds=21600)
[![GitHub Downloads](https://img.shields.io/github/downloads/AallynReed/Nxtes/total?style=for-the-badge&cacheSeconds=21600)](https://github.com/AallynReed/Nxtes/releases)
![GitHub last commit](https://img.shields.io/github/last-commit/AallynReed/Nxtes?style=for-the-badge&color=green&cacheSeconds=21600)
![GitHub issues](https://img.shields.io/github/issues/AallynReed/Nxtes?style=for-the-badge&cacheSeconds=21600)

<!-- Platforms -->
![Android](https://img.shields.io/badge/Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)

<!-- Tech stack -->
![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white)
![Rust](https://img.shields.io/badge/Rust-000000?style=for-the-badge&logo=rust&logoColor=white)

<!-- Project meta -->
![License](https://img.shields.io/badge/License-AGPL--3.0-8A2BE2?style=for-the-badge)
[![Discord](https://img.shields.io/badge/Discord-Foxhearth-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://foxhearth.com/discord)
[![foxhearth.com](https://img.shields.io/badge/foxhearth.com-project_page-E8702A?style=for-the-badge)](https://foxhearth.com/projects/nxtes)

</div>

Nxtes is a free, open-source handwriting and PDF annotation app for Android tablets, with a sync
server you can host yourself. Every feature is free, with no ads. Its screens follow Flexcil's
layout, so Flexcil users feel at home.

**[Download the latest release](https://github.com/AallynReed/Nxtes/releases/latest)**

## Features

### Library
- Folders, sections, recent documents and full-text search
- Notes from templates, images or PDFs; many paper types and colours
- Custom covers with title, subtitle or picture
- Light and dark modes, colour themes
- Study guide and to-do list

### Writing
- Pens, highlighter and eraser, with stroke smoothing
- Lasso, shapes and shape recognition
- Text boxes with custom fonts, bullets and dictation
- Tables, images with camera and crop, sticky notes, stickers
- Masking, laser pointer and a floating scratch pad
- Handwriting to text, and a highlighter that snaps to text and handwriting
- Offline Portuguese dictionary

### Viewer
- Tabs you can drag to reorder, reopened where you left off
- Vertical or horizontal scrolling, one or two pages
- Dark pages, read-only mode and full screen
- Page navigator: add, reorder, rotate, duplicate, copy and move pages
- Bookmarks, outlines, annotation and search panels
- Multi-finger undo and redo

### Audio
- Record while you write, also in the background
- Playback at 0.5× to 2×, with the writing replayed in step
- Tap on ink to hear that moment

### Sync and sharing
- Sync between devices through the official server or [your own](server/README.md)
- Share exported PDFs as web links
- Export as PDF (original or flattened) or images
- Whole-library backup to one zip
- Import Flexcil backups with folders, pages, writing and links
- Update notice when a new release is out

### Assistant
- AI beside the document: reads documents and handwriting, answers questions
- Adds text boxes, tables, highlights and to-dos; opens documents and turns pages
- Chats saved to your account, deleted after 90 days unused
- Use your own API key for Anthropic, OpenAI, Google or DeepSeek, straight from the device
- Or through the sync server, for accounts its owner allows ([setup](server/README.md))

## Notes

- Handwriting is read on the device by Google's ML Kit, the one closed-source part of the app.
  Each language's model downloads from Google on first use.
- 1.0.0 and later can't install over the 0.x debug builds: uninstall those first, then sign in or
  restore a backup.

## Docs

- [Feature spec](docs/spec.md): what Nxtes will do
- [Architecture and plan](docs/plan.md): how it's built, plus the milestones
- [UI](docs/ui.md): screen layouts, matching what Flexcil users already know

## Layout

| Path | Contents |
|---|---|
| `android/` | The Android app (Kotlin, Jetpack Compose) |
| `server/` | The sync server (Rust, axum) |
| `docs/` | Spec and plan |

## Building

You need JDK 17 or newer, the Android SDK and stable Rust.

```powershell
cd android; .\gradlew.bat assembleDebug
```

A signed release build (`assembleRelease`) reads the keystore from `android/keystore.properties`,
which stays out of git; without it the release APK is unsigned.

```properties
storeFile=nxtes-release.jks
storePassword=...
keyAlias=nxtes
keyPassword=...
```

```powershell
cd server; cargo test
```

The server listens on `127.0.0.1:8080` by default; [server/README.md](server/README.md) covers
its settings, the admin commands and running it with Docker.

## License

[AGPL-3.0](LICENSE). If you run a modified Nxtes server for other people, you must publish your
changes.
