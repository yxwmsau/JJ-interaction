#!/usr/bin/env python3
"""End-to-end test for RealityLink server pipeline.

Usage examples:
    python test_pipeline.py --image path/to/input.png
    python test_pipeline.py --image path/to/input.png --out-dir outputs
    python test_pipeline.py --server http://127.0.0.1:38000
"""

import asyncio
import httpx
import sys
from pathlib import Path
import argparse
from datetime import datetime
import json

def _parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="RealityLink end-to-end pipeline test")
    parser.add_argument(
        "--image",
        type=str,
        default=str(Path("my_test") / "input_images" / "table.png"),
        help="Input image file path (png/jpg).",
    )
    parser.add_argument(
        "--server",
        type=str,
        default="http://127.0.0.1:38000",
        help="Server base URL.",
    )
    parser.add_argument(
        "--out-dir",
        type=str,
        default=str(Path("my_test") / "output_results"),
        help="Root directory to write test run outputs.",
    )
    parser.add_argument(
        "--save-rmbg",
        action="store_true",
        help="Also save the /remove-background result PNG for inspection.",
    )
    return parser.parse_args()


def _resolve_test_image(image_arg: str) -> Path:
    image = Path(image_arg)
    if image.exists():
        return image

    # Backward-compatible fallback if dedicated input dir is not prepared yet.
    fallback = Path("models") / "lgm" / "LGM-main" / "data_test" / "catstatue_rgba.png"
    if fallback.exists():
        print(f"Warning: input image not found: {image}")
        print(f"         fallback to default sample: {fallback}")
        return fallback

    return image


def _prepare_run_dirs(out_root: Path, image_name: str) -> dict[str, Path]:
    stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
    run_dir = out_root / f"run_{stamp}_{Path(image_name).stem}"
    input_dir = run_dir / "input"
    intermediates_dir = run_dir / "intermediates"
    model_dir = run_dir / "model"
    metadata_dir = run_dir / "metadata"

    for d in [input_dir, intermediates_dir, model_dir, metadata_dir]:
        d.mkdir(parents=True, exist_ok=True)

    return {
        "run_dir": run_dir,
        "input_dir": input_dir,
        "intermediates_dir": intermediates_dir,
        "model_dir": model_dir,
        "metadata_dir": metadata_dir,
    }


async def test_pipeline(args: argparse.Namespace):
    """Test the full pipeline: remove-bg -> multiview -> lgm."""
    
    # Configuration
    test_image = _resolve_test_image(args.image)
    server_url = args.server.rstrip("/")
    out_root = Path(args.out_dir)
    out_root.mkdir(parents=True, exist_ok=True)
    dirs = _prepare_run_dirs(out_root, test_image.name)
    
    if not test_image.exists():
        print(f"Error: test image not found: {test_image}")
        return False

    input_copy = dirs["input_dir"] / test_image.name
    input_copy.write_bytes(test_image.read_bytes())
    
    print(f"Using test image: {test_image}")
    print(f"Server URL: {server_url}")
    print(f"Run directory: {dirs['run_dir']}")
    print(f"Input copy: {input_copy}")
    print()
    
    # First run may need to download models; keep timeout generous.
    async with httpx.AsyncClient(timeout=1800.0) as client:
        # 1. Health check
        print("[1/4] Testing /health endpoint...")
        try:
            resp = await client.get(f"{server_url}/api/v1/health")
            print(f"  Status: {resp.status_code}")
            print(f"  Response: {resp.json()}")
            print()
        except Exception as e:
            print(f"  ERROR: {e}")
            return False
        
        # 2. Remove background
        print("[2/4] Testing /remove-background...")
        try:
            with open(test_image, "rb") as f:
                files = {"image": f}
                resp = await client.post(f"{server_url}/api/v1/reconstruction/remove-background", files=files)
            print(f"  Status: {resp.status_code}")
            if resp.status_code == 200:
                print(f"  Result: PNG image (bytes={len(resp.content)})")
                if args.save_rmbg:
                    rmbg_path = dirs["intermediates_dir"] / f"rmbg_{test_image.stem}.png"
                    rmbg_path.write_bytes(resp.content)
                    print(f"  Saved: {rmbg_path}")
            else:
                print(f"  Response: {resp.text[:200]}")
            print()
        except Exception as e:
            print(f"  ERROR: {e}")
            return False
        
        # 3. Full pipeline
        print("[3/4] Testing /pipeline (full reconstruction)...")
        print("  (This will take ~30-60 seconds; doing remove-bg -> multiview -> lgm)")
        try:
            with open(test_image, "rb") as f:
                files = {"image": f}
                # Send dimensions as form data
                data = {
                    "width": "10.0", 
                    "height": "20.0", 
                    "length": "5.0"
                }
                resp = await client.post(
                    f"{server_url}/api/v1/reconstruction/pipeline", 
                    files=files, 
                    data=data,
                    timeout=1800.0
                )
            print(f"  Status: {resp.status_code}")
            if resp.status_code == 200:
                result = resp.json()
                pipeline_json = dirs["metadata_dir"] / "pipeline_response.json"
                pipeline_json.write_text(json.dumps(result, ensure_ascii=False, indent=2), encoding="utf-8")
                print(f"  Result:")
                if "dimensions" in result:
                    print(f"    dimensions: {result['dimensions']}")
                print(f"    task_id: {result.get('task_id')}")
                print(f"    status: {result.get('status')}")
                print(f"    model_url: {result.get('model_url')}")
                print(f"    processing_time_ms: {result.get('processing_time_ms')}")
                print(f"    saved_response: {pipeline_json}")
                
                # 4. Try to download the model
                if result.get('model_url'):
                    print()
                    print("[4/4] Testing /download endpoint...")
                    task_id = result['task_id']
                    dl_url = f"{server_url}/api/v1/reconstruction/download/{task_id}?format=ply"
                    print(f"  Downloading: {dl_url}")
                    try:
                        dl_resp = await client.get(dl_url)
                        if dl_resp.status_code == 200:
                            output_path = dirs["model_dir"] / f"test_output_{task_id}.ply"
                            output_path.write_bytes(dl_resp.content)
                            print(f"  ✓ Downloaded {len(dl_resp.content)} bytes to: {output_path}")
                            summary_path = dirs["metadata_dir"] / "summary.txt"
                            summary_path.write_text(
                                "\n".join(
                                    [
                                        f"image={test_image}",
                                        f"server={server_url}",
                                        f"task_id={task_id}",
                                        f"model={output_path}",
                                        f"run_dir={dirs['run_dir']}",
                                    ]
                                ),
                                encoding="utf-8",
                            )
                            return True
                        else:
                            print(f"  ✗ Download failed: {dl_resp.status_code}")
                            return False
                    except Exception as e:
                        print(f"  ERROR during download: {e}")
                        return False
            else:
                print(f"  Error response: {resp.text[:500]}")
                return False
        except asyncio.TimeoutError:
            print(f"  ERROR: Request timeout (pipeline took too long)")
            return False
        except Exception as e:
            print(f"  ERROR: {e}")
            import traceback
            traceback.print_exc()
            return False
    
    return True

if __name__ == "__main__":
    args = _parse_args()
    success = asyncio.run(test_pipeline(args))
    sys.exit(0 if success else 1)
