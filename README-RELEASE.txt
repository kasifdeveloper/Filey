Filey 7.8 — full source + APK
===========================================
APK:            Filey-7.8.apk
Package:        com.filey.manager
versionCode:    57
versionName:    7.8
minSdk:         26 (Android 8)
targetSdk:      34

Structure
---------
Filey-7.8.apk         signed release APK
AndroidManifest.xml   app manifest
src/                  Java source (com.filey.manager...)
res/                  layouts, drawables, values
build.sh              build script (aapt2 -> javac -> d8 -> zipalign -> apksigner)

Signing
-------
Always sign new versions with your own signing keystore — otherwise
Android will refuse to update the installed app.

Note: is zip ke source me build ke waqt lagaye 2 fixes shamil hain:
- SidecarAudioEngine: static probe method se ownsDataSource wala finally block hataya
- DestinationPickerPaneController: unused tvNote field declaration hataya
