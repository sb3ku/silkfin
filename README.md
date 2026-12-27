<div align="center">
  <img src="docs/images/silkfin.svg" width="300" alt="Silkfin">
  <p><strong>An independent Android TV client for Jellyfin</strong></p>
  <p>
    <a href="https://github.com/sb3ku/silkfin/releases/latest/download/silkfin.apk"><strong>Download signed APK</strong></a> &nbsp; · &nbsp;
    <a href="#install-on-your-tv">Install on your TV</a> &nbsp; · &nbsp;
    <a href="https://github.com/sb3ku/silkfin/releases">Release notes</a>
  </p>
</div>

![Spotlight Mode with Drive artwork, ratings and one Play button](docs/images/spotlight.png)

Silkfin brings the film artwork forward and keeps the controls close. Pick a genre in My Library, browse the cast, check the audio mix or jump to a chapter with the same remote you use for playback.

Built on [Jellyfin for Android TV 0.20.2](https://github.com/jellyfin/jellyfin-androidtv/tree/v0.20.2). Silkfin is an independent fork. You bring your own Jellyfin server and media.

[Explore the gallery and installation guide](https://sb3ku.github.io/silkfin/) · [Release history](CHANGES.md)

## New in 2.6.4 · Smoother sidebar transitions

- **Discover** keeps the feature and collection artwork on screen when you enter from the sidebar. After checking your access, Silkfin reuses fresh results and draws the visible rows first.
- **Movies and TV Shows** keep the backdrop at the same scale. The first poster row draws before the preview lifts, and the library shortcut stays in place during the slide.
- **My Library** opens the History grid you were just looking at. Back returns to the sidebar without reloading the same covers.
- **Search** expands from its sidebar preview with space reserved for voice search on supported devices. Reduce Motion skips these transitions.

On first entry, the preview can pause briefly while the TV prepares the section. After a long hover or a change of account, the app may need fresh results.

## New in 2.6.3 · Smoother first visit

- **Movies and TV Shows** keep the preview still while the first row gets ready. The row that slides into place already responds to your remote.
- **The first poster** arrives already highlighted. Moving to another title still gives you the subtle focus zoom. The extra full-screen fade is gone.
- **Fast navigation** still opens the highlighted library with Right or OK. Older previews refresh before you browse, and Reduce Motion skips the slide.

The first library visit after installation can still pause briefly while Android prepares the screen. If you press Right twice immediately, the second press may arrive before the first poster has focus.

## New in 2.6.2 · Smoother section changes

- **Movies and TV Shows** reuse the preview you see in the sidebar. Press Right or OK and the poster row slides into place while the library opens.
- **Sidebar controls** keep their full shape while the panel opens. Silkfin no longer resizes every label and button on every frame.
- **Artwork** draws once on Home and library screens, reducing work on the TV. Reduce Motion still skips the slide.

## New in 2.6.1 · Smoother library entry and longer Discover rows

- **Movies and TV Shows** keep the backdrop in place as you enter from the sidebar. Silkfin reuses a fresh first page from the same library and profile. Press Right or OK to enter.
- **Discover** lets you scroll past the first screen of movies, shows and ranked picks. Near the end of a row, Silkfin loads a second page when available. Choose **View all** to keep browsing in the full grid.
- **Remote navigation** keeps your place in each row as you move Up and Down. Returning to a row restores the selected title.

## New in 2.6 · A new player and faster shortcuts

Pause a film or episode to try the new player. Play sits between the ten-second controls, chapter information stays on the left, and subtitles, audio and playback settings sit together on the right.

- **Replay dialogue.** Tap Rewind for ten seconds. Hold OK on Rewind to replay with captions. Silkfin keeps your chosen track or temporarily uses an available track when captions are off. Without a compatible track it just replays. Nothing downloads.
- **Pause and seek.** Restart asks first, with Cancel selected. Next episode names the next playable episode when the queue has one. The selected time sits above the center preview. Back cancels the seven-second Play next countdown.
- **Browse with the remote.** Hold OK on a poster for Details and saving options. Continue Watching also lets you hide a title without losing your place. The shortcut menu has no deletion controls.
- **Explore collections.** Open Collection from a matching movie, or choose View all at the end of the collection row in Discover. Resume an unfinished film first, then move to the next unwatched one.
- **Continue Watching.** Each series has one card. An unfinished episode takes priority. When you finish it, the card can change to Next up.
- **Ready to watch.** With the optional paired Seerr companion, open My Library to find completed requests that match playable items in Jellyfin. Saved titles are marked On My List. Multiple editions stay together.

The existing six sidebar destinations, spoiler controls and hold-to-confirm safeguards remain in place. The companion is unchanged.

## New in 2.5 · From Home to the next episode

Silkfin 2.5 makes the TV remote easier to follow from the first poster to the next episode.

- **Startup**. The ivory ribbons and gold accent settle into one wordmark. Reduce Motion shows the finished logo immediately.
- **Navigation**. Pause on a sidebar entry to preview it. Press Right or OK to enter. A new direction takes priority over an unfinished preview or focus restore.
- **Home**. Play or Resume, More Info and Favorites stay together. The featured controls include Tonight’s Pick under the shuffle icon. The default rotation can include a different unwatched film each day. Continue Watching puts the title above the time remaining.
- **Movies**. Opening details keeps matching artwork in view. Choose More → Full synopsis for the complete description. Focus a cast member to see their name and role together.
- **TV shows**. The first visit follows Resume or Next Up. Choose a season beside Episodes. Your selection stays in place when you return. Checks mark finished episodes and thin bars show partial progress.
- **Discover**. Browse a wider featured image, follow download progress beside Requests and open Activity inside Requests. Returning from View all restores a poster on the same shelf.
- **Player and menus**. Playback menus leave space for subtitles and keep the pause shading clear of the dialogue. Search, My Library and the profile menu share the charcoal panels and ivory focus treatment. Reduce Motion also applies to the voice search indicator.

## New in 2.4.2 · Smoother library switching

Use **Up** and **Down** in the sidebar to preview a section. Press **Right** or **OK** to enter it. **Back** closes the sidebar and keeps you on your original page. When you switch between Movies and TV Shows, the preview stays in view while the new shelf loads. The focus outline also fits around the full Cast & Crew and season tabs.

## Spotlight Mode

Leave Home idle for 20 seconds to see the selected title fill the screen. **OK** uses the action shown. Press **Back** or an arrow to return to the same selection. You can turn Spotlight Mode off in **Settings → Silkfin**.

- Larger title artwork and a soft glow follow the selected film. Your ratings help sort Hidden Gems and similar picks.
- Movie pages use the full screen. Choose **Play** or **Resume** immediately, or open **More** for trailers, favorites and other actions.
- In Discover, open **Movies** or **TV Shows** to jump straight to posters. **For You** keeps recommendations and collections together.
- A compact **Play next** button fills during marked final credits. Press **OK** to advance or **Back** to cancel for that episode.

## New in 2.3.2 · TV and episode ratings

- **Compare episodes** — Move across a season and the header follows the highlighted episode. Go back to the tabs to see the series scores again. Spoiler protection also hides ratings for unwatched episodes.
- **See each source** — The stacked TMDB logo, IMDb label and separate Rotten Tomatoes critic and audience scores appear when available. Only titles with a confirmed award show RT Certified.
- **Optional TV ratings** — [Set up the companion](companion/) for series ratings and TMDB episode scores. IMDb scores for TV use an optional local lookup. Individual episodes never inherit show scores.

## New in 2.3.1 · Simpler navigation and movie ratings

- **Discover** — Scroll across each row. **View all** comes last and opens the complete grid. Up and Down keep your place in each row.
- **Ratings** — See separate audience and critic scores on Home, movie details and Discover where available. The optional companion adds IMDb and both Rotten Tomatoes scores alongside TMDB. Scroll through previews without a new lookup for every poster.
- **Sidebar** — Home, Search, Discover, Movies, TV Shows and My Library are the defaults when available. Find Favorites, Genres, Surprise Me and other libraries in **My Library**. Existing custom layouts carry over. Choose **Settings → Silkfin → Sidebar → Reset → Save** to use the new defaults.

## New in 2.3 · Remote shortcuts

- **Continue Watching** — Press **OK** to resume a movie or episode with a single playable version. Hold **OK** for **Details**, **Play from start**, **Mark watched** or **Remove from row**.
- **Player** — With controls hidden, press **Up** for the timeline or **Down** for **Subtitles**. If only audio is available, **Down** opens **Audio**. When both tabs appear, press **Left** for subtitles and **Right** for audio.
- **Discover** — Move straight between posters with **Up** and **Down**. Each row remembers your place and includes **View all**. When only one title matches across Jellyfin and Seerr, search highlights it.
- **Movie requests** — Check **Quality**, then press **OK** on **Request**. The download may start immediately. Series still have a confirmation step. Your TV PIN still applies.

## New in 2.2 · Find subtitles during playback

1. Choose **Subtitles → Search online** and pick a language, even if the video has no subtitle tracks. In 2.3, repeat your search with a shortcut such as **Find English** or choose **Other languages**.
2. Use a saved track or look for **File match**. Results can also show frame rate, SDH, forced subtitles and translation details.
3. Press **OK** on **Download & use** to save the track for everyone who can watch the video. In 2.3, use **Check again** to verify the save or **Retry applying** to switch tracks without another download.

**Server setup.** Configure a subtitle provider in Jellyfin. For [Open Subtitles](https://jellyfin.org/docs/general/server/plugins/open-subtitles/), sign in once in the server plugin with your OpenSubtitles.com username and password. Use the username even if you normally sign in with email. There’s no provider login on the TV. Available languages and download limits depend on your provider.

For read-only media, turn off **Save subtitles into media folders** in the Jellyfin library settings. Make sure Jellyfin can write to its metadata directory.

**Who can search?** Jellyfin administrators and users with subtitle management permission can search on the primary version of a movie or episode. Kids mode hides online search. If you set a TV PIN, Silkfin asks for it before downloading.

## New in 2.1

**2.1.1** fixes history and list loading and improves settings contrast. The companion stays at 2.1.0.

1. **Find a film for tonight.** Choose a mood and a runtime in Tonight’s Pick. Home uses recent viewing and your ratings. Pin films to the full-screen banner, choose its source or let it rotate.
2. **Follow a story.** See viewing dates, episode gaps and upcoming premieres. Browse available and missing films together with the companion. Story order appears for recognized Middle-earth and Star Wars films or collections with complete, unique `Story order: N` tags.
3. **Pick up where you left off.** New profiles rewind five seconds on resume. Silkfin remembers audio mixes per series, updates playback info live and offers automatic night sound from 22:00 to 07:00. A credits prompt can preview the next consecutive episode.
4. **Track requests.** The [optional Seerr companion](companion/) adds full-history filters, a library calendar, transfer details and a Ready to watch row. Speed is estimated from remaining bytes and time. Episode gaps open a whole-season review.
5. **Make a profile yours.** Use My Library for viewing history, custom lists, ratings and hidden suggestions. Choose an accent and spacing, then reorder or hide sidebar items.
6. **Browse with fewer interruptions.** Home rechecks recent feature IDs and loads the first backdrop before other artwork. Charcoal panels, focus transitions and optional ambient artwork keep the controls readable.

**Cinema Mode** is off by default. In **Settings → Silkfin → Cinema Mode & sound**, enable a short introduction with title artwork and format badges. Add a local trailer if you like. Press OK to skip or Back to cancel. Resumes go straight to playback. On fresh movie starts the introduction replaces server pre-rolls.

## What changes from the stock app?

| On the TV | In Silkfin |
| --- | --- |
| **Finding a film** | Open Movies or TV Shows from the sidebar. Choose My Library → Genres to browse by genre. |
| **Picking up a series** | Continue Watching keeps one card per show and follows it from Resume to Next up. Switch seasons right on the series page. |
| **Deciding what to watch** | The TV uses your playback history, shared genres and community ratings to suggest titles from your own library. |
| **Checking a movie** | Cast, chapters, similar films and file details share one screen. Check the codec, HDR format, bitrate or audio channels before pressing Play. |
| **Finding a scene** | A seven-frame strip shows where you’re seeking. It uses Jellyfin Trickplay, with chapter artwork as a fallback when available. |
| **Reading subtitles** | Adjust text size, color, outline and position during playback. DVD and PGS captions move clear of the controls when rendered by the player. Subtitles burned into the video cannot move. |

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
grep '  silkfin.apk$' SHA256SUMS | shasum -a 256 -c -
adb install -r silkfin.apk
```

</details>

## What’s included

- **Standard Jellyfin** handles sign-in, library access, playback and watched state. For seek thumbnails, enable Trickplay or chapter image extraction on the server.
- **Optional Seerr integration** requires the [server companion](companion/) and one paired Jellyfin administrator. The [2.3.2 archive](https://github.com/sb3ku/silkfin/releases/download/v2.3.2/Silkfin.Seerr.zip) targets Jellyfin Server 12.4.0. Its API key stays on your server. The companion can create requests and manage pending approvals and cancellations. It has no movie removal or download cleanup endpoints.
- **Metadata** comes from your server. IMDb and Rotten Tomatoes labels need explicitly attributed ratings. Unattributed values use a star or Critics label. The paired companion can supply TMDB and IMDb scores along with Rotten Tomatoes critic and audience percentages. Opening movie, series or episode details can trigger a Seerr lookup. This product uses the TMDB API but is not endorsed or certified by TMDB. Trailer links may require another TV app.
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
