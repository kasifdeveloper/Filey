Filey 7.5 — full source
=====================================
APK:            Filey-7.5.apk
Package:        com.filey.manager
versionCode:    54
versionName:    7.5
minSdk:         26 (Android 8)
targetSdk:      34

Structure
---------
AndroidManifest.xml   app manifest
src/                  Java source (com.filey.manager...)
res/                  layouts, drawables, values
build.sh              build script (aapt2 -> javac -> d8 -> zipalign -> apksigner)

Build
-----
Requires JDK 17, Android SDK build-tools 34.0.0, platform android-34, r8 jar.
Run:  bash build.sh
Output: /scratch/output/Filey-7.5.apk (path inside script)

Signing
-------
Always sign new versions with your own signing keystore — otherwise
Android will refuse to update the installed app.
