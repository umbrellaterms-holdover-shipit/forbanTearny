
import math
import time
from pathlib import Path

import torch
from PIL import Image
from diffusers import (
    StableDiffusionImg2ImgPipeline,
    EulerDiscreteScheduler,
)


# ============================================================
# Configuration
# ============================================================

MODEL = Path(
    "C:/Users/Admin/Downloads/StableDiffusionModels/dreamshaper_8.safetensors"
)

ART_FOLDER = Path("C:/Users/Admin/Pictures/Art")
SOURCE_IMAGES = [
    ART_FOLDER / "Untitled4.jpg",
    ART_FOLDER / "Untitled3.jpg",
    ART_FOLDER / "Untitled1.jpg",
]

OUTPUT_FOLDER = Path.cwd() / "sd-images"

MAX_PIXELS = 512 * 512
TARGET_WIDTH = 384
TARGET_HEIGHT = 640
MAX_STEPS = 25
MIN_STEPS = 10

PROMPT = (
    "beautiful naked woman, 1girl, solo, looking at viewer, "
    "long hair, detailed face, realistic, cinematic lighting, "
    "soft lighting, high quality, masterpiece, best quality, 8k"
)

NEGATIVE_PROMPT = (
    "blurry, distorted, low quality, bad anatomy, bad proportions, "
    "extra limbs, cloned face, disfigured, deformed, cross-eye, "
    "body out of frame, bad art, bad anatomy, fuzzy, out of focus, "
    "extra limbs, cloned face, disfigured, gross proportions, "
    "malformed limbs"
)

CFG = 12.0
STRENGTH = 0.67
SEED = 42
THREADS = 4


# ============================================================
# Image preparation
# ============================================================

def resize_for_sd(image, max_pixels=MAX_PIXELS):
    """Fit an image within the pixel budget using 64px increments."""
    width, height = image.size
    ratio = width / height
    best = None

    for w in range(64, min(width, max_pixels // 64) + 1, 64):
        for h in range(64, min(height, max_pixels // w) + 1, 64):
            area = w * h
            ratio_error = abs(math.log((w / h) / ratio))
            area_loss = 1 - area / max_pixels

            score = ratio_error + 0.2 * area_loss
            candidate = (score, -area, w, h)

            if best is None or candidate < best:
                best = candidate

    if best is None:
        raise ValueError("Image is too small for 64px dimensions")

    _, _, new_width, new_height = best

    return (
        image.resize(
            (new_width, new_height),
            Image.Resampling.LANCZOS,
        ),
        new_width,
        new_height,
    )


def prepare_image(path):
    with Image.open(path) as source:
        image = source.convert("RGB")
    
    image = image.resize((TARGET_WIDTH, TARGET_HEIGHT), Image.Resampling.LANCZOS)
    return image, TARGET_WIDTH, TARGET_HEIGHT


# ============================================================
# Generation
# ============================================================

def load_pipeline():
    pipe = StableDiffusionImg2ImgPipeline.from_single_file(
        str(MODEL),
        torch_dtype=torch.float32,
        use_safetensors=True,
    )

    pipe.scheduler = EulerDiscreteScheduler.from_config(
        pipe.scheduler.config
    )

    return pipe.to("cpu")


def generate(pipe, image, steps):
    generator = torch.Generator(device="cpu").manual_seed(SEED)

    with torch.inference_mode():
        result = pipe(
            prompt=PROMPT,
            negative_prompt=NEGATIVE_PROMPT,
            image=image,
            num_inference_steps=steps,
            guidance_scale=CFG,
            strength=STRENGTH,
            generator=generator,
        )

    return result.images[0]


def pretty_time(seconds):
    hours, remainder = divmod(seconds, 3600)
    minutes, seconds = divmod(remainder, 60)

    if hours >= 1:
        return f"{int(hours)}h {int(minutes)}m {seconds:.1f}s"
    if minutes >= 1:
        return f"{int(minutes)}m {seconds:.1f}s"
    return f"{seconds:.2f}s"


# ============================================================
# Execution
# ============================================================

def main():
    torch.set_num_threads(THREADS)
    OUTPUT_FOLDER.mkdir(parents=True, exist_ok=True)

    print(f"Loading model: {MODEL.name}")
    start = time.perf_counter()

    pipe = load_pipeline()

    print(
        f"Loaded in {pretty_time(time.perf_counter() - start)}"
    )

    total_start = time.perf_counter()

    for source_path in SOURCE_IMAGES:
        image, width, height = prepare_image(source_path)

        print(f"\nSource: {source_path.name} ({width}x{height})")

        for steps in range(MAX_STEPS, MIN_STEPS - 1, -1):
            output_path = (
                OUTPUT_FOLDER / f"{steps}{source_path.stem}.png"
            )

            print(
                f"  Steps: {steps:2d} ... ",
                end="",
                flush=True,
            )

            start = time.perf_counter()

            result = generate(pipe, image, steps)
            result.save(output_path)

            elapsed = time.perf_counter() - start

            print(
                f"{pretty_time(elapsed)} -> {output_path.name}"
            )

    print(
        f"\nFinished in "
        f"{pretty_time(time.perf_counter() - total_start)}"
    )
    print(f"Output folder: {OUTPUT_FOLDER}")


if __name__ == "__main__":
    main()
