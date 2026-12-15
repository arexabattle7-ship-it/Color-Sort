Color Sort Mania - Android (WebView + AdMob)

1. Open this folder in Android Studio (File > Open). It creates the Gradle wrapper and syncs.
2. Your real AdMob IDs are in app/src/main/res/values/ads.xml (change only there).
3. Game file: app/src/main/assets/index.html  (set PRIVACY_URL inside CFG to your real privacy page).
4. App name: app/src/main/res/values/strings.xml
5. Build > Generate Signed Bundle / APK for Play Store (AAB).
Ad rules (every 3 wins, gap, etc.): GameConfig object at the top of MainActivity.kt.
Note: use AdMob "test device" on your own phone while testing; do not tap your own live ads.
