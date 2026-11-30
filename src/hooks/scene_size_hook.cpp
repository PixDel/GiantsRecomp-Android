// Draws the 3D scene at another size than the Xbox 360's 1000x600 (experimental), as the other
// games' F4 > Grafik > "Natives 3D-Bild" (TrapTeamRecomp and SwapForceRecomp scene_size_hook.cpp).
//
// Unlike the later games, this one has no render pipeline file: sub_821939E0 makes the scene's
// render target in code, at the screen's size but at most 1000x600 (the 360's EDRAM holds a
// 1000x600 scene with 2x MSAA in one piece, which a 1280x720 one wouldn't). Found 2026-10-22: a
// RenderDoc capture in the first level (resolution scale 1) shows the scene resolved into a
// 1000x600 texture before the HUD goes on; the only code taking the screen's size with a
// 1000 / 600 limit is that function:
//   lwz r11,16(r3)   (the screen object at 0x826F42A0's width)   li r29,1000
//   cmplwi cr6,r11,1000 / bgt / mr r29,r11                         -> loc_82193A38: r29 = width
//   lwz r5,20(r3)    (its height)  cmplwi cr6,r5,600 / ble / li r5,600 -> loc_82193A60: r5 = height
// and then passes r29 / r5 as the size to sub_82196150, which makes the target. The hooks at the
// two places put scene_size into r29 and r5 when the game chose its own 1000 / 600 there. The
// same limit is in two small functions the code after the scene asks (sub_8218ED90 the width,
// sub_8218EDD8 the height, e.g. for the texture the scene is resolved into); their results get the
// same treatment.
//
// The EDRAM (GiantsRecomp #30): the game plans its EDRAM as the 360's 2048 tiles. A scene whose
// colour and depth surfaces (2x MSAA, tiles of 80x8 pixels) need more drew black in most places
// outside (the title, the Junkyard Isles): 1000x600, 1024x608 and 1040x608 (1976 tiles) were fine,
// 1120x640, 1264x608 and 1008x704 (2240 to 2432) black (measured 2026-10-25). As in Swap Force, a
// pass above 2048 tiles was cut into predicated-tiling strips (sub_822F9B20) and the depth surface
// put at the top of 2048 tiles (sub_822FA6E8), over the colours. With the SDK's 4096-tile EDRAM the
// two hooks below let a pass up to 4096 tiles go untiled and put the depth at the top of 4096
// (config/default.toml has the details). A scene above 4096 tiles (about 1440x816) keeps the game's
// size.

#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstdio>
#include <string>

#include <rex/cvar.h>
#include <rex/graphics/edram_layout.h>
#include <rex/logging.h>
#include <rex/ppc/context.h>

REXCVAR_DEFINE_STRING(scene_size, "1280x720", "Graphics",
                      "Draw the 3D scene at this size instead of the Xbox 360's "
                      "1000x600, e.g. 1280x720. Needs the larger emulated EDRAM, which it turns on "
                      "(edram_tile_count 4096, D3D12 and resolution_scale up to 5 only; otherwise "
                      "the game's size stays). Empty: the game's size")
    .lifecycle(rex::cvar::Lifecycle::kRequiresRestart);

