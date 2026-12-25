# Silkfin Seerr

An optional Jellyfin server plugin for the signed Silkfin TV client. It adds Discover, calendar and provider filters, request history, status, quality choices and pending request management. The normal Jellyfin library and player work without it.

**Who has access?** This version is for one trusted administrator using one TV. Both the Jellyfin admin permission and the configured user and device IDs must match. The client must identify itself as Silkfin. Device and client IDs add pairing checks. Authentication still relies on the Jellyfin session. Anyone using that signed-in TV can act as the configured Seerr account, see its request queue and approve, decline or cancel pending requests. Use a server and TV you control. The plugin has no library removal, download cleanup or direct Radarr controls.

## Series and episode scores in 2.3.2

Series pages request Rotten Tomatoes scores through Seerr using the show title and first air year. The episode guide includes separate TMDB scores when the show, season, episode number and episode ID match. Episode-specific `Tomatometer: 85%` and `RT Audience: 91%` metadata tags also work. The app never copies show ratings onto an episode.

For optional TV IMDb scores, set the Jellyfin process environment variable `SILKFIN_IMDB_RATINGS` to an absolute path to a local UTF-8 TSV file. Supply one IMDb title ID and one rating from 0 to 10 separated by a tab, without a header. Use positive ratings only. Keep the file readable only by the service and its administrator, limit it to 4 MiB, and replace it atomically when updating. Restart Jellyfin when adding the variable. File refreshes need no restart.

The paired client can query any ID in that file in batches of up to 64. Include only IDs intended for that client. The plugin does not fetch or distribute a dataset. If you use [IMDb's non-commercial datasets](https://developer.imdb.com/non-commercial-datasets/), follow their terms and prepare your own local subset. Without the file these lookups return no scores. Movie ratings continue to work independently.

## Movie scores in 2.3.1

When you open movie details, Silkfin can ask Seerr for the IMDb rating and the Rotten Tomatoes critic and audience percentages. Seerr may send the movie title, release year or identifier to its ratings providers. The companion checks the IMDb title link against the available IMDb ID and requires an exact title and year match for Rotten Tomatoes. It skips uncertain scores.

The lookup is optional and has a 1.5-second timeout. Older clients skip it. The 2.1 companion still supports Discover without the extra ratings.

## Discover and Activity in 2.1

- **Streaming** shows popular releases by provider and region. **Filters** adds release decade, original language and runtime. These use the catalog available to Seerr.
- **My seasons** checks up to ten library series per page. Opening the tab sends their TMDB IDs through Jellyfin to Seerr. The TV uses a five-minute in-memory cache for previews and reloads current permissions when opening a series. A future premiere is informational. Requests cover whole seasons that have started airing.
- **Activity** filters the full Seerr history by completion, processing or failure in pages of 50. The 2.0 plugin filters only the visible page.
- **Request details** show remaining bytes for one active file and estimate its average speed from the remaining time. Seerr can also report a queued, paused, stalled or failed transfer or a pending import. Unknown states stay blank. The plugin drops raw messages, downloader identifiers and file paths.
- **Calendar → Coming to your library** combines open requests with upcoming premieres for your library series. Select **More shows** or **More requests** to check another page. Release dates come from the catalog. Imports can take longer.
- **Home** can show up to twelve newly available titles matched by type, TMDB ID and year against the latest 250 Jellyfin movies and series. Collection and episode lookups use TMDB IDs through Seerr. Episode dates are for reference. Seerr accepts season requests only.
- The optional TV PIN protects management dialogs on the device. Keep Jellyfin and Seerr access controls in place.

## Before installing

- The release DLL targets **Jellyfin Server 12.4.0** and .NET 10. Check your server version first. The TV client's minimum server version does not guarantee plugin compatibility.
- Connect the release APK to Jellyfin first. Use the authenticated Jellyfin Sessions API on the server to find the matching active Silkfin session. Copy its UserId and DeviceId privately. Do not share session dumps.
- Configure Seerr and its default movie and TV services. Silkfin supports standard requests including quality profiles on that service. It does not create separate 4K requests.

## Configure the server

1. Download [Silkfin.Seerr.zip](https://github.com/sb3ku/silkfin/releases/download/v2.3.2/Silkfin.Seerr.zip) and compare its SHA-256 with the release checksum. Extract only Silkfin.Seerr.dll and meta.json into a new Silkfin.Seerr_2.3.1.0 folder under Jellyfin's plugins directory. Ensure Jellyfin can read them.
2. Store a JSON file outside the plugin and web directories. Replace each placeholder privately. Use an HTTPS base URL for Seerr without the API suffix. Plain HTTP is accepted only for loopback. Redirects are disabled.

   ```json
   {
     "SeerrUrl": "https://seerr.example.org",
     "SeerrKey": "<Seerr API key>",
     "UserId": "<Jellyfin administrator UUID>",
     "DeviceId": "<exact Silkfin device ID>"
   }
   ```

3. Set the Jellyfin process environment variable `SILKFIN_CONFIG_FILE` to the file's absolute path. Restrict access to the service account and administrator. For systemd you can instead supply `LoadCredential=silkfin.json:/path/to/protected/file` in a Jellyfin service drop-in. Only the path goes into the environment. Never put the key in the app, source tree, service command or support report.
4. Restart Jellyfin during an idle period, verify the plugin is active and reopen Silkfin. Discover should appear below Search. Check a provider and region, then open Requests without submitting a title. Unpaired accounts must remain unable to use the plugin.

If the menu is missing, verify the version, configuration path, service permissions, pairing and Seerr connection. Use a trusted certificate for HTTPS. Restart Jellyfin after any configuration change. To remove the plugin, remove its folder and credential reference with Jellyfin stopped, then restart. Revoke a compromised key in Seerr.

## Build and test

Use .NET 10 and a local copy of Jellyfin Server 12.4.0's managed assemblies. From this directory run

```sh
dotnet run --project tests/Tests.csproj -c Release
JELLYFIN_BIN=/path/to/jellyfin/bin dotnet build Silkfin.Seerr.csproj -c Release
```

The tests use an in-memory HTTP handler. They do not need a real key or change any requests. The release includes the DLL and plugin metadata only. The companion is distributed under the repository's [GPL v2 license](../LICENSE).
