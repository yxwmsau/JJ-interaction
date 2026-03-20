import argparse
import os
from pathlib import Path

import imageio
import numpy as np
import torch
import torch.nn.functional as F
import torchvision.transforms.functional as TF
from PIL import Image
from PIL import ImageFilter
from safetensors.torch import load_file

from core.options import config_defaults, Options
from core.models import LGM
from core.utils import get_rays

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


def _build_dynamic_rays_embeddings(
    model: LGM,
    device: torch.device,
    selected_source_indices: list[int],
    source_num_views: int,
    source_elevation: float,
) -> torch.Tensor:
    from kiui.cam import orbit_camera

    if len(selected_source_indices) != 4:
        raise ValueError(
            f"dynamic rays expects exactly 4 selected source indices, got {selected_source_indices}"
        )
    if source_num_views <= 0:
        raise ValueError(f"source_num_views must be > 0, got {source_num_views}")

    step = 360.0 / float(source_num_views)
    rays_embeddings: list[torch.Tensor] = []
    for idx in selected_source_indices:
        azimuth = float(idx % source_num_views) * step
        pose = torch.from_numpy(orbit_camera(source_elevation, azimuth, radius=model.opt.cam_radius))
        rays_o, rays_d = get_rays(
            pose,
            model.opt.input_size,
            model.opt.input_size,
            model.opt.fovy,
        )
        rays_plucker = torch.cat([torch.cross(rays_o, rays_d, dim=-1), rays_d], dim=-1)
        rays_embeddings.append(rays_plucker)

    return (
        torch.stack(rays_embeddings, dim=0)
        .permute(0, 3, 1, 2)
        .contiguous()
        .to(device)
    )


def _rgba_to_rgb_composited(
    img: Image.Image,
    mode: str = "premul-gray",
    background_gray: float = 0.5,
) -> Image.Image:
    rgba = img.convert("RGBA")
    arr = np.asarray(rgba, dtype=np.float32) / 255.0
    rgb = arr[..., :3]
    alpha = arr[..., 3:4]

    if mode == "white":
        bg_rgb = np.ones_like(rgb, dtype=np.float32)
    else:
        g = float(np.clip(background_gray, 0.0, 1.0))
        bg_rgb = np.full_like(rgb, g, dtype=np.float32)

    # Premultiplied alpha composition to avoid white fringe artifacts.
    out = rgb * alpha + bg_rgb * (1.0 - alpha)
    out_u8 = np.clip(out * 255.0 + 0.5, 0, 255).astype(np.uint8)
    return Image.fromarray(out_u8, mode="RGB")


def _alpha_bbox(img: Image.Image, threshold: int = 8) -> tuple[int, int, int, int] | None:
    if img.mode not in ("RGBA", "LA"):
        return None
    alpha = np.asarray(img.getchannel("A"), dtype=np.uint8)
    ys, xs = np.where(alpha > threshold)
    if len(xs) == 0 or len(ys) == 0:
        return None
    return int(xs.min()), int(ys.min()), int(xs.max()) + 1, int(ys.max()) + 1


def _crop_rgba_foreground_square(
    img: Image.Image,
    threshold: int = 8,
    padding_ratio: float = 0.10,
) -> Image.Image:
    rgba = img.convert("RGBA")
    bbox = _alpha_bbox(rgba, threshold=threshold)
    if bbox is None:
        return rgba

    w, h = rgba.size
    x0, y0, x1, y1 = bbox
    bw = max(1, x1 - x0)
    bh = max(1, y1 - y0)

    side = int(max(bw, bh) * (1.0 + max(0.0, padding_ratio) * 2.0))
    side = max(side, 8)

    cx = (x0 + x1) // 2
    cy = (y0 + y1) // 2
    half = side // 2

    nx0 = max(0, cx - half)
    ny0 = max(0, cy - half)
    nx1 = min(w, nx0 + side)
    ny1 = min(h, ny0 + side)
    nx0 = max(0, nx1 - side)
    ny0 = max(0, ny1 - side)

    crop = rgba.crop((nx0, ny0, nx1, ny1))
    if crop.size[0] == crop.size[1]:
        return crop

    # Pad to exact square when clipping near image boundary.
    side = max(crop.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    ox = (side - crop.size[0]) // 2
    oy = (side - crop.size[1]) // 2
    canvas.paste(crop, (ox, oy))
    return canvas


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
    parser.add_argument(
        "--alpha_crop",
        action="store_true",
        help="crop each RGBA view to alpha bbox before resize (improves effective object resolution)",
    )
    parser.add_argument(
        "--alpha_crop_padding",
        type=float,
        default=0.10,
        help="padding ratio for alpha bbox crop",
    )
    parser.add_argument(
        "--alpha_threshold",
        type=int,
        default=8,
        help="alpha threshold used to compute foreground bbox",
    )
    parser.add_argument(
        "--unsharp_amount",
        type=float,
        default=0.0,
        help="optional unsharp percent (0 disables), e.g. 80",
    )
    parser.add_argument(
        "--unsharp_radius",
        type=float,
        default=1.5,
        help="unsharp radius in pixels",
    )
    parser.add_argument(
        "--unsharp_threshold",
        type=int,
        default=2,
        help="unsharp threshold",
    )
    parser.add_argument(
        "--composite_mode",
        choices=["white", "premul-gray"],
        default="premul-gray",
        help="RGBA-to-RGB compositing mode before feeding LGM",
    )
    parser.add_argument(
        "--background_gray",
        type=float,
        default=0.5,
        help="background gray value for premul-gray mode (0..1)",
    )
    parser.add_argument(
        "--source_view_indices",
        default="",
        help="comma-separated original indices of selected views (e.g. 0,5,2,3) for dynamic rays",
    )
    parser.add_argument(
        "--source_num_views",
        type=int,
        default=6,
        help="original generated view count used by source_view_indices",
    )
    parser.add_argument(
        "--source_elevation",
        type=float,
        default=0.0,
        help="elevation degree for source view orbit used by dynamic rays",
    )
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

    source_view_indices = _parse_indices(args.source_view_indices)
    if source_view_indices:
        rays_embeddings = _build_dynamic_rays_embeddings(
            model,
            device,
            source_view_indices,
            source_num_views=int(args.source_num_views),
            source_elevation=float(args.source_elevation),
        )
        print(
            f"[INFO] Using dynamic rays from source_view_indices={source_view_indices} "
            f"(source_num_views={int(args.source_num_views)})"
        )
    else:
        rays_embeddings = model.prepare_default_rays(device)
        print("[INFO] Using default fixed rays (0/90/180/270)")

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
        if args.alpha_crop:
            img = _crop_rgba_foreground_square(
                img,
                threshold=args.alpha_threshold,
                padding_ratio=args.alpha_crop_padding,
            )
        img = _rgba_to_rgb_composited(
            img,
            mode=args.composite_mode,
            background_gray=args.background_gray,
        )
        if args.unsharp_amount and args.unsharp_amount > 0:
            img = img.filter(
                ImageFilter.UnsharpMask(
                    radius=float(args.unsharp_radius),
                    percent=int(args.unsharp_amount),
                    threshold=int(args.unsharp_threshold),
                )
            )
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