namespace {

constexpr uint32_t kGameWidth = 1000;
constexpr uint32_t kGameHeight = 600;
constexpr uint32_t kGameEdramTiles = 2048;  // the 360's EDRAM, which the game still plans with
// The game's screen (back buffer and HUD) size, which the scene must not match exactly (in Swap
// Force a scene at exactly the screen's size crashed in about half of its save loads).
constexpr uint32_t kScreenWidth = 1280;
constexpr uint32_t kScreenHeight = 720;
constexpr uint32_t kScreenSizeStep = 16;

struct Size {
  uint32_t width = 0, height = 0;
};

Size ConfiguredSize() {
  Size size;
  // The native renderer (NativeXRenderer) draws the game's own 1000x600 scene at its own scale: a smaller scene
  // drew the ground black there (its depth pre-pass and colour pass disagreed, 2026-11-30); giantsrecomp_app.h
  // turns a smaller scene_size into native_x_renderer_resolution_scale instead.
  if (rex::cvar::GetFlagByName("native_x_renderer") == "true") {
    REXLOG_INFO("Scene size: the native renderer is on; the game's 1000x600 scene, scaled by the renderer");
    return size;
  }
  const std::string text = REXCVAR_GET(scene_size);
  unsigned w = 0, h = 0;
  if (!text.empty() && std::sscanf(text.c_str(), "%ux%u", &w, &h) == 2 && w >= 320 && h >= 240 && w <= 7680 &&
      h <= 4320) {
    size = {w, h};
    // A scene smaller than the game's in whole EDRAM tiles (80 pixels wide, 16 high at 2x MSAA), its
    // shape kept: 500x300 drew black bars along the ground and around the rocks (the pass after the
    // scene, Ayn Thor and PC, 2026-11-30); 640x384 and 800x480 were right. 500x300 becomes 480x288.
    if (w < kGameWidth && h < kGameHeight) {
      const uint32_t tw = std::max(4u, (w + 40) / 80) * 80;
      const uint32_t th = std::max(1u, (tw * h / w + 8) / 16) * 16;
      if (tw != w || th != h) {
        REXLOG_INFO("Scene size: {}x{} in whole EDRAM tiles: {}x{}", w, h, tw, th);
        size = {tw, th};
      }
    }
    if (size.width == kScreenWidth && size.height == kScreenHeight) {
      size = {kScreenWidth - kScreenSizeStep, kScreenHeight - kScreenSizeStep};
    }
  } else if (!text.empty()) {
    REXLOG_WARN("Scene size: '{}' is not WIDTHxHEIGHT; keeping the game's size", text);
  }
  // Colour and depth at 2x MSAA must fit into the EDRAM the SDK runs (the hooks below move the game's
  // plan to it; see the top of this file).
  const uint32_t edram = std::max(kGameEdramTiles, rex::graphics::ActiveEdramLayout().tile_count);
  if (size.width && 2 * ((size.width + 79) / 80) * ((size.height + 7) / 8) > edram) {
    REXLOG_WARN("Scene size: {}x{} doesn't fit into {} EDRAM tiles; keeping 1000x600", size.width,
                size.height, edram);
    size = {};
  }
  // A larger scene doesn't fit the 360's EDRAM: without the larger one the game keeps its size.
  if (size.width * size.height > kGameWidth * kGameHeight && !rex::graphics::ActiveEdramLayout().is_extended()) {
    REXLOG_WARN("Scene size: {}x{} needs the 4096-tile EDRAM (D3D12, resolution scale up to 5); keeping "
                "1000x600",
                size.width, size.height);
    size = {};
  }
  return size;
}

const Size& Configured() {
  static const Size size = ConfiguredSize();
  return size;
}

}  // namespace

// loc_82193A38: r29 = the scene's width, the screen's but at most 1000.
void SceneWidthHook(PPCRegister& r29) {
  const Size& size = Configured();
  if (!size.width || r29.u32 != kGameWidth) return;
  r29.u64 = size.width;
}

// The end of sub_8218ED90 / sub_8218EDD8: r3 = the scene's width / height they return.
void SceneWidthResultHook(PPCRegister& r3) { SceneWidthHook(r3); }
void SceneHeightResultHook(PPCRegister& r3) {
  const Size& size = Configured();
  if (size.width && r3.u32 == kGameHeight) r3.u64 = size.height;
}

