# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

YTPlaylistSync is a single-module Android app (Kotlin, XML views) that downloads YouTube playlists as MP3 and keeps them up to date. It runs yt-dlp, ffmpeg and quickjs on the device through [youtubedl-android](https://github.com/yausername/youtubedl-android) (the `io.github.junkfood02` artifacts).

## Commands

Use `gradlew.bat` from PowerShell/cmd, `./gradlew` elsewhere.

```
./gradlew assembleDebug            # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease          # unsigned unless KEYSTORE_FILE and the other signing variables are set
./gradlew lintDebug
./gradlew testDebugUnitTest        # JVM tests
./gradlew testDebugUnitTest --tests "*YtDlpArgumentsTest.shellQuote_protectsQuotes"
./gradlew connectedDebugAndroidTest  # needs a device or emulator
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Downloads can only be checked on a device or emulator with network access. The app needs "all files access"; to grant it without going through the settings screen:

```
adb shell appops set com.marinos33.ytplaylistsync MANAGE_EXTERNAL_STORAGE allow
```

## Releases

A push on `main` runs `.github/workflows/release.yml`. When the `versionName` of `app/build.gradle` has no tag yet, it publishes a GitHub release with the signed APK, so raise `versionName` **and** `versionCode` together. The signing key comes from repository secrets and must stay the same, Android refuses an update signed with another one.

## Build setup

- AGP 9 compiles Kotlin itself: do not add the `org.jetbrains.kotlin.android` plugin. Annotation processing (Hilt, Room) goes through KSP.
- `jniLibs.useLegacyPackaging true` is required: python, ffmpeg and quickjs are executed from the extracted native libs.
- The Sentry Gradle plugin adds the Sentry SDK, which is why it is not listed in the dependencies.

## Architecture

MVVM with Hilt: each screen in `ui/` has a Fragment that renders the `StateFlow`s of its ViewModel. The ViewModels are scoped to the **activity** (`activityViewModels`), so `MainActivity` can hand them links shared from other apps (`sharedLink`) and adding a playlist survives a tab change.

**Downloads belong to `YoutubeDLServiceImpl`, not to the screens.** It is a singleton running them in the `@ApplicationScope` coroutine scope:
- Screens only observe its state: `playlistStates` (one `DownloadState` per playlist id, absent when there is nothing to tell) and `fileState`.
- Results of single files are sent once through `events`, collected only by `MainActivity`. A second collector would steal events.
- Playlists go through a queue that runs two at a time.
- `DownloadForegroundService` downloads nothing: it observes the same state to show the notification and keep the process alive.
- The service itself updates the playlist's "last updated" date, and only when something was downloaded. An empty date means "never synced".

Every download started from the UI goes through `MainActivity.whenDownloadAllowed`, which checks the storage permission and the Wi-Fi only setting.

Rules to keep when touching the service:
- Run every yt-dlp call inside `withYtDlp { }`. It unpacks the binaries and updates yt-dlp first. The update replaces the yt-dlp file, so it only happens when nothing is running, and it is retried on the next call if it failed.
- Every running download needs its own process id, youtubedl-android refuses duplicates.
- Stopping a download means cancelling its coroutine: `runInterruptible` interrupts the thread, and youtubedl-android then kills the process.

**`YtDlpArguments`** holds the Android-free logic, which is what the unit tests cover: folder names, quoting, command splitting, output and error parsing. Playlist names are arbitrary text that ends up in three places with different escaping: a folder name (`playlistFolder`), the `-o` template (`escapeTemplate`) and `--postprocessor-args` (`shellQuote`).

## Behaviors to preserve

- Playlists are saved to `Music/<playlist name>/` with an `archive.txt` that prevents downloading items again (the `use_archive` setting). Changing how the folder is named makes existing users download everything again, hence the legacy folder check in `playlistFolder`.
- The Downloader screen saves to `Download/` and accepts any yt-dlp arguments. As documented in the README, the output path and `--restrict-filenames` are always imposed.
- The Room database falls back to a destructive migration: raising its version without a `Migration` erases the user's playlists. Schemas are exported to `app/schemas`.

## Design

The library is a shelf of record sleeves: each row takes its color from its cover (`CoverColors`) and is itself the progress bar (`SleeveDrawable`). Everything else stays quiet, in two inks swapped by the dark theme.
- Colors are the tokens of `values/colors.xml` and `values-night/colors.xml`, mapped to the Material attributes in `themes.xml`. Use the attributes in layouts.
- `CoverColors` keeps only the hue and a bounded saturation, the lightness is fixed per theme so that text stays readable. Check the contrast on the filled part too when changing it.
- Any window size must work, from the outer screen of a flip phone (360x374dp) to a 1480dp tablet, split screen and folding included:
  - the library gets one more column each time `sleeve_min_width` fits, and the bottom bar becomes a rail from 600dp (`layout-w600dp`);
  - short windows are the hard case: the library header scrolls away with the list, the add button loses its label, and the preview goes beside the text (`layout` is the short version, `layout-h600dp` the tall one);
  - the activity is recreated when the device folds, so keep what the user typed.
  To try a format on an emulator: `adb shell wm density 320`, then `adb shell wm size 720x748` (twice the size in dp), and `reset` both afterwards.
- Texts exist in English and French, keep both `strings.xml` in step.
