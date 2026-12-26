Filey 7.6 — full source + APK
===========================================
APK:            Filey-7.6.apk
Package:        com.filey.manager
versionCode:    55
versionName:    7.6
minSdk:         26 (Android 8)
targetSdk:      34

Structure
---------
Filey-7.6.apk         signed release APK
AndroidManifest.xml   app manifest
src/                  Java source (com.filey.manager...)
res/                  layouts, drawables, values
build.sh              build script (aapt2 -> javac -> d8 -> zipalign -> apksigner)

Build
-----
Requires JDK 17, Android SDK build-tools 34.0.0, platform android-34, r8 jar.
Run:  bash build.sh

Signing
-------
Always sign new versions with your own signing keystore — otherwise
Android will refuse to update the installed app.

Note: is zip ke source me 2 fixes shamil hain jo build ke waqt lagaye gaye the:
- SidecarAudioEngine: static probe method me ownsDataSource wala finally block hataya
- DestinationPickerPaneController: unused tvNote field declaration hataya
