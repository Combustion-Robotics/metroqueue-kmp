# MetroQueue identity

MetroQueue installs beside Metrolist and beside the older MetroQueue apps, so nothing that identifies an installation may be shared with them.

## What differs

| Item | Value | Defined in |
| --- | --- | --- |
| Android application ID | `com.combustion.metroqueue.next` | `androidApp/build.gradle.kts` |
| Launcher name | MetroQueue Next | `app_name` in `values/strings.xml` |
| Name in all other text | MetroQueue | `:shared:brandComposeResources`, see [strings.md](strings.md) |
| Desktop app ID | `com.combustion.metroqueue.next`, plus `.nightly` for Linux nightlies | `AppIdentity.kt`, `desktopApp/build.gradle.kts`, `scripts/desktop-native-image/package.py` |
| Desktop user directories | `$XDG_CONFIG_HOME/metroqueue/metrolist` and the same for data, state and cache | `XdgUtils.kt` |
| Windows registry and local data | `Software\MetroQueue\Desktop`, `%LOCALAPPDATA%\MetroQueue` | `DesktopUpdateManager.kt`, `DesktopWebViewStorage.kt` |
| iOS bundle ID and app group | `com.combustion.metroqueue.next`, `group.com.combustion.metroqueue.next` | `iosApp/Configuration/Config.xcconfig` |
| Updates, release notes and repository links | `Combustion-Robotics/metroqueue-kmp` | `AppIdentity.kt` |

The older Android app is `com.combustion.metroqueue` and the older desktop app is `com.combustion.metroqueue.desktop`. To replace the older Android app instead, set its application ID and sign with its key. The version code is already higher and `LegacyInstallMigration` converts its database.

`XdgUtils` adds the `metroqueue` parent, so directories that upstream adds later are separate without further edits. The Linux launcher, its smoke tests and the JVM error-file options repeat the path because they run before Kotlin. Desktop does not import Metrolist's old Java preferences or `~/.metrolist/history.db`; upstream's import also deletes the old copies.

## What stays

These names are contracts with other software. Changing one breaks the feature it belongs to.

- `metrolist://` and `metrolist-auth://`. The Discord application only redirects to the registered scheme. When both apps are installed, the system decides which one opens these links.
- The Discord application ID, `metrolist.cc` share links and the Listen Together servers.
- Device Connect names and service types, so MetroQueue can still pair with Metrolist.
- User agents that lyrics providers allow by name.
- `com.metrolist` Kotlin packages, credits and license notices.

Upstream's package recipes in `aur`, `flatpak` and `packaging` still describe Metrolist and are not used here. Release files and executables also still carry the name Metrolist.

## Upstream merges

Search the merged diff for `MetrolistGroup/Metrolist`, `com.metrolist.desktop`, `com.metrolist.music` and quoted `Metrolist` in Kotlin. Move new uses to `AppIdentity`, unless they fall under [What stays](#what-stays).
