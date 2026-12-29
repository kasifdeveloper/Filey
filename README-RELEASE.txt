Filey 1.0 — full source + APK
===========================================
APK:            Filey-1.0.apk
Package:        com.filey.manager
versionCode:    1
versionName:    1
minSdk:         26 (Android 8)
targetSdk:      34

Structure
---------
Filey-1.0.apk         signed release APK
AndroidManifest.xml   app manifest (versionCode 1 / versionName 1)
src/                  Java source (com.filey.manager...)
res/                  layouts, drawables, values
build.sh              build script (aapt2 -> javac -> d8 -> zipalign -> apksigner)

Note
----
Ye build versionCode 1 / versionName 1 ke saath hai. Purani install ke upar
install nahi hoga — pehle app uninstall karna hoga.
