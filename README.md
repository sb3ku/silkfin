<div align="center">
  <img src="docs/images/silkfin.svg" width="300" alt="Silkfin">
  <p><strong>An independent Android TV client for Jellyfin</strong></p>
  <p>
    <a href="https://github.com/sb3ku/silkfin/releases/latest/download/silkfin.apk"><strong>Download signed APK</strong></a> &nbsp; · &nbsp;
    <a href="#install-on-your-tv">Install on your TV</a> &nbsp; · &nbsp;
    <a href="https://github.com/sb3ku/silkfin/releases">Release notes</a>
  </p>
</div>

![Drive movie page with title artwork, format badges, playback controls and the cast in focus](docs/images/film.png)

Silkfin brings the film artwork forward and keeps the controls close. Pick a genre from the sidebar, browse the cast, check the audio mix or jump to a chapter with the same remote you use for playback.

Built on [Jellyfin for Android TV 0.20.2](https://github.com/jellyfin/jellyfin-androidtv/tree/v0.20.2). Silkfin is an independent fork. You bring your own Jellyfin server and media.

[Explore the gallery and installation guide](https://sb3ku.github.io/silkfin/) · [Release history](CHANGES.md)

## New in 2.0.0

1. **Find your place in a collection.** Open a film’s Timeline to see the series in release order, what you’ve finished and what to play next. The charcoal and ivory interface picks up subtle tones from the artwork.
2. **Make Home yours.** Pin, hide and reorder rows for each profile. Hold OK on Continue Watching to restart, mark watched or hide a title on this TV without losing your position. Try New Episodes, Rediscover or Surprise Me by genre and runtime.
3. **Catch a missed line.** Choose **More → What did they say?** to replay ten seconds with temporary captions when a compatible track is available. Adjust subtitle timing, set a sleep timer and inspect video delivery, bitrate and buffer. Up Next checks for episode gaps before autoplay.
4. **Follow requests.** With the [optional Seerr companion](companion/), filter by decade, runtime and language. Browse provider highlights, check **My seasons** for missing and upcoming seasons, and open **Activity** for progress and time estimates when available.
5. **Share the TV.** Choose a profile picture, hide unwatched episode previews and set a six-digit TV PIN for sensitive actions. Kids mode locks Silkfin to an existing restricted Jellyfin user. Jellyfin controls which media that user can access.
6. **Keep browsing smoothly.** Silkfin loads nearby artwork ahead of time and remembers the selected Home card by title ID. Under **Settings → Silkfin**, turn on Reduce motion or switch off adaptive colors.

**First time sharing a TV?** In **Settings → Silkfin**, create a PIN before handing over the remote. It protects requests, deletion controls and login settings. For Kids mode, use a separate Jellyfin account with parental or library restrictions, no administrator access and no deletion rights. Enter the PIN again to exit. Your server enforces library access. Other TV apps and system search have their own settings.

## What changes from the stock app?

| On the TV | In Silkfin |
| --- | --- |
| **Finding a film** | Libraries move into a collapsible sidebar. A second drawer opens genres beside it, keeping the artwork in view. |
| **Picking up a series** | Continue Watching keeps one unfinished episode per show. The most recently played episode gets the spot. Switch seasons right on the series page. |
| **Deciding what to watch** | The TV uses your playback history, shared genres and community ratings to suggest titles from your own library. |
| **Checking a movie** | Cast, chapters, similar films and file details share one screen. Check the codec, HDR format, bitrate or audio channels before pressing Play. |
| **Finding a scene** | A seven-frame strip shows where you’re seeking. It uses Jellyfin Trickplay, with chapter artwork as a fallback when available. |
| **Reading subtitles** | Adjust text size, color, outline and position during playback. Picture subtitles and text burned into the video keep their original appearance. |

<table>
<tr>
<td width="50%"><a href="docs/images/similar.png"><img src="docs/images/similar.png" alt="Similar films in a horizontal row below Drive"></a></td>
<td width="50%"><a href="docs/images/formats.png"><img src="docs/images/formats.png" alt="The Details tab shows resolution, Dolby Vision, HDR10 and Dolby Atmos"></a></td>
</tr>
<tr>
<td><strong>Similar Movies</strong><br>Explore related titles without leaving the film.</td>
<td><strong>Details</strong><br>See what’s in the file before you play it.</td>
</tr>
</table>

## Artwork that fits the title

Silkfin uses the title logo from your server when it’s available. For titles without one, the TV renders lettering locally using bundled fonts. It leaves your library files alone.

![La La Land with its original title artwork over a full-width backdrop and cast portraits](docs/images/artwork.png)

*TV captures from development builds. The earlier “More Like This” tab is now called “Similar Movies”. Artwork, chapter images and technical details depend on your server’s metadata. Playback support depends on your TV, audio equipment and server.*

## Install on your TV

You’ll need **Android TV or Google TV running Android 6.0 or later**, a remote and an account on **Jellyfin Server 10.11 or later**. The interface is in English. A regular user account is enough.

1. Download [silkfin.apk](https://github.com/sb3ku/silkfin/releases/latest/download/silkfin.apk) from [Releases](https://github.com/sb3ku/silkfin/releases). Each release includes a SHA-256 checksum.
2. Transfer the APK to your TV and open it with a file manager. If prompted, allow that file manager to install apps, then turn the permission off after installation.
3. Open **Silkfin**, select your server or enter its address, and sign in. Use HTTPS for remote connections.

**Updating from 1.1.0 onward?** Home checks GitHub once a day. Choose **Settings → Updates** for manual checks, downloads and the daily check switch. Silkfin verifies the release digest, package name, version and signing certificate. Android asks before installing. If you grant Silkfin permission to install apps, you can revoke it after updating.

**Updating from Reelshade or 1.0.1?** Install Silkfin over your current GitHub build to keep your sign-in and settings. The Android package (`io.github.sb3ku.reelshade`) and signing certificate are unchanged. You can keep the official Jellyfin app installed alongside Silkfin.

<details>
<summary>Install with Android platform tools</summary>

On an authorized device, run the following from the directory containing the APK and checksum.

```sh
shasum -a 256 -c SHA256SUMS
adb install -r silkfin.apk
```

</details>

## What’s included

- **Standard Jellyfin** handles sign-in, library access, playback and watched state. For seek thumbnails, enable Trickplay or chapter image extraction on the server.
- **Optional Seerr integration** requires the [server companion](companion/) and one paired Jellyfin administrator. The provided DLL targets Jellyfin Server 12.4.0. Its API key stays on your server. The companion can create requests and manage pending approvals and cancellations. It has no movie removal or download cleanup endpoints.
- **Metadata** comes from your server. IMDb and Rotten Tomatoes badges need explicitly attributed ratings. Unattributed values use a star or Critics label. The paired companion can supply TMDB ratings. Trailer links may require another TV app.
- **Crash reporting** and log inclusion are on by default. Reports go to the configured Jellyfin server. Logs can contain playback details and filenames. Change both options under **Settings → Crash reporting**. See [data and privacy](docs/privacy.md).

## Build from source

Use JDK 21, the Android SDK with platform 37 and the included Gradle wrapper. Set `ANDROID_HOME` to your SDK directory or configure `local.properties` in Android Studio.

```sh
git clone https://github.com/sb3ku/silkfin.git
cd silkfin
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. For a release build, run `./gradlew :app:assembleRelease :app:bundleRelease`. Release artifacts are unsigned unless you supply your own signing configuration. A locally signed build with a different certificate cannot update the GitHub APK in place.

## Credits and support

Report Silkfin issues [here](https://github.com/sb3ku/silkfin/issues). Include your app and server versions, TV model and steps to reproduce. Remove server addresses, tokens and personal details from logs and screenshots.

Silkfin is built on the work of the [Jellyfin Android TV contributors](https://github.com/jellyfin/jellyfin-androidtv/graphs/contributors). It is maintained independently and has no official affiliation with the Jellyfin project.

The source is distributed under the [GNU GPL v2](LICENSE). See [changes from upstream](CHANGES.md) and [font licenses](app/src/main/assets/licenses). Film artwork and likenesses in the interface examples belong to their respective rights holders. No movies, subscriptions or streaming rights are included.
