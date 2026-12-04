
import math
import time
from pathlib import Path

SLOW_SHIT = time.perf_counter()

import torch
from PIL import Image
from diffusers import (
    StableDiffusionPipeline,
    StableDiffusionImg2ImgPipeline,
    StableDiffusionXLPipeline,
    StableDiffusionXLImg2ImgPipeline,
    EulerDiscreteScheduler,
    DPMSolverMultistepScheduler,
)


# ============================================================
# Configuration
# ============================================================

MODEL_FOLDER = Path("C:/Users/Admin/Downloads/StableDiffusionModels")
MODEL = MODEL_FOLDER / "dreamshaper_8.safetensors"

MODEL_TYPE = "sd15"  # "sd15" or "sdxl"

ART_FOLDER = Path("C:/Users/Admin/Pictures/Art")
INPUT_IMAGE_PATH = ART_FOLDER / "Untitled3.jpg"
# INPUT_IMAGE_PATH = None  # txt2img

OUTPUT_IMAGE = Path("output.png")

MAX_PIXELS = 512 * 512
WIDTH = 512
HEIGHT = 512

PROMPT = (
    "beautiful naked woman, 1girl, solo, looking at viewer, "
    "long hair, detailed face, realistic, cinematic lighting, soft lighting, "
    "high quality, masterpiece, best quality, 8k"
)

NEGATIVE_PROMPT = (
    "blurry, distorted, low quality, bad anatomy, bad proportions, "
    "extra limbs, cloned face, disfigured, deformed, cross-eye, "
    "body out of frame, bad art, fuzzy, out of focus, "
    "gross proportions, malformed limbs"
)

STEPS = 8
CFG = 12.0
STRENGTH = 0.67
SEED = 42

SAMPLER = "euler"  # "euler" or "dpmpp_2m_karras"
THREADS = 8

DEVICE = "cpu"
DTYPE = torch.float32


# ============================================================
# Utilities
# ============================================================

def resize_for_sd(image: Image.Image, max_pixels=MAX_PIXELS):
    width, height = image.size
    ratio = width / height

    candidates = []

    for w in range(64, max_pixels // 64 + 1, 64):
        if w > width:
            continue

        for h in range(
            64,
            min(height, max_pixels // w) + 1,
            64,
        ):
            area = w * h
            ratio_error = abs(math.log((w / h) / ratio))
            area_loss = 1 - area / max_pixels

            score = ratio_error + 0.2 * area_loss
            candidates.append((score, -area, w, h))

    if not candidates:
        raise ValueError("No valid dimensions without upscaling")

    _, _, new_width, new_height = min(candidates)

    image = image.resize(
        (new_width, new_height),
        Image.Resampling.LANCZOS,
    )

    return image, new_width, new_height


def pretty_time(seconds):
    minutes, seconds = divmod(seconds, 60)
    hours, minutes = divmod(int(minutes), 60)

    if hours:
        return f"{hours}h {minutes}m {seconds:.1f}s"
    if minutes:
        return f"{minutes}m {seconds:.1f}s"
    return f"{seconds:.2f}s"


# ============================================================
# Model
# ============================================================

def load_pipeline(model_path, model_type, img2img):
    pipelines = {
        ("sd15", False): StableDiffusionPipeline,
        ("sd15", True): StableDiffusionImg2ImgPipeline,
        ("sdxl", False): StableDiffusionXLPipeline,
        ("sdxl", True): StableDiffusionXLImg2ImgPipeline,
    }

    pipeline_class = pipelines[(model_type, img2img)]

    pipe = pipeline_class.from_single_file(
        str(model_path),
        torch_dtype=DTYPE,
        use_safetensors=True,
    )

    if SAMPLER == "euler":
        pipe.scheduler = EulerDiscreteScheduler.from_config(
            pipe.scheduler.config
        )

    elif SAMPLER == "dpmpp_2m_karras":
        pipe.scheduler = DPMSolverMultistepScheduler.from_config(
            pipe.scheduler.config,
            algorithm_type="dpmsolver++",
            solver_order=2,
            use_karras_sigmas=True,
        )

    else:
        raise ValueError(f"Unknown sampler: {SAMPLER}")

    return pipe.to(DEVICE)


# ============================================================
# Main
# ============================================================

def main():
    torch.set_num_threads(THREADS)

    img2img = INPUT_IMAGE_PATH is not None

    image = None
    width, height = WIDTH, HEIGHT

    if img2img:
        with Image.open(INPUT_IMAGE_PATH) as source:
            image = source.convert("RGB")

        image, width, height = resize_for_sd(image)

    print(f"Model: {MODEL}")
    print(f"Exists: {MODEL.exists()}")
    print(f"Mode: {'img2img' if img2img else 'txt2img'}")
    print(f"Resolution: {width}x{height}")
    print(f"Threads: {THREADS}")
    print(f"Sampler: {SAMPLER}")

    print("\nLoading model...")
    start = time.perf_counter()

    pipe = load_pipeline(MODEL, MODEL_TYPE, img2img)

    print(f"Model loaded in {pretty_time(time.perf_counter() - start)}")

    generator = torch.Generator(device="cpu").manual_seed(SEED)

    params = {
        "prompt": PROMPT,
        "negative_prompt": NEGATIVE_PROMPT,
        "num_inference_steps": STEPS,
        "guidance_scale": CFG,
        "generator": generator,
    }

    if img2img:
        params.update(
            image=image,
            strength=STRENGTH,
        )
    else:
        params.update(
            width=width,
            height=height,
        )

    print("\nGenerating...")

    wall_start = time.perf_counter()
    cpu_start = time.process_time()

    with torch.inference_mode():
        result = pipe(**params).images[0]

    wall = time.perf_counter() - wall_start
    cpu = time.process_time() - cpu_start

    OUTPUT_IMAGE.parent.mkdir(parents=True, exist_ok=True)
    result.save(OUTPUT_IMAGE)

    print(f"\nSaved: {OUTPUT_IMAGE}")
    print(f"Wall time: {pretty_time(wall)}")
    print(f"CPU time: {pretty_time(cpu)}")
    print(f"Effective CPU cores: {cpu / wall:.2f}")


if __name__ == "__main__":
    setup_time = time.perf_counter() - SLOW_SHIT
    main()
    print(f"Setup Time: {pretty_time(setup_time)}")
