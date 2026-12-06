# No Root Manager

Root-free file manager (MT Manager style). Uses **All files access** for fast work on shared storage and
**Wireless debugging (ADB over Wi-Fi)** for protected folders (`Android/data`, `Android/obb`, `/data/local/tmp`, ...).

## What's new in V5
- **All files access** is requested on first launch (and from the menu / connect screen).
- **Light, Dark and System theme** (top-right icon on the connect screen, or menu -> Theme). Choice is remembered.
- Redesigned, more comfortable UI: breadcrumb path bar, coloured file icons, rounded cards, quick-access chips.
- **Open archives like folders**: `.zip .mcpack .mcaddon .mcworld .mctemplate .apk .xapk .apks .jar .epub .docx .xlsx ...`
  - Browse folders inside, view text/images, extract selected items or everything to any folder.
  - Any file -> menu -> *Open as archive*.
  - **Compress to ZIP** (name it `.mcpack` / `.mcaddon` if you want that extension).
- **Much faster**: direct file access on shared storage (instant move/rename, buffered copy), folder cache
  (instant back/forward), instant filter-as-you-type, multi-threaded subfolder search.
- **Browse without ADB** for normal storage when All files access is granted.

## Features
- Pairing via notification (6-digit code input), auto-connect via mDNS, key is stored (pair once)
- Multi-select, copy, move, paste, delete, rename, new folder/file, chmod, properties
- Text editor, image viewer, install APK, search, sort, show hidden files
- Import files from local storage / export files to local storage
- Shell terminal (needs ADB), storage info
- "Update Official" popup (Channel button opens WhatsApp)

## Build with GitHub Actions
1. Upload this folder's contents to a GitHub repo (`main` branch).
2. Actions -> Build APK -> Run workflow (or it runs on push).
3. Download `NoRootManagerV5.apk` from Artifacts -> NoRootManagerV5.

Local build: `gradle assembleDebug` (Gradle 8.7, JDK 17).

## Notes
- Requires Android 11+. ADB features need Wi-Fi; the connection drops if Wireless debugging is turned off or Wi-Fi changes.
- Android limitation: even with All files access, `Android/data` and `Android/obb` stay blocked for normal apps
  — they are reached through ADB (shell user). The shell user still **cannot** read other apps' `/data/data/<app>`.
- Archives located in ADB-only folders are first copied to the app cache, then opened.
- Supported archive format: ZIP family only (7z/rar/tar are not supported).
