// NativeXRenderer for Skylanders: Giants: the game's D3D entry points and its D3D device and object layouts, for the
// register mode (the draws come from the command processor's registers; the calls only name the surfaces, the
// clears, the resolve destinations and the front buffer). Experimental.
//
// Found from Spyro's Adventure's profile (SSARecomp-Android, src/native_x_renderer_ssa.cpp): the same XDK functions
// matched by their instructions (runs/giants/match_funcs.py, diff_pair.py, 2026-11-29). The library sits at about
// 0x823D0000-0x823E3000 here. Every device field from about +12100 on is 128 bytes further than in Spyro's
// Adventure (render targets 12688 -> 12816, the predication, tiling and inline draw fields with them); the
// register shadow, the dirty flags, the fence and flag block (+11024-+11071) are where they were.
//
// Resolve has no slice argument in this XDK: (dev, flags, rect, texture, point, level, clear color, Z, stencil).
// NativeXRenderer reads (..., level, slice, clear color): the arguments are shifted for it while it looks and
// restored for the game, as BeginTiling's are in Spyro's Adventure.
//
// The hooks only run the original function unless a NativeXRenderer feature is on (--native_x_renderer).

#include "native_x_renderer_giants.h"

#include <bit>
#include <cstring>

#include <native_x_renderer/hooks.h>

// SetRenderTarget 0x823D53C0 (SSA 0x8229A048: 88 %, the device offsets +128), SetDepthStencilSurface 0x823D5750
// (0x8229A3D8), ClearF 0x823DE5B8 (0x822AE4C8), Present 0x823DA640 (0x822A95C0: the front buffer in r4, its
// fetch constant at +28 as there).
NATIVE_X_RENDERER_HOOK(823D53C0, SetRenderTarget)
NATIVE_X_RENDERER_HOOK(823D5750, SetDepthStencilSurface)
NATIVE_X_RENDERER_HOOK(823DE5B8, ClearF)
NATIVE_X_RENDERER_HOOK(823DA640, Present)
// The draw calls, for "HUD off" (hooks/hud_toggle_hook.cpp, NativeXRenderer D163): DrawVertices and
// DrawIndexedVertices, found as SSA's (sub_8229AD58, sub_8229B170): the XDK library's functions that write a
// DRAW_INDX packet (lis -16381 / ori 8705), the same three in the same order as in SSA's library (BeginVertices,
// DrawVertices, DrawIndexedVertices).
NATIVE_X_RENDERER_HOOK(823E03E0, DrawVertices)
NATIVE_X_RENDERER_HOOK(823E07F8, DrawIndexedVertices)

// SetSurfaces 0x823D5A28 (no match in Spyro's Adventure): the engine binds its render targets and depth at once,
// from a list {depth, RT0, RT1, RT2, RT3} (stw r28,12832 / r4,12816 / r7,12820 / r5,12824 / r30,12828). The calls
// NativeXRenderer knows take one surface each: each is told as SetRenderTarget(dev, i, surface) or
// SetDepthStencilSurface(dev, surface), with the registers restored for the game. Without it the register mode
// knew none of the scene's surfaces, drew into targets of the output's height and cleared others (the title
// screen's 3D background black, 2026-11-29).
REX_EXTERN(__imp__sub_823D5A28);
REX_HOOK_RAW(sub_823D5A28) {
  if (::native_x_renderer::detail::g_hooks_active) [[unlikely]] {
    const uint64_t r4 = ctx.r4.u64, r5 = ctx.r5.u64;
    const uint32_t list = ctx.r4.u32;
    if (list) {
      for (uint32_t i = 0; i < 5; ++i) {
        uint32_t surface;
        std::memcpy(&surface, base + list + 4 * i, 4);
        surface = std::byteswap(surface);  // big-endian guest memory
        if (!surface) continue;
        if (i == 0) {
          ctx.r4.u64 = surface;
          ::native_x_renderer::detail::Enter(::native_x_renderer::Call::kSetDepthStencilSurface, ctx, base);
        } else {
          ctx.r4.u64 = i - 1;
          ctx.r5.u64 = surface;
          ::native_x_renderer::detail::Enter(::native_x_renderer::Call::kSetRenderTarget, ctx, base);
        }
      }
    }
    ctx.r4.u64 = r4;
    ctx.r5.u64 = r5;
  }
  __imp__sub_823D5A28(ctx, base);
}

// Resolve 0x823DED00 (SSA 0x822A1560: 82 %): level in r8, the clear color in r9 (SSA: slice r9, clear color r10).
REX_EXTERN(__imp__sub_823DED00);
REX_HOOK_RAW(sub_823DED00) {
  if (!::native_x_renderer::detail::g_hooks_active) [[likely]] {
    __imp__sub_823DED00(ctx, base);
    return;
  }
  const uint64_t r9 = ctx.r9.u64, r10 = ctx.r10.u64;
  ctx.r10.u64 = r9;
  ctx.r9.u64 = 0;
  ::native_x_renderer::detail::Enter(::native_x_renderer::Call::kResolve, ctx, base);
  ctx.r9.u64 = r9;
  ctx.r10.u64 = r10;
  __imp__sub_823DED00(ctx, base);
  ::native_x_renderer::detail::Leave(::native_x_renderer::Call::kResolve, ctx, base);
}

namespace giantsrecomp {

const native_x_renderer::Profile& NativeXRendererProfile() {
  static const native_x_renderer::Profile profile = [] {
    native_x_renderer::Profile p;
    p.game = "Skylanders: Giants";
    p.xdk_version = "unknown (Spyro's Adventure's 2.0.20500 layout, device fields from +12100 on shifted by 128)";
    p.output_width = 1280;
    p.output_height = 720;
    // src/hooks/ultrawide_hook.cpp widens (or for 16:10 heightens) the cameras to the window's aspect (ultrawide_fov):
    // the renderer may fill that output instead of drawing the 16:9 picture between bars (native_x_renderer_fill_screen).
    p.widens_cameras = true;
    // HUD off (D169): the draw that puts the finished scene into the output (drawn per EDRAM tile at 1080p); the HUD, dialogs and menus come after it into the same target.
    static const uint64_t kSceneComposite[] = {0xDB0CFCBAA4D9CFD7ull};
    p.scene_composite_pixel_shaders = kSceneComposite;
    p.scene_composite_pixel_shader_count = uint32_t(std::size(kSceneComposite));
    // DLSS / FSR 3.1 (NXR D171): the main 3D view is the 1000x600 scene. Every resolve goes through the same functions
    // (returning to 0x822FA180 < 0x822F98C4 < 0x822FA9CC); the scene's copy after its opaque pass (forward, depth
    // writing) is the one from 0x821A107C further up the stack (with the depth's copy before it).
    p.view_width = 1000;
    p.view_height = 600;
    p.upscale_resolve_caller = 0x822FA180;
    p.upscale_resolve_outer_caller = 0x822F98C4;
    p.upscale_resolve_stack_caller = 0x821A107C;
    native_x_renderer::DeviceLayout& d = p.device;
    // The draw's flush (DrawIndexedVertices 0x823E07F8, SSA 0x8229B170: 95 %) writes the same dirty words.
    d.vs_constants_dirty = 0;
    d.ps_constants_dirty = 8;
    d.fetch_constants_dirty = 24;
    d.fetch_dirty_slot0_bit = 31;
    d.command_buffer_write = 48;
    d.fetch_constants = 1152;
    d.vs_float_constants = 1920;
    d.ps_float_constants = 6016;
    d.bool_loop_constants = 10112;
    d.register_groups = {{
        {10368, 0x2000, 16},
        {10444, 0x2100, 21},
        {10528, 0x2180, 5},
        {10548, 0x2200, 12},
        {10596, 0x2280, 21},
        {10680, 0x2300, 38},
        {10832, 0x2380, 8},
    }};
    d.fence_counter = 11036;
    d.write_back_block = 11024;
    d.flags = 11068;
    d.vertex_declaration = 12808;
    d.index_buffer = 12812;      // SetIndices 0x823D5330: lwz r30,12812(r3)
    d.render_targets = 12816;    // SetRenderTarget: addi r11,r4,3204
    d.depth_stencil = 12832;     // SetDepthStencilSurface: stw r4,12832(r3)
    d.vertex_buffers = 12836;    // SetStreamSource: addi r11,r29,3209
    d.textures = 12920;          // SetTexture 0x823D9448: addi r11,r4,3230
    d.viewport = 13024;          // the float viewport setter 0x823D2B30: stfs f31,13024(r31)
    d.pixel_shader = 13068;      // SetPixelShader 0x823DC628
    d.vertex_shader = 13072;     // SetVertexShader 0x823DC8E0
    d.predication_mask = 13084;  // SetPredication 0x823DB640
    d.tile_count = 13124;        // BeginTiling 0x823DB7B0: stw r4,13124(r3)
    d.tile_rects = 13128;
    d.inline_draw_end = 13844;   // BeginVertices 0x823DFF48
    native_x_renderer::ObjectLayout& o = p.objects;
    o.texture_fetch = 28;  // Present and SetTexture read texture+28 as in Spyro's Adventure
    o.surface_info = 24;
    o.surface_color_depth_info = 28;
    o.surface_size = 36;
    o.surface_width_minus_one = {18, 14};
    o.surface_height_minus_one = {3, 15};
    o.buffer_address = 24;
    o.buffer_size = 28;
    return p;
  }();
  return profile;
}

}  // namespace giantsrecomp
