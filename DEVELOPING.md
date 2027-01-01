# Developing Death.FM Android

## What's here

| File | Purpose |
|---|---|
| `MainActivity.kt` | Compose UI host; connects a `MediaController` to `PlaybackService` and flips between the player and queue/played screens. |
| `playback/PlaybackService.kt` | `MediaLibraryService` owning the `ExoPlayer`/`CastPlayer`/`MediaSession` trio - drives lock-screen/notification controls, the app's own UI, Android Auto's browse+playback UI, and Chromecast, all from one session. Treats pause on the live stream as stop: the session reverts to the station name and logo, and resuming after a few seconds reconnects at the live edge. Handles audio focus and "becoming noisy" (Bluetooth/headphone disconnect) pauses, implements playback resumption so Android Auto launches straight into the player instead of a one-item browse list. |
| `playback/BufferingWatchdog.kt` | Decides when to reopen a local stream stuck buffering: after 15s, then 30, 60, 120 and 120s; if another 120s stay silent it gives up and playback stops. The count resets once audio plays or playback is stopped; a reconnect that ends in an error also counts towards it. Pure logic, unit tested; `PlaybackService` runs the timer. |
| `playback/ResilientMediaItemConverter.kt` | Wraps Media3's `DefaultMediaItemConverter` for `CastPlayer`. The default converter throws an uncaught `JSONException` on any Cast queue item it didn't originate itself - which happens whenever DeathFmCastReceiver switches stations on its own (a TV remote or a phone's system media widget) rather than this app initiating the load. This wrapper tolerates that case instead of crashing; see its doc comment for the full stack trace. |
| `cast/CastOptionsProvider.kt` | Points the Cast SDK at the custom receiver app (`DeathFmCastReceiver`) instead of the default shared receiver. |
| `playback/Station.kt` | Station metadata (stream URL, now-playing endpoint). Currently just `Death.FM` - a list of one on purpose, so adding the other four death.fm network stations later is a data change, not a rework. |
| `nowplaying/NowPlayingRepository.kt` | Polls death.fm's now-playing JSON endpoint and exposes it as a `StateFlow`. Timed to poll again right after the current track is expected to end (using the real `Length`/elapsed data), rather than a flat 30s cadence, which falls back to as the ceiling. |
| `nowplaying/NowPlayingMetadata.kt` | Parsed now-playing snapshot (track/artist/album/real length/start time/cover art). |
| `ui/PlayerScreen.kt` | The player screen, laid out differently by orientation: portrait stacks full-width square artwork (with an iTunes Cover Flow-style reflection bleeding into the metadata area behind the text) above title/album/artist/progress/controls; landscape splits side by side (artwork at 80% height with its own reflection strip on the left, details/controls on the right) - rotation isn't locked, so a tablet gets a real landscape layout rather than a stretched portrait one. Both show a live progress bar + elapsed/total readout and small Cast (and, in private builds, like) icons in the top-right corner. |
| `ui/theme/Theme.kt` | The station-red dark theme matching death.fm's own branding. |
| `queueplayed/QueuePlayedRepository.kt`, `ui/QueuePlayedScreen.kt` | Read-only "what's coming up" / "what recently played" browser, reverse-engineered from the player page's own Queue/Played tabs. Fetched lazily (only while that screen is open), not polled in the background. Phone/tablet only - see the implementation notes below. |
| `res/drawable/ic_launcher_foreground.png`, `res/drawable/album_art_placeholder.png` | The real app icon/artwork-placeholder art (a headphone-wearing skull), used both as the launcher icon (inset for adaptive-icon safe zones) and as the artwork shown before any track art has loaded. |
| `res/xml/automotive_app_desc.xml` | Declares this as an Android Auto media app (paired with the `MediaBrowserService` intent-filter in the manifest). |

## Implementation notes

- Android Auto launches straight into the player (via playback resumption,
  skipping the one-item browse list), and audio focus / "becoming noisy"
  handling means switching to/from other media apps and disconnecting
  Bluetooth behave correctly.
- Chromecast support: casts to a custom receiver
  ([DeathFmCastReceiver](https://github.com/lokulin/DeathFmCastReceiver),
  deployed at `deathfm-cast.l6n.uk`) rather than the default shared
  receiver, for a real elapsed-time display and Death.FM branding instead
  of a stuck "0:00" and "Default Media Receiver". Hands off completely on
  purpose - the phone is safe to close once a cast session starts, since
  the receiver independently polls death.fm's own now-playing API rather
  than depending on this app staying alive.
- Queue/Played is intentionally phone/tablet-only, not in Android Auto's
  browse tree - it's a fixed DJ rotation, not a user-controllable playlist,
  so mapping it onto Auto's real interactive queue feature would imply
  control that doesn't exist, and Auto's driver-distraction guidelines
  discourage static, non-actionable browse content anyway.

## Backing APIs (reverse-engineered from the player page, not documented anywhere)

- Stream: `https://death.fm/live` (AAC+, no auth). Each of the other four
  stations serves the same path on its own domain.
- Now playing: `https://death.fm/soap/FM24sevenJSON.php?action=GetCurrentlyPlaying`
  returns JSON with `Track`, `Artist`, `Album`, `Length` (ms), `PlayStart`,
  `SystemTime`, `CoverLink`, `ListenerCount`. This is the same endpoint the
  player page's own `updateTrackData()` polls every 30s.
  - `Track`/`Artist`/`Album` are HTML-entity-encoded (e.g. `All&#039;inizio`)
    - the player page itself calls a `decodeEntities()` helper before
      display; `NowPlayingRepository` does the equivalent via
      `Html.fromHtml(...)`.
  - **`PlayStart`/`SystemTime` are NOT reliable absolute UTC timestamps**,
    despite looking like naive ISO datetimes and despite the station
    presenting them as such - the station's clock runs a flat 4 hours off
    real UTC (it looks like it's actually on US Eastern time and mislabeling
    its own timestamps). Only the *delta* between the two fields is
    trustworthy. `NowPlayingRepository` computes
    `elapsedAtFetchMs = SystemTime - PlayStart` and anchors it to this
    device's own correct clock (`fetchedAtDeviceMs`) rather than ever
    treating the station's clock as absolute - see the doc comments on
    `NowPlayingMetadata` for the full reasoning. Worth re-checking
    periodically in case death.fm ever fixes their server clock.
- Queue/Played: `https://death.fm/player.php?ajax_action=get_db_info&station=<id>&asin=<currentTrackAsin>`
  (the current track's ASIN, from `GetCurrentlyPlaying`'s `SiteLink`) - the
  same endpoint backing the player page's own Queue/Played tabs. Returns
  `queue_html`/`played_html` as pre-rendered HTML `<tr>` fragments (rank,
  a 40x40 thumbnail, artist in `<strong>`, album/track in `<span>`) rather
  than clean JSON fields - `QueuePlayedRepository` parses them with Jsoup.
  Also bundles `genre`/`year`/`rating_pct`/`secs_remain` for the current
  track and some community-tab HTML, all currently unused.

## Prerequisites

- **Android Studio** (Ladybird/Koala or newer) with an SDK matching
  `compileSdk 35` installed.
- The Gradle wrapper (`gradlew`/`gradlew.bat`/`gradle-wrapper.jar`) is
  committed, so `./gradlew` works straight away without opening Android
  Studio first. `local.properties` (the local SDK path) is the one thing
  Studio still generates itself on first open, and isn't committed.
- A JDK 21 install - the project's `gradle-daemon-jvm.properties` has
  Gradle auto-provision one via the `foojay-resolver-convention` plugin
  already wired up in `settings.gradle.kts`, so this shouldn't need any
  manual setup either way.

## Building & running

Open the folder in Android Studio and hit Run, or from the command line:

```powershell
./gradlew assembleDebug
```

## Releasing

Play internal testing: bump `versionCode`/`versionName` in `app/build.gradle.kts`,
`./gradlew bundleRelease` (signed with the upload key from the `DEATHFM_KEYSTORE_*`
lines in `local.properties`; a bundle never includes the wishlist, see below), then
upload `app/build/outputs/bundle/release/app-release.aab` to the internal track with
`node S:/Projects/claude/tools/play-upload.mjs --key C:/Users/lauch/AndroidSigningKeys/play-service-account.json --package com.terraeclectic.deathfm --aab <file>`.

Pushing an annotated tag matching `v*.*.*` triggers
`.github/workflows/build-release.yml`, which builds a debug-signed APK
and attaches it to a GitHub Release:

```powershell
git tag -a v0.2.0 -m "v0.2.0 - ..."
git push origin v0.2.0
```

`.github/workflows/build-check.yml` also builds on every push/PR to
`master`, as a lighter "does this still compile" gate independent of
tagging. Both workflows cache Gradle's dependency/build cache via
`gradle/actions/setup-gradle`.

## Private builds: the like button ("wishlist")

An optional feature that only exists in builds made by the maintainer: a heart on
the player (and a heart button on the Android Auto / notification media controls)
that saves the currently playing radio track - artist, title, album, cover - to a
private server, so albums worth owning can be acquired later. It is **compiled off
in every public/CI build**, because the server's credentials must never ship in a
public APK.

- It switches on only when `local.properties` (git-ignored, next to `sdk.dir`)
  defines `WISHLIST_URL`, `WISHLIST_CF_ACCESS_CLIENT_ID` and
  `WISHLIST_CF_ACCESS_CLIENT_SECRET`. `app/build.gradle.kts` turns those into
  `BuildConfig.WISHLIST_ENABLED` and three string fields; without all three the flag is
  `false`, the strings are empty, `DeathFmApp.wishlist` is `null` and the UI shows no heart.
- **Never publish or share an APK built with those properties set** - the token is inside
  it. The release workflow builds without them (it has no such secrets), so tagged
  releases are unaffected, and any `bundle*` task (the Play `.aab`) compiles the wishlist
  off even when they are set, so the Play build has no heart.
- `wishlist/WishlistRepository.kt` holds the liked set and a queue of changes not yet
  delivered (persisted, latest intent per track wins, oldest-first delivery that stops
  at the first failure), so a like made in a tunnel is sent later. `RemoteWishlistApi`
  does the `POST`/`DELETE /wishlist` calls. The phone UI and the Android Auto button share
  one repository, so the heart is in step on both.
- Android Auto: the heart is a Media3 custom-layout `CommandButton` (`COMMAND_TOGGLE_LIKE`);
  the layout is re-published on every track change and like/unlike because there is no toast
  in a car - the icon itself has to change. The track is snapshotted at the moment of the tap.
  Whether a given head unit shows the button is decided by the car.

## When Cast fails silently
Cast on Android fails with no crash and no visible log. If the picker finds nothing or casting misbehaves, check these first:
1. `MainActivity` is a `FragmentActivity` and its theme has an AppCompat parent: the picker dialog re-resolves the Activity theme, so wrapping only the button is not enough.
2. `NEARBY_WIFI_DEVICES` (`neverForLocation`) is granted on API 33+ (`adb shell cmd appops get <pkg>`); without it the picker says "No devices available".
3. The manifest exports `androidx.mediarouter.media.MediaTransferReceiver`, or the Android 13+ Output Switcher drops routes ("Ignoring invalid provider descriptor: null").
4. The meta-data key is `OPTIONS_PROVIDER_CLASS_NAME`. The wrong key compiles, and `CastContext.getSharedInstance()` throws inside a try/catch.
5. `play-services-cast-framework` and `androidx.mediarouter` match; mismatched versions discard valid routes.
6. `CastPlayer.replaceMediaItem(s)` is really add and remove: call it only when the track changes (a dedicated key, not a data class with timestamps), or every poll rebuffers the receiver.
7. `setStopReceiverApplicationWhenEndingSession(false)` keeps the radio playing without the phone.
8. A new receiver App ID takes a long time to reach a registered test device, even after a reboot: wait rather than debug.
9. Pause with `CastPlayer.pause()/play()`, never `stop()`, which unloads the receiver session.
10. `CastSession.sendMessage` returns `PendingResult<Status>`, not `Task`; it and `setMessageReceivedCallbacks` run on the main thread. Custom `urn:x-cast:` namespaces need no console registration. Open the channel in `onCastSessionAvailable()`.

To see what discovery is doing, add a raw `MediaRouter.Callback` with `CALLBACK_FLAG_REQUEST_DISCOVERY or CALLBACK_FLAG_PERFORM_ACTIVE_SCAN` and `Log.e`, then remove it. `javap` on the AARs answers API questions faster than the docs site.
