# Vibe mode

A vibe is an animated pixel-art scene that fills the screen, optionally with music to start with it. Vibe mode is a MetroQueue feature. The code is in `shared/src/commonMain/kotlin/com/metrolist/shared/vibe/` (scenes and music) and `shared/src/commonMain/kotlin/com/metrolist/shared/ui/vibe/` (UI).

## Scenes

`SceneSpec` describes a scene and `SceneRenderer` draws it into an ARGB pixel buffer without platform APIs, so every platform shows the same picture. A renderer belongs to one size and one spec. `VibeScene` renders off the main thread at about 30 frames per second. It draws a still frame when reduced motion is on, and stops while the app is in the background or the content is covered.

`SceneBitmap` copies the buffer into an image. Android uses `Bitmap`, desktop and iOS use Skia.

## Storage

Vibes the user makes are JSON in the `customVibesJson` setting. Each vibe is decoded on its own: one that this version cannot read is skipped and the others still load. Saving any vibe then writes the list without the skipped one. Device Connect [syncs them](device-connect.md#playlists-transitions-and-vibes): save and delete through `CustomVibes`, which sets the change time and records deletions. Treat the names of `Sky`, `Layout`, `Particle` and `Foreground` as a file format and do not rename them.

## Music

A vibe has a playlist or a search text that starts a radio. A local playlist is looked up in the library first, then on YouTube. Music is started with a reserved playback generation, so anything the user plays meanwhile wins. Listen Together guests can open a vibe, but it does not change the music.

## Where it appears

| Platform | Entry points | Full screen |
| --- | --- | --- |
| Android and Android TV | Account menu or the optional Vibes tab, and the player menu | `VibePlayerDialog`, a window of its own, so Back closes it first |
| Desktop | Sidebar and player menu | `VibeOverlay`, which also puts the window in full screen; Esc closes it |
| iOS | Account menu and player menu | Overlay at the end of `MobileApp` |