// Before 0x822F9C30 (cmpwi cr6,r5,0x800): r5 is the pass's tile count. Between 2048 and the larger
// EDRAM it becomes 2048, so the comparison takes the "fits" path (r5 isn't read on that path; the
// strip size it stores is then the whole surface).
void EdramTilingHook(PPCRegister& r5) {
  const uint32_t tiles = rex::graphics::ActiveEdramLayout().tile_count;
  if (tiles <= kGameEdramTiles || r5.u32 <= kGameEdramTiles || r5.u32 > tiles) return;
  static std::atomic<int> logged{0};
  if (logged.fetch_add(1) < 4) {
    REXLOG_INFO("Scene size: a pass of {} tiles fits into the {}-tile EDRAM, no tiling", r5.u32, tiles);
  }
  r5.u64 = kGameEdramTiles;
}

// Before 0x822FA8A8 (cmplwi cr6,r10,0xe10): r9 = 2048 - r11 is the depth surface's EDRAM base, r11
// its tile count; stw r9,0x80(r23) stores it next. With a 4096-tile EDRAM in use the depth goes to
// the top of that instead. Only r9 changes, and only when the EDRAM is the larger one.
void EdramDepthBaseHook(PPCRegister& r9, PPCRegister& r11) {
  const uint32_t tiles = rex::graphics::ActiveEdramLayout().tile_count;
  if (tiles <= kGameEdramTiles || r11.u32 > tiles) return;
  r9.u64 = tiles - r11.u32;
  static std::atomic<int> logged{0};
  if (logged.fetch_add(1) < 4) {
    REXLOG_INFO("Scene size: depth surface of {} tiles at EDRAM tile {} of {}", r11.u32, r9.u32, tiles);
  }
}

// The pass after the scene that sub_8219EC20 sets up and sub_8219F328 draws (its target and viewport): the
// game sizes it from the screen, 960x540 for a screen above 1000x600 (the scene's 1000x600 at 0.96 x 0.9),
// whatever the scene is. With a smaller scene it stayed 960x540, and the ground's shadows came out as dark
// rectangles beside the Skylander, moved towards the top left (Ayn Thor and PC at 640x384, 2026-11-30). Its
// size is the scene's, as the game makes it for a screen below 960 wide (sub_8218ED90 / sub_8218EDD8); scaled
// to 0.96 x 0.9 of the scene it drew black blocks.
// 0x8219ECCC (r28) and 0x8219F420 (r3): the height; 0x8219ED08 (r4) and 0x8219F3E8 (r29): the width.
void ScenePassWidthHook(PPCRegister& r) {
  const Size& size = Configured();
  if (!size.width || r.u32 != 960) return;
  r.u64 = size.width;
}
// 0x8219E12C (mr r5,r30 before bl sub_8219EC20): sub_8219E0A8 hands sub_8219EC20 the screen's size
// limited to 1000x600 (r11 the width, r30 the height), which it keeps at +52/+56 and makes its first
// target of. With a smaller scene that target stayed 1000x600, and the distant scenery (the meadow
// and sky above the stairs) came out black. It takes the scene's size too.
void ScenePassSizeHook(PPCRegister& r11, PPCRegister& r30) {
  const Size& size = Configured();
  if (!size.width) return;
  if (r11.u32 == kGameWidth) r11.u64 = size.width;
  if (r30.u32 == kGameHeight) r30.u64 = size.height;
}

void ScenePassHeightHook(PPCRegister& r) {
  const Size& size = Configured();
  if (!size.width || r.u32 != 540) return;
  r.u64 = size.height;
  static std::atomic<int> logged{0};
  if (logged.fetch_add(1) < 2) REXLOG_INFO("Scene size: the pass after the scene 960x540 -> {}x{}", size.width, r.u32);
}

// loc_82193A60: r5 = the scene's height, the screen's but at most 600.
void SceneHeightHook(PPCRegister& r5) {
  const Size& size = Configured();
  if (!size.width || r5.u32 != kGameHeight) return;
  r5.u64 = size.height;
  static std::atomic<int> logged{0};
  if (logged.fetch_add(1) < 4) REXLOG_INFO("Scene size: the scene's render target 1000x600 -> {}x{}", size.width, size.height);
}
