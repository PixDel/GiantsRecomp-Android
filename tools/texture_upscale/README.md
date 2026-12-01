# AI-upscaled textures (PC)

A private HD texture pack made from the game's own textures with Real-ESRGAN. The game loads it through the
SDK's texture replacement (D3D12 path) or the native renderer's (D164): Graphics > HD textures, or
`texture_replace_dir`.
Packs are made from your own copy of the game: **never commit or share them** (they are derived from the
game's textures).

First test (2026-12-01, chapter 1, RTX 3080): 563 textures dumped (63 MB), 562 upscaled 4x (one
uncompressed one skipped) in about 35 minutes, 1.3 GB. In game: the stone path, ropes and wood clearly
sharper; the first start loads the files for about 12 s.

## Tools (not in the repo)

Put them in `<work>/tools/` next to `upscale.py`:

- `esrgan/realesrgan-ncnn-vulkan.exe` and its `models/`: the Windows release of
  [Real-ESRGAN ncnn Vulkan](https://github.com/xinntao/Real-ESRGAN/releases) (v0.2.5.0, about 45 MB; runs on
  the GPU through Vulkan, no Python packages)
- `texconv.exe`: [DirectXTex](https://github.com/microsoft/DirectXTex/releases) (about 1 MB)
- Python 3 with Pillow

## Steps

1. **Dump** the textures a level uses: run the game on D3D12 with
   `--texture_dump_dir=<work>/dump` (each BC1-BC3 texture once, as `<hash>.dds`). Play the level, or use
   `level1_dump_script.txt` as `--input_script` (new game, a figure on the portal, chapter 1, walking around;
   replace `FIGURE_DUMP` with a figure dump's path; needs `--skip_intro=true --skip_opening_movie=true
   --portal_mode=software`).
2. **Upscale**: `python upscale.py <work>/dump <work>/up4` (`--limit 20` for a first try, `--final 2` for half
   the size and a quarter of the memory). Each texture is padded by wrapping its edges before the 4x upscale
   and cropped after, so tiling textures keep seamless edges, and written back in its own block format
   (BC1/BC2/BC3) with a full mip chain. Already upscaled files are skipped, so a run can be continued.
3. **Use**: copy the files into `Documents\Skylanders\Textures\Giants` (Graphics > HD textures on), or start
   with `--texture_replace_dir=<work>/up4`.

## Notes

- Model: `realesrgan-x4plus` (photo-like detail). `realesrgan-x4plus-anime` gives flatter, cleaner surfaces;
  worth a look for the painted textures.
- The upscaler invents fine detail (rock and sand get grain the original never had); look at the result in
  the game before adding more levels.
- Both renderers load the pack: the D3D12 path (texture_replace_dir) and the native renderer (NativeXRenderer
  D164, the same file names; `native_x_renderer_texture_replace_dir`, or texture_replace_dir). Native
  renderer at 2560x1440: 4.54 ms GPU per frame with the pack, 4.45 without.
