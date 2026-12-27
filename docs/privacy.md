# Silkfin data and privacy

This page describes the Android TV app distributed at [sb3ku/silkfin](https://github.com/sb3ku/silkfin) in version 2.6.1. Updated 27 December 2026.

## Connecting to Jellyfin

You choose the Jellyfin server. The app can discover servers on your local network. When you sign in, it sends authentication information to the server you select. The TV can remember server addresses, accounts, preferences and access tokens so you can return without entering your password each time. Android backup and device transfer can include saved server and user information and preferences.

Your server receives library queries, searches, playback activity, device information and changes you make to your library. The server administrator controls server logs, access and retention. Use a server you trust. HTTP connections can expose your traffic. Use HTTPS when connecting remotely.

## What stays on the TV

Silkfin uses the library and watch history it retrieves from your server to rank suggested titles on the TV. It can cache artwork and store local settings. The TV stores custom lists, ratings, dismissed titles, pinned items, sidebar choices, selected audio mixes and recent featured IDs per profile. Your ratings stay on the TV. Home rechecks featured IDs with Jellyfin and may preload the next backdrop. When Android TV recommendations or system search are enabled, titles and artwork can appear outside the app. Consider other viewers if you share the TV.

Spotlight Mode uses the selected item and its artwork on the TV. The inactivity timer runs locally. Pausing on a sidebar item can load its artwork and listings. Discover previews use the same companion connection as the Discover page. Scrolling near the end of a row can request another page of titles. Opening the Streaming tab loads provider icons from the same TMDB image service as Discover posters.

Home layout, hidden Continue Watching entries, chosen avatars, spoiler settings and motion preferences are local to the TV. Hiding a title keeps the server’s playback position. Marking it watched updates Jellyfin.

The optional PIN is verified locally with an Android Keystore key. Silkfin stores a verifier, failed attempt count, retry time and, in Kids mode, the locked server and profile identifiers. It does not send the PIN to Jellyfin or Seerr. This lock only applies inside Silkfin, and clearing app data removes it along with saved sign-ins. Keep parental restrictions on the Jellyfin account and review Android TV search and recommendations separately.

## Online subtitles

Choosing a language in **Search online** or using a shortcut such as **Find English** sends the video identifier and language to your Jellyfin server. Silkfin stores the last language name and code on this TV for your profile. Jellyfin may send the requested language, title, episode details, file name or file hash to its configured subtitle providers. Provider credentials stay on the server. Server and proxy logs may include request URLs with video and subtitle identifiers.

Pressing **OK** on **Download & use** asks Jellyfin to fetch the chosen track without a separate review screen. Anyone who can watch that video can use the saved track. Clearing Silkfin’s local data leaves the subtitle on the server. **Check again** and **Retry applying** read track information from Jellyfin without requesting another download.

## Diagnostics

Crash reporting and inclusion of logs are enabled by default. Reports go to your configured Jellyfin server. They can include the time of the crash, app and device information, error details and log entries that mention filenames, server information or recent playback. Your server administrator may be able to read these reports.

Under **Settings → Crash reporting**, switch off **Include logs** to limit the report or **Send crash reports to server** to disable it. You can also choose to send a separate playback capability report to your server for troubleshooting.

## Other services

Voice search uses your device’s configured speech service. Opening a trailer, browser link or external video player shares the requested address or playback information with the selected app. Its own terms apply.

When signed in as an administrator, Silkfin can check the selected server for the optional [Seerr companion](../companion/). Only the paired account and device can use the integration. The server sends Seerr the search terms, catalog filters, title identifiers for ratings, and request details needed for those actions. Opening a movie or series page can trigger a Seerr lookup for a TMDB score. For movies and shows, the companion can ask Seerr to look up the title and release year through the Rotten Tomatoes search service. Movie ratings can send a movie identifier through the Radarr IMDb proxy. Scrolling through posters does not trigger these lookups. The app keeps scores for up to 64 movies and shows in memory, keyed by server, profile, media type, TMDB ID and year. It also keeps scores for up to 256 episodes per app process, keyed by server, profile and Jellyfin item ID. Seerr can query its configured services. The TV can download artwork from image.tmdb.org, which receives the image path and connection information. Service keys stay on your server. Other viewers using your signed-in TV can see request history. Setting a TV PIN protects new requests and management actions. My seasons sends matching series identifiers through the companion to check availability. Activity can refresh request state, progress and remaining time while open.

Opening a season or episode can send episode IMDb IDs to your paired Jellyfin server. The companion checks an optional local file supplied by the administrator. It sends no episode IDs to IMDb. For TMDB episode ratings, the companion requests a season guide through Seerr using the series identifier and season number.

For a new movie, **Request** sends the selected quality profile with the request and may start a download immediately. A configured TV PIN still applies. Series requests still require confirmation.

The optional library calendar, episode gaps and collection guide can fetch series, season and movie details by TMDB ID through your companion and Seerr. The Ready to watch row matches completed requests with recent library additions.

Continue Watching combines the current profile’s resume items, next episodes and recent completed episodes from Jellyfin. Replay uses available subtitle tracks without starting an online search. Ready to watch checks completed requests against the current profile’s Jellyfin library, including season availability, before listing matches.

Silkfin keeps My List (including available ratings for saved titles), per-series track preferences and an availability snapshot on the TV. While Home is open it can refresh the latest 50 requests to announce newly available titles. The snapshot contains request identifiers associated with the profile. The normal Jellyfin library works without Seerr. Muted trailer previews are off by default. When enabled they stream local trailers from your Jellyfin server.

## Updates

The GitHub build checks api.github.com for the latest public release on Home at most once per 24 hours. Turn off daily checks under **Settings → Updates**. A manual check also contacts GitHub. Downloading an update contacts GitHub and its release asset host. These services receive your network address and ordinary HTTP client information. Silkfin sends no Jellyfin credentials, library content or account identifiers in these requests.

The app caches update metadata and a verified APK locally. Only an explicit install action opens the Android installer. You control installation permission in Android settings.

## Your choices

Sign out when you finish on a shared device. Clear Silkfin’s app storage in Android settings to remove its local data. Clearing local data leaves your server account and viewing history intact. Contact the server administrator about server-side records and session revocation.

For questions about this app, open a [Silkfin issue](https://github.com/sb3ku/silkfin/issues). Issues are public. Keep account information, server addresses, credentials and unredacted logs private.
