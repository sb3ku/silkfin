# Silkfin 1.0.1

24 December 2026. Reelshade is now **Silkfin**. This update introduces the folded-ribbon S, a new launcher icon and TV banner, and matching artwork in navigation and sign-in. Settings, diagnostics and the source and privacy links now use the Silkfin name.

Install the signed APK over Reelshade 1.0.0. The package and signing certificate stay the same so your existing profile and settings carry over. The original source notices refer to Reelshade by its name at the time.

# Reelshade 1.0.0

First public release, 24 December 2026. This independent fork is maintained by [sb3ku](https://github.com/sb3ku). It derives from [Jellyfin for Android TV v0.20.2](https://github.com/jellyfin/jellyfin-androidtv/tree/9e391bc3e624e3152799df47db252d559c738c9e). The upstream contributors retain their copyright. The GNU General Public License version 2 is included in [LICENSE](LICENSE).

## Changes from upstream

- Replaced the launcher icons, adaptive mark, banner images at all five densities, splash branding and app title. Assigned a separate application ID, search authority, backup preferences and release version.
- Redesigned Home, the sidebar, genre navigation, profiles, sign-in and settings for an English-language, remote-first TV interface.
- Added on-device recommendations, grouped resume entries, title lettering, movie information tabs, season browsing and technical format labels.
- Reworked playback controls, seek previews, chapter fallback, next-episode prompts and subtitle appearance controls while retaining the upstream playback architecture.
- Added client support for a separately deployed companion service. Restricted its actions to authorized sessions and hid multi-service movie removal when the server does not advertise support.
- Added source and privacy links. Updated crash report identification and cleared the reporting destination when a session ends.
- Added tests, fonts with their licenses, original vector artwork, installation notes and a gallery. The public source tree excludes upstream publishing automation and store materials.

The Android source tree, build scripts and Gradle wrapper in each tagged release correspond to the APK on that release. Signing keys and the separately hosted companion service are outside the Android build.
