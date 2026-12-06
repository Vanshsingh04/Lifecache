# Build and deployment

## Requirements
Android Studio Koala or newer, JDK 17, Android SDK 34. Min SDK 26, target SDK 34.
Stack: Kotlin 1.9.24, Android Gradle Plugin 8.5.2, Gradle 8.7 (wrapper), Compose BOM 2024.06.00.

## Debug build
```
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # engine unit tests, run on the JVM
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Release build
R8 minification and resource shrinking are on. Signing uses environment variables, so no secret is committed:
```
keytool -genkey -v -keystore lifecache.jks -alias lifecache -keyalg RSA -keysize 2048 -validity 10000
export LC_KEYSTORE=/path/to/lifecache.jks LC_KEYSTORE_PASSWORD=... LC_KEY_ALIAS=lifecache LC_KEY_PASSWORD=...
./gradlew assembleRelease        # app/build/outputs/apk/release/
```
Without those variables the release APK is built unsigned and cannot be installed until signed.

## CI
`.github/workflows/android.yml` runs unit tests, builds debug and release APKs and uploads them as artifacts.
`versionCode` comes from `GITHUB_RUN_NUMBER`.

## First-run permissions on the phone
Sources screen: grant media, calendar, SMS and location; enable usage access and notification access in system
settings; link a documents folder; then tap Ingest. Demo mode works with no permissions.

## Distribution
Sideloaded APK for the hackathon. Google Play restricts READ_SMS, QUERY_ALL_PACKAGES and usage-access apps, so a
Play release would need a build variant without SMS and a permissions declaration.

## Known gaps
The Android layer was written without an Android SDK and has not been built or run on a device; only the engine
(JVM) is verified. Expect to fix small compile or runtime issues on the first build.
