# Reelshade data and privacy

This page describes the Android TV app distributed at [sb3ku/reelshade](https://github.com/sb3ku/reelshade) in version 1.0.0. Updated 24 December 2026.

## Connecting to Jellyfin

You choose the Jellyfin server. The app can discover servers on your local network. When you sign in, it sends authentication information to the server you select. The TV can remember server addresses, accounts, preferences and access tokens so you can return without entering your password each time. Android backup and device transfer can include saved server and user information and preferences.

Your server receives library queries, searches, playback activity, device information and changes you make to your library. The server administrator controls server logs, access and retention. Use a server you trust. HTTP connections can expose your traffic. Use HTTPS when connecting remotely.

## What stays on the TV

Reelshade uses the library and watch history it retrieves from your server to rank suggested titles on the TV. It can cache artwork and store local settings. When Android TV recommendations or system search are enabled, titles and artwork can appear outside the app. Consider other viewers if you share the TV.

## Diagnostics

Crash reporting and inclusion of logs are enabled by default. Reports go to your configured Jellyfin server. They can include the time of the crash, app and device information, error details and log entries that mention filenames, server information or recent playback. Your server administrator may be able to read these reports.

Under **Settings → Crash reporting**, switch off **Include logs** to limit the report or **Send crash reports to server** to disable it. You can also choose to send a separate playback capability report to your server for troubleshooting.

## Other services

Voice search uses your device’s configured speech service. Opening a trailer, browser link or external video player shares the requested address or playback information with the selected app. Its own terms apply.

When signed in as an administrator, Reelshade can check the selected server for an optional companion plugin. A paired installation can contact additional services through the plugin and load external images. This distribution includes no server plugin or service credentials.

## Your choices

Sign out when you finish on a shared device. Clear Reelshade’s app storage in Android settings to remove its local data. Clearing local data leaves your server account and viewing history intact. Contact the server administrator about server-side records and session revocation.

For questions about this app, open a [Reelshade issue](https://github.com/sb3ku/reelshade/issues). Issues are public. Keep account information, server addresses, credentials and unredacted logs private.
