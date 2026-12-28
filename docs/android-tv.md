# Android TV

Android TV uses the same Compose UI as tablets, except for the set-up page. A change to a shared screen also changes the TV app.

## Detection

`Context.isAndroidTv()` in `TvUtils.kt` treats a device as a TV when it runs in television UI mode or declares the Leanback, television or Fire TV feature. Some TV boxes ship phone builds that declare none of these. They count as a TV when they have USB host and Ethernet but no touchscreen or battery, and are not a car, PC or ChromeOS device.

The result reaches shared UI through `LocalIsTv`. Read that instead of checking the platform or the screen size.

## Set-up and background link

A TV opens on `TvSetupScreen` instead of onboarding. It turns Device Connect on and waits for a phone that pairs and sends its login, described in [device-connect.md](device-connect.md#signed-out-tv). The page also offers the TV's own sign-in and use without an account. It comes back after signing out and from the sign-in entry of the account menu. `tvSetupComplete` stores that the user left it.

The first set-up turns `stopMusicOnTaskClear` off, so music continues after Home or Back. While Device Connect is on, `TvLinkService` keeps the process and `MusicService` alive, so a paired device can start music when nothing plays. It is a `connectedDevice` foreground service because Android limits background starts. It starts while the app is on screen. It does not start after the TV restarts or after a force stop.

## Focus

The remote only reaches what can take focus, and the user can only follow it when the focus ring is visible.

- Clickables and Material controls draw a ring on their own. An item whose corners are not 12 dp needs `focusOutline(shape)` before `clip` and the click modifier. A clickable that passes its own `ripple()` as well needs `ripple(enableFocusIndication = false)`, or it draws two rings.
- Rows with buttons inside need `tvRowActions()` before the click modifier. Right moves into the buttons and Left moves back to the row.
- Floating buttons need `tvFloatingButton()`, so Up returns to the list under them.
- Masked carousel items need `tvCarouselItem()`, so a focused item scrolls fully into view.
- Do not disable or remove a control in response to its own click. The remote loses its place. `TvNavigationFocus` returns focus to the page when it happens anyway.
- Use `PointerSelectionContainer` instead of `SelectionContainer`, which is an invisible stop for the remote.
- Turn pull-to-refresh off on TV. Focus scrolling pulls the indicator out and nothing releases it.

`TvNavigationFocus` wraps every page. It focuses the page when it opens and restores the opened item on Back. In `MetrolistApp`, Up and Down never enter the navigation rail from a page. Left does.

## Checking a change

Use an Android TV emulator and move through the screen with the D-pad only. Check both directions, Back, holding OK, and the mini player at the bottom. `adb shell input keyevent --longpress` sends the release immediately on Android 9, so it acts as a click there.
