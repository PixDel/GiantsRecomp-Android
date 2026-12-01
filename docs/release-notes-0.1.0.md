**Skylanders: Giants for Android** – an Android port of [GiantsRecomp](https://github.com/tsapZ/GiantsRecomp), developed by tsapZ, built the same way as [SSARecomp-Android](https://github.com/PixDel/SSARecomp-Android). On PC, all six Skylanders games are in tsapZ's [Skylanders: Core of Light](https://github.com/tsapZ/SkylandersCoreOfLight).

This is the first **beta**: playable, tested on the Ayn Thor (Snapdragon 8 Gen 2). Expect things that don't work yet.

### What's in 0.1.0

- **Smooth on the Ayn Thor**: 60 FPS; a new install starts at the 3D picture size *Sharp* (800x480), the largest that keeps 60 with the native renderer (Original 1000x600: about 54). The frame rate cap (30 or 60) holds.
- **Settings menu for a handheld** (the touch Menu button, or Back+RB): frame rate, **3D picture size** (Performance 480x288, Balanced 640x384, Sharp 800x480, Original 1000x600), native renderer, graphics driver, sharpening, menu size. Presets, restart and quit work from the menu.
- **Clean sound**: no crackling. On Android the game got its audio frames in bursts and replayed parts of its music (about 40 % of it); they now come evenly, as on the console.
- **Portal on the second screen** (Ayn Thor and other dual-screen devices): the figures by game and element on the lower screen, tap to put one on the portal.
- **Game files on the microSD card**: the setup screen asks where to put them; on the card they go into `skylanders-android/Giants`.
- **Frame generation (experimental, hardly tested)**: Menu → Graphics → Frame generation. Lossless Scaling's frame generation computes a frame between every two real ones, so 30 FPS look like 60; it sets the frame rate to 30, which it needs, and works with both renderers. Needs `Lossless.dll` from your own Lossless Scaling (Steam, a current version), imported on the setup screen.
- **Native renderer (experimental)**: Menu → Graphics → Native renderer draws the game natively with [NativeXRenderer](https://github.com/Panchovix/NativeXRenderer) instead of emulating the Xbox 360's GPU. On the Ayn Thor at the original 1000x600: 54-56 FPS instead of 32-33. Some scenes may still look wrong; off by default.

### Install

1. Download `GiantsRecomp-Android-0.1.0-beta.apk` below and install it.
2. Open it and choose your own Xbox 360 ISO of Skylanders: Giants (USA/Europe). The game files (about 7.8 GB) are copied once, to the device or the microSD card; the ISO can be deleted afterwards.
3. Tap **Play**.

You need a Qualcomm Snapdragon device (Adreno GPU) with Android 11 or newer and about 8 GB of free storage. Nothing of the game comes with the app.

### Known problems

- Frame generation is new and has only been tried on the Ayn Thor.
- No real USB Portal of Power yet (the virtual portal menu works).
- GPUs other than Adreno aren't supported.

### Please help

Report problems as issues, and tell which frame rate your device reaches with which settings. See the [README](https://github.com/PixDel/GiantsRecomp-Android/blob/android/README.md) for details and credits.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
