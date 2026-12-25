![Jukefin](art/jukefin.png)

# Jukefin

Jukefin is a [Jellyfin](https://jellyfin.org/) client for Android TV and Google TV. It's a fork of [Wholphin](https://github.com/damontecres/Wholphin) with a home screen based on [DUNE](https://github.com/Sam42a/DUNE). You can build a lineup of shows, put short clips between episodes and pick up where you left off from Home.

[Build from source](DEVELOPMENT.md) · [Remote commands](Intents.md) · [Changes from Wholphin](CHANGES.md)

## Browsing

- Navigation runs across the top of the home screen, with library shortcuts just below the featured artwork.
- Highlight an episode to read its description without opening it. Movie and series pages show the video resolution when available.
- **Random** opens a movie's details without starting playback. Hit it again for another pick.

## Playback

- **Stop after this item** lets the current episode or clip finish. The **Sleep timer** keeps counting even when the next episode starts.
- **Resume playlist** remembers the exact entry on that TV, even if the same clip appears more than once.
- Play unwatched entries in order or shuffle just the ones you haven't seen.
- Control playback from another Jellyfin client or [start at a specific playlist entry](Intents.md) with an Android intent.
- ExoPlayer has optional fixes for black screens when switching resolutions or codecs and for audio sync after seeking.

## Smart playlists

If one show has 200 episodes and another has 12, a regular shuffle favors the longer series. **Even rotation** gives each show a turn while both have episodes left.

1. Open **Playlists → New smart playlist**, name it and use **Add source** to pick two shows.
2. Choose **Even rotation**. Turn on **Unwatched only** to skip episodes you've seen.
3. If you have TV bumps (short clips between shows), choose **Filler between items** and set **Fillers per gap** to 1.
4. Under **Length**, keep a fixed number or choose **All matching episodes**. The preview counts the clips too and warns if they will repeat.
5. Select **Save and build**, then play the list in order.

Use **Blocks** for a custom order. For example, start with two episodes of each show, then alternate one at a time. You can also build movie playlists by genre, collection, person or tag.

Jukefin saves the rules to your account and creates a regular Jellyfin playlist that other clients can play. No server plugin or separate script is required.

**Rebuild and play** applies your rules to the current library. **Shuffle all entries** mixes everything together, including the clips.

<details>
<summary>Existing playlists, rebuilds and server requirements</summary>

- **Create smart copy** leaves the original alone. Review the suggested shows before saving. It won't reproduce a hand-picked list of movies or episodes.
- Rebuilding replaces the linked playlist's contents on the server. Stop playback on other devices first and edit from one TV at a time. Jellyfin may not show every active session.
- Fixed lengths are 1–500 main items, with 150 as the default. All matches can use up to 20,000 total entries, including fillers. Update all TVs you use to edit the recipe before switching: older versions can play the list but may hide its editing and rebuild controls.
- Your account needs access to the media and permission to edit the playlist. Playlist filters were tested on Jellyfin 12.4. File name filters depend on the server returning file paths.

</details>

## Installation and updates

This is a source-only fork. [Build Jukefin from source](DEVELOPMENT.md) and connect it to your own Jellyfin server. It installs alongside Wholphin. To update your own build, use the same signing key.

[Privacy policy](app/src/main/res/raw/jukefin_privacy.txt) · [Third-party notices](app/src/main/assets/third_party/READ-ME.txt)

On sideloaded release builds, go to **Settings → About → Check for updates** to look for [Jukefin releases](https://github.com/keepITsimple-LLC/Jukefin/releases). Automatic checks are off by default. Android asks before installing an update.

## Credits and license

Jukefin is an independent fork of Wholphin and includes code and design work from DUNE. Thanks to both projects and the teams behind Jellyfin, the [Android TV client](https://github.com/jellyfin/jellyfin-androidtv) and the [Kotlin SDK](https://github.com/jellyfin/jellyfin-sdk-kotlin).

Provided as is, without warranty or support. [GPL version 2](LICENSE) · [Changes and credits](CHANGES.md)
