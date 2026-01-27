import argparse
import os
from pathlib import Path

import imageio
import numpy as np
import torch
import torch.nn.functional as F
import torchvision.transforms.functional as TF
from PIL import Image
from safetensors.torch import load_file

from core.options import config_defaults, Options
from core.models import LGM

IMAGENET_DEFAULT_MEAN = (0.485, 0.456, 0.406)
IMAGENET_DEFAULT_STD = (0.229, 0.224, 0.225)


def _parse_indices(s: str) -> list[int]:
    s = (s or "").strip()
    if not s:
        return []
    return [int(x.strip()) for x in s.split(",") if x.strip()]


def _load_images_from_dir(views_dir: Path) -> list[Path]:
    # Accept png/jpg/jpeg, sorted for stable order
    exts = ["*.png", "*.jpg", "*.jpeg"]
    paths: list[Path] = []
    for ext in exts:
        paths.extend(sorted(views_dir.glob(ext)))
    # De-dup while preserving order
    seen = set()
    unique: list[Path] = []
    for p in paths:
        rp = str(p.resolve())
        if rp in seen:
            continue
        seen.add(rp)
        unique.append(p)
    return unique


def _rgba_to_rgb_white(img: Image.Image) -> Image.Image:
    if img.mode in ("RGBA", "LA"):
        bg = Image.new("RGBA", img.size, (255, 255, 255, 255))
        bg.alpha_composite(img.convert("RGBA"))
        return bg.convert("RGB")
    return img.convert("RGB")


def main() -> None:
    parser = argparse.ArgumentParser(
        description="LGM inference from externally provided multi-view images (Zero123++ outputs)."
    )
    parser.add_argument("config", choices=sorted(config_defaults.keys()), help="LGM config preset")
    parser.add_argument("--resume", required=True, help="checkpoint path (.safetensors or .pt)")
    parser.add_argument("--workspace", default="./workspace", help="output directory")
    parser.add_argument("--views_dir", required=True, help="directory that contains multiview images")
    parser.add_argument(
        "--view_indices",
        default="0,1,2,3",
        help="comma-separated indices into sorted images list; LGM expects 4 views",
    )
    parser.add_argument(
        "--output_name",
        default="output",
        help="output basename (without extension) for .ply/.mp4",
    )
    parser.add_argument("--fancy_video", action="store_true", help="render fancy 360 video")
    args = parser.parse_args()

    opt: Options = config_defaults[args.config]
    opt.workspace = args.workspace
    os.makedirs(opt.workspace, exist_ok=True)

    # Model
    model = LGM(opt)
    if str(args.resume).endswith("safetensors"):
        ckpt = load_file(args.resume, device="cpu")
    else:
        ckpt = torch.load(args.resume, map_location="cpu")
    model.load_state_dict(ckpt, strict=False)

    device = torch.device("cuda" if torch.cuda.is_available() else "cpu")
    model = model.half().to(device)
    model.eval()

    rays_embeddings = model.prepare_default_rays(device)

    # Projection matrix for rendering
    tan_half_fov = np.tan(0.5 * np.deg2rad(opt.fovy))
    proj_matrix = torch.zeros(4, 4, dtype=torch.float32, device=device)
    proj_matrix[0, 0] = 1 / tan_half_fov
    proj_matrix[1, 1] = 1 / tan_half_fov
    proj_matrix[2, 2] = (opt.zfar + opt.znear) / (opt.zfar - opt.znear)
    proj_matrix[3, 2] = -(opt.zfar * opt.znear) / (opt.zfar - opt.znear)
    proj_matrix[2, 3] = 1

    views_dir = Path(args.views_dir)
    if not views_dir.exists():
        raise FileNotFoundError(f"views_dir not found: {views_dir}")

    all_paths = _load_images_from_dir(views_dir)
    if not all_paths:
        raise FileNotFoundError(f"no images found in: {views_dir}")

    indices = _parse_indices(args.view_indices) or [0, 1, 2, 3]
    if len(indices) != 4:
        raise ValueError(f"LGM expects 4 views, got indices={indices}")

    selected: list[Path] = []
    for i in indices:
        if i < 0 or i >= len(all_paths):
            raise IndexError(
                f"view index out of range: {i}, available=0..{len(all_paths) - 1}"
            )
        selected.append(all_paths[i])

    # Load and preprocess images
    imgs: list[np.ndarray] = []
    for p in selected:
        img = Image.open(p)
        img = _rgba_to_rgb_white(img)
        img = img.resize((256, 256), Image.Resampling.LANCZOS)
        imgs.append(np.asarray(img, dtype=np.float32) / 255.0)

    mv_image = np.stack(imgs, axis=0)  # [4, 256, 256, 3]

    input_image = torch.from_numpy(mv_image).permute(0, 3, 1, 2).float().to(device)  # [4,3,256,256]
    input_image = F.interpolate(
        input_image,
        size=(opt.input_size, opt.input_size),
        mode="bilinear",
        align_corners=False,
    )
    input_image = TF.normalize(input_image, IMAGENET_DEFAULT_MEAN, IMAGENET_DEFAULT_STD)
    input_image = torch.cat([input_image, rays_embeddings], dim=1).unsqueeze(0)  # [1,4,9,H,W]

    with torch.no_grad():
        with torch.autocast(device_type="cuda", dtype=torch.float16, enabled=(device.type == "cuda")):
            gaussians = model.forward_gaussians(input_image)

        out_base = Path(opt.workspace) / args.output_name
        model.gs.save_ply(gaussians, str(out_base) + ".ply")

        # Optional video rendering
        if args.fancy_video:
            from kiui.cam import orbit_camera

            images = []
            elevation = 0
            azimuth = np.arange(0, 720, 4, dtype=np.int32)
            for azi in azimuth:
                cam_poses = (
                    torch.from_numpy(orbit_camera(elevation, azi, radius=opt.cam_radius, opengl=True))
                    .unsqueeze(0)
                    .to(device)
                )
                cam_poses[:, :3, 1:3] *= -1
                cam_view = torch.inverse(cam_poses).transpose(1, 2)
                cam_view_proj = cam_view @ proj_matrix
                cam_pos = -cam_poses[:, :3, 3]

                scale = min(azi / 360, 1)
                image = model.gs.render(
                    gaussians,
                    cam_view.unsqueeze(0),
                    cam_view_proj.unsqueeze(0),
                    cam_pos.unsqueeze(0),
                    scale_modifier=scale,
                )["image"]
                images.append(
                    (image.squeeze(1).permute(0, 2, 3, 1).contiguous().float().cpu().numpy() * 255)
                    .astype(np.uint8)
                )

            images = np.concatenate(images, axis=0)
            imageio.mimwrite(str(out_base) + ".mp4", images, fps=30)


if __name__ == "__main__":
    main()
