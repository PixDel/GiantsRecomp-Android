# upscale.py <dump_dir> <out_dir> [--model realesrgan-x4plus] [--final 2|4] [--limit N]
# Each <hash>.dds of a texture dump (texture_dump_dir: BC1/BC2/BC3, top level only) through Real-ESRGAN (x4) into
# <out_dir>/<hash>.dds in the same block format, at --final times the size, with a full mip chain
# (texture_replace_dir loads these). Tiling textures: the picture is padded by wrapping its edges before the
# upscale and cropped after, so the seams stay seamless. Alpha: upscaled by the model too (Real-ESRGAN keeps it).
import argparse, os, shutil, struct, subprocess, sys, tempfile
from PIL import Image

TOOLS = os.path.join(os.path.dirname(os.path.abspath(__file__)), "tools")
ESRGAN = os.path.join(TOOLS, "esrgan", "realesrgan-ncnn-vulkan.exe")
TEXCONV = os.path.join(TOOLS, "texconv.exe")
FORMATS = {b"DXT1": "BC1_UNORM", b"DXT2": "BC2_UNORM", b"DXT3": "BC2_UNORM", b"DXT4": "BC3_UNORM", b"DXT5": "BC3_UNORM"}
PAD = 8  # source pixels wrapped around each edge


def fourcc(path):
    with open(path, "rb") as f:
        head = f.read(128)
    return head[84:88] if head[:4] == b"DDS " else None


def run(args):
    r = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    if r.returncode != 0:
        raise RuntimeError(" ".join(args) + "\n" + r.stdout.decode(errors="replace")[-800:])


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("dump")
    ap.add_argument("out")
    ap.add_argument("--model", default="realesrgan-x4plus")
    ap.add_argument("--final", type=int, default=4)
    ap.add_argument("--limit", type=int, default=0)
    ap.add_argument("--only", nargs="*", default=None)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    work = tempfile.mkdtemp(prefix="texup_", dir=os.path.dirname(os.path.abspath(a.out)))
    names = sorted(n for n in os.listdir(a.dump) if n.lower().endswith(".dds"))
    if a.only:
        names = [n for n in names if n[:-4] in a.only]
    if a.limit:
        names = names[: a.limit]
    done = 0
    try:
        for i, name in enumerate(names):
            src = os.path.join(a.dump, name)
            dst = os.path.join(a.out, name)
            if os.path.exists(dst):
                continue
            fmt = FORMATS.get(fourcc(src))
            if not fmt:
                print("skip (format)", name)
                continue
            stem = name[:-4]
            run([TEXCONV, "-nologo", "-y", "-ft", "png", "-o", work, src])
            png = os.path.join(work, stem + ".png")
            im = Image.open(png).convert("RGBA")
            w, h = im.size
            # Wrapped padding: the texture's opposite edges around it.
            tiled = Image.new("RGBA", (w * 3, h * 3))
            for x in range(3):
                for y in range(3):
                    tiled.paste(im, (x * w, y * h))
            padded = tiled.crop((w - PAD, h - PAD, 2 * w + PAD, 2 * h + PAD))
            pin = os.path.join(work, stem + "_in.png")
            pout = os.path.join(work, stem + "_x4.png")
            padded.save(pin)
            run([ESRGAN, "-i", pin, "-o", pout, "-n", a.model, "-s", "4", "-f", "png"])
            big = Image.open(pout).convert("RGBA")
            big = big.crop((PAD * 4, PAD * 4, PAD * 4 + w * 4, PAD * 4 + h * 4))
            if a.final != 4:
                big = big.resize((w * a.final, h * a.final), Image.LANCZOS)
            if fmt == "BC1_UNORM":
                big = big.convert("RGB").convert("RGBA") if im.getextrema()[3][0] == 255 else big
            final_png = os.path.join(work, stem + ".png")
            big.save(final_png)
            run([TEXCONV, "-nologo", "-y", "-f", fmt, "-m", "0", "-ft", "dds", "-o", a.out, final_png])
            for p in (pin, pout, final_png):
                if os.path.exists(p):
                    os.remove(p)
            done += 1
            if done % 25 == 0:
                print(f"{i + 1}/{len(names)}", flush=True)
    finally:
        shutil.rmtree(work, ignore_errors=True)
    print(f"done: {done} upscaled into {a.out}")


if __name__ == "__main__":
    sys.exit(main())
