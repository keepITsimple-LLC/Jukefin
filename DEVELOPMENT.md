# Build Jukefin

You need a Jellyfin server and permission to use it. Apps built from this tree install separately from Wholphin. Sign in with your own account. Your existing Jellyfin library and playlists stay on the server, but device preferences, bookmarks and Jukefin's recipe settings are separate.

## Try the debug build

Use JDK 17, the included Gradle wrapper and the Android SDK with platform 37 and build tools 36.0.0. Set `ANDROID_HOME` or put `sdk.dir` in a local, untracked `local.properties`. Use `gradlew.bat` in place of `./gradlew` on Windows.

```sh
./gradlew testDefaultDebugUnitTest assembleDefaultDebug
```

Look in `app/build/outputs/apk/default/debug/`. Use the APK for your TV's ABI or the universal APK. To sideload with Android platform tools, authorize your own TV, use `adb devices` to find its serial, then replace both arguments below:

```sh
adb -s TV_SERIAL install -r PATH_TO_APK
```

The debug app has its own package, `llc.keepitsimple.jukefin.debug`. It doesn't install updates. A debug build without the native extensions uses the platform player and an MPV stub. Don't select MPV in that build.

## Build a release

Use a clean [Wholphin extensions v0.2.4](https://github.com/damontecres/wholphin-extensions/tree/v0.2.4) checkout on Linux x86_64, JDK 21 and NDK 29.0.14206865 for the native build. Install the upstream build prerequisites plus Python 3, curl, tar, autoconf, automake, libtool, pkg-config, m4 and gettext. Set `ANDROID_HOME` and put the NDK toolchain on your path. Run these commands from the Jukefin checkout. Do not use the stock MPV package or restore an upstream binary cache.

```sh
export NDK_PATH="$ANDROID_HOME/ndk/29.0.14206865"
export PATH="$NDK_PATH/toolchains/llvm/prebuilt/linux-x86_64/bin:$NDK_PATH:$PATH"
git clone -b v0.2.4 https://github.com/damontecres/wholphin-extensions ../extensions
python3 native/prepare.py ../extensions
(
  set -e
  cd ../extensions/wholphin-mpv/src/native
  export cores=4
  for arch in x86_64 arm64 armv7l; do ./buildall.sh --arch "$arch" mpv; done
  cd ../../..
  ./gradlew :wholphin-mpv:assembleRelease
  ./wholphin-media3/build_decoders.sh "$NDK_PATH"
)
```

The MPV recipe pins the checked-out revisions and verifies the downloaded archives. The online Media3 build script follows a moving `cpu_features` branch. The revision used for local testing was `4814778e45acc394b37ca0837441ad32a2305bb1`. This repository does not distribute a native source archive or compiled extensions. The Media3 decoder set is unchanged. Copy the results from `wholphin-media3/libs` and `wholphin-mpv/build/outputs/aar` into `app/libs/`:

- `lib-decoder-av1-release.aar`
- `lib-decoder-ffmpeg-release.aar`
- `wholphin-mpv-release.aar`

Release builds require local libraries for `arm64-v8a`, `armeabi-v7a` and `x86_64`. The build checks the player's embedded FFmpeg configuration for each architecture. This catches the stock GPLv3 build; it isn't a substitute for reviewing licenses and sources. Keep credentials and binaries out of Git.

```sh
./gradlew testDefaultDebugUnitTest assembleDefaultRelease
```

The output directory is `app/build/outputs/apk/default/release/`. An unsigned APK is not installable as-is. Sign your own builds with a key you control. For local Gradle signing set `release.signing.config=fork`, `fork.keystore` (absolute path), `fork.storePassword`, `fork.keyAlias` and `fork.keyPassword` in your ignored `local.properties`. Keep the keystore outside the repository. Updates have to be signed by the same key. A self-signed copy can't update to someone else's signed build.

## Google Play

Run `./gradlew bundleAppstoreRelease` separately from the APK build. The appstore variant disables self-updates and removes the package installation permission. Keep the upload key separate from the sideload key. Do not distribute debug or QA packages.

## Update channel

Only sideloaded release builds use the in-app updater. Under **Settings → About**, select **Check for updates**. Optional automatic checks run at app start, at most once in 12 hours. Turn them on under **Advanced settings → Updates**. They notify you; they never start an installation. Checks use the public GitHub API without Jellyfin credentials. The app doesn't contact Wholphin for updates.

The updater reads `https://api.github.com/repos/keepITsimple-LLC/Jukefin/releases/latest`. A missing release or a source-only release has no compatible download. Drafts and prereleases are not offered. A stable release must have a `vMAJOR.MINOR.PATCH` tag matching the APK version name without the `v`. Increase both `forkVersionCode` and `forkVersionName` in `app/build.gradle.kts`. Upload the final signed files without renaming them, for example `Jukefin-1.2.3-arm64-v8a.apk` or `Jukefin-1.2.3.apk` for the universal build. GitHub must report a SHA-256 digest and size for each uploaded APK.

The app prefers a matching architecture and falls back to the universal build. It checks the download size and digest, package ID, version name, increasing Android version code and signing identity before handing the file to Android. Allow Jukefin as an installation source if the TV asks. Android still requires your confirmation. The updater uses a private cache, not the shared Downloads folder.

The repository workflow runs tests only. It doesn't sign or publish anything. Before distributing binaries, verify the APKs and provide the corresponding source and notices for the app and native components.