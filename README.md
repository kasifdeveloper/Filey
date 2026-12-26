# Filey — Complete Zero-Gradle Native Android File Manager (v1.5.0 — All 6 Phases)

Pure Java, zero-dependency, Gradle-free Android file manager engineered from scratch with a clean Material 3 UX.

## Build
```bash
export ANDROID_HOME=/path/to/android-sdk
chmod +x build.sh
./build.sh
```
Signed APK output: `build/Filey_v1.5.apk`.

## Complete Feature Set (Phases 1 – 6)
- **Phase 1**: Frameless transparent splash logo (Light/Dark/OLED), Storage permission gate, Home Dashboard (Search pill, Recents strip, 2-column Categories, Collections, Internal/SD/OTG Storage devices)
- **Phase 2**: Full Folder Browser (Grid/List toggle, Breadcrumbs, Sort, Multi-select, Copy/Move/Paste across folders, Rename, New Folder, Multi-Share, SQLite Favorites, Search filter chips)
- **Phase 3**: Built-in ZIP Archive Browser (preview without extracting, selective/full unzip with Zip Slip protection, recursive Compress to ZIP) + Foreground Service (`FileTaskService`) with live progress
- **Phase 4**: Built-in Viewers — High-res Image Zoom Viewer (`ZoomImageView`), Video & Audio Player (`0.5x–2.0x` speed, ±10s skip), Native PDF Viewer (`PdfRenderer`), and Monospace Text/Code Viewer
- **Phase 5**: Smart Clean Engine (2-stage size + SHA-256 Duplicate Finder, Large Files `>= 10 MB`, Old APKs, Junk & Empty Folders) + 30-Day Trash (soft-delete, auto-expiry, 1-tap Restore)
- **Phase 6**: Safe Folder Encrypted Vault (AndroidKeyStore AES-256-GCM + PBKDF2 PIN + BiometricPrompt + `FLAG_SECURE`), Installed Apps Manager (APK extract/backup + uninstall), and Quick Settings Storage Tile
