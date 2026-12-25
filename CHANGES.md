# Changes and credits

Jukefin is an independent fork of [Wholphin v1.1.2](https://github.com/damontecres/Wholphin/tree/v1.1.2). This source snapshot, dated December 23, 2026, includes the following changes relative to that tag:

- A DUNE-inspired home screen, library navigation, movie and series details, episode context, focus styling and a random movie shortcut. The source includes adaptations of [Sam42a/DUNE](https://github.com/Sam42a/DUNE). Original notices are retained.
- Video playlist bookmarks, longer queues, precise repeated-entry handling, unwatched playback and smart playlist rules saved to Jellyfin display preferences.
- Remote command handling, session reporting, playback intents, stop-after and sleep controls. Optional workarounds for video transitions and audio recovery after a seek.
- Jukefin launcher artwork, package ID, display preferences, deep links, sideload update flow, build checks and tests. The internal Kotlin package and some integration names remain upstream-compatible.
- The home row request fix by Ahmed Jadkarim, [Wholphin #2196](https://github.com/damontecres/Wholphin/pull/2196), is included. This fork's changes include AI-assisted development.

On December 21, 2026, version 1.2.1 added an offline privacy policy in Settings, updated release documentation and separated the store and sideload update instructions.

Version 1.2.2 (December 21, 2026) builds the MPV player with GnuTLS instead of mbedTLS. FFmpeg keeps GPL support without enabling version 3 or nonfree code. Jukefin asks MPV to check HTTPS certificates. Private certificate authorities may require additional trust configuration. The legacy encrypted Flash protocols RTMPE and RTMPTE are not built. Normal HTTPS and RTMPS remain available. The in-app notices now distinguish both FFmpeg builds, identify the TLS libraries and update the listed MPV component versions.

Version 1.2.3 (December 21, 2026) replaces the side drawer and playback timeline implementations. The unused title/value component is no longer part of the app. These changes are in the current tree; earlier Wholphin revisions retain their original files and notices. The app still uses AndroidX, Compose and Media3. See the in-app licenses for the bundled libraries.

## Playlist length (Jukefin 1.2.4, December 23, 2026)

Under **Edit recipe → Length**, choose **All matching episodes** (or **All matching items** for mixed sources). The next rebuild uses every distinct match after filtering. Select **Set a number** to return to a fixed count of 1–500. The previous number is prefilled. Existing recipes keep their length; new recipes still default to 150 main items.

Fillers count toward the 20,000-entry playback limit. A short filler pool can repeat across gaps. If the full list would not fit, a source cannot be read completely, or the repeating blocks leave matches out, Jukefin refuses the rebuild rather than replacing the list with a partial one. Use a smaller source, reduce fillers or select a fixed length. Older versions can play the resulting Jellyfin playlist, but upgrade your other clients before editing or rebuilding an all-matches recipe.

## Subtitle selection (December 22, 2026)

When using the server profile, the player refreshes subtitle preferences for videos with subtitle tracks. Stored selections no longer override the decision not to remember subtitle choices. An explicit forced-only command remains available.

## License

See the [third-party notices](app/src/main/assets/third_party/READ-ME.txt) and the [original DUNE notice](app/src/main/assets/third_party/DUNE-NOTICE.txt). DUNE’s later-version option does not change the license of Wholphin.

See [LICENSE](LICENSE) for GNU GPL version 2. Retain applicable copyright, license and change notices when redistributing. A binary distribution also needs the corresponding source, including applicable dependency sources and build scripts. This repository does not include prebuilt native decoder archives or signing credentials.

Thanks to the Wholphin and DUNE contributors, the Jellyfin server, Android TV and Kotlin SDK teams, and the developers of Media3, libmpv, FFmpeg, dav1d and the other dependencies. See the in-app license information and dependency sources for their individual notices and terms. Jukefin isn't endorsed by those projects.