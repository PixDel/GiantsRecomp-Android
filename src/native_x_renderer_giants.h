// NativeXRenderer for Skylanders: Giants: the profile of the game's D3D library (register mode).
// Experimental: built only when GIANTS_NATIVE_X_RENDERER_DIR points at a NativeXRenderer checkout.
#pragma once

#include <native_x_renderer/native_x_renderer.h>

namespace giantsrecomp {

const native_x_renderer::Profile& NativeXRendererProfile();

}  // namespace giantsrecomp
