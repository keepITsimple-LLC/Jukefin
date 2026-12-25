# Control Jukefin

Choose the right device and check that the TV is signed into the intended Jellyfin account. These examples target a sideloaded release. Replace `TV`, `PLAYLIST_ID` and `ITEM_ID` with your own values. For the debug build, add `.debug` to the package **before** the slash. The activity class still uses the upstream Kotlin namespace.

## Play a playlist in order

```sh
adb -s TV shell am start -n llc.keepitsimple.jukefin/com.github.damontecres.wholphin.MainActivity -a llc.keepitsimple.jukefin.PLAYBACK --es itemId PLAYLIST_ID --ei startIndex 2
```

`startIndex` starts at zero. The example plays the third entry, even if it also appears earlier. To resume from the bookmark on that TV, replace `--ei startIndex 2` with `--es mode resume`. Other modes include `unwatched` and `shuffle_unwatched`. Use the default order if you want filler clips to stay between episodes.

## Open an item or search

```sh
adb -s TV shell am start -a android.intent.action.VIEW -d 'jukefin://view?itemId=ITEM_ID' -p llc.keepitsimple.jukefin
adb -s TV shell am start -a android.intent.action.VIEW -d 'jukefin://search?query=film' -p llc.keepitsimple.jukefin
```

## Stop at the end of this item or set a timer

```sh
adb -s TV shell am start -n llc.keepitsimple.jukefin/com.github.damontecres.wholphin.MainActivity -a llc.keepitsimple.jukefin.PLAYER_EXTRAS --es stopAfter true
adb -s TV shell am start -n llc.keepitsimple.jukefin/com.github.damontecres.wholphin.MainActivity -a llc.keepitsimple.jukefin.PLAYER_EXTRAS --ei sleepMinutes 45
```

Use `false` to disarm stop-after or `0` minutes to cancel the timer. The timer continues across items. These controls apply to the built-in player.

## From another Jellyfin client

Select the **Jukefin** session on the right TV. The available controls depend on the sending client. Play, pause, stop, seek, next and previous are useful starting points. The TV also handles audio and subtitle track changes and navigation commands.

For integrations, use the server's authenticated sessions API. During server-order playlist playback, `PlaylistItemId` reports the playlist ID followed by a colon and the zero-based position. Check `NowPlayingItem` first. The server can retain `NowPlayingQueue` after playback ends or leave it empty until an item changes. Don't infer a playlist from a single episode shared by several lists. Keep user tokens out of URLs, screenshots and command history.
