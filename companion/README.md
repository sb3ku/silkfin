# Silkfin Seerr

An optional Jellyfin server plugin for the signed Silkfin TV client. It adds Discover, calendar and provider filters, request history, status, quality choices and pending request management. The normal Jellyfin library and player work without it.

**Who has access?** This version is for one trusted administrator using one TV. Both the Jellyfin admin permission and the configured user and device IDs must match. The client must identify itself as Silkfin. Device and client IDs add pairing checks. Authentication still relies on the Jellyfin session. Anyone using that signed-in TV can act as the configured Seerr account, see its request queue and approve, decline or cancel pending requests. Use a server and TV you control. The plugin has no library removal, download cleanup or direct Radarr controls.

## Discover and Activity in 2.0

- **Streaming** shows popular releases by provider and region. **Filters** adds release decade, original language and runtime. These use the catalog available to Seerr.
- **My seasons** checks up to ten library series per page. Opening the tab sends their TMDB IDs through Jellyfin to Seerr. The TV uses a five-minute in-memory cache for previews and reloads current permissions when opening a series. A future premiere is informational. Requests cover whole seasons that have started airing.
- **Activity** groups each request page by status. During downloads, the client displays an estimated time remaining only when Seerr provides a usable estimate. The plugin omits downloader identifiers and file paths.
- The optional TV PIN protects management dialogs on the device. Keep Jellyfin and Seerr access controls in place.

## Before installing

- The release DLL targets **Jellyfin Server 12.4.0** and .NET 10. Check your server version first. The TV client's minimum server version does not guarantee plugin compatibility.
- Connect the release APK to Jellyfin first. Use the authenticated Jellyfin Sessions API on the server to find the matching active Silkfin session. Copy its UserId and DeviceId privately. Do not share session dumps.
- Configure Seerr and its default movie and TV services. Silkfin supports standard requests including quality profiles on that service. It does not create separate 4K requests.

## Configure the server

1. Download [Silkfin.Seerr.zip](https://github.com/sb3ku/silkfin/releases/download/v2.0.0/Silkfin.Seerr.zip) and compare its SHA-256 with the release checksum. Extract only Silkfin.Seerr.dll and meta.json into a new Silkfin.Seerr_2.0.0.0 folder under Jellyfin's plugins directory. Ensure Jellyfin can read them.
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
