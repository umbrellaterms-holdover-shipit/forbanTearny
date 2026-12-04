import time
from pathlib import Path

from PIL import Image
from stable_diffusion_cpp import StableDiffusion

import math
from PIL import Image

def resize_for_sd(image: Image.Image, max_pixels=512 * 512):
    width, height = image.size
    ratio = width / height

    candidates = []

    for w in range(64, max_pixels // 64 + 1, 64):
        if w > width:
            continue

        for h in range(64, min(height, max_pixels // w) + 1, 64):
            area = w * h
            ratio_error = abs(math.log((w / h) / ratio))
            area_loss = 1 - area / max_pixels

            score = ratio_error + 0.2 * area_loss
            candidates.append((score, w, h))

    if not candidates:
        raise ValueError("No valid dimensions without upscaling")

    _, new_width, new_height = min(candidates)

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

# ===== CONFIG =====
MODEL_FOLDER = Path("C:/Users/Admin/Downloads/StableDiffusionModels")
MODEL = MODEL_FOLDER / "dreamshaper_8.safetensors"


WIDTH = 512
HEIGHT = 512
INPUT_IMAGE = None

ART_FOLDER = Path("C:/Users/Admin/Pictures/Art")
INPUT_IMAGE_PATH = ART_FOLDER / "Untitled3.jpg"
INPUT_IMAGE = Image.open(INPUT_IMAGE_PATH)
INPUT_IMAGE, WIDTH, HEIGHT = resize_for_sd(INPUT_IMAGE)


PROMPT = "beautiful naked woman, 1girl, solo, looking at viewer, " \
"long hair, detailed face, realistic, cinematic lighting, soft lighting," \
" high quality, masterpiece, best quality, 8k"
NEGATIVE_PROMPT = "blurry, distorted, low quality , bad anatomy, bad proportions, extra limbs, cloned face, " \
"disfigured, deformed, cross-eye, body out of frame, bad art, bad anatomy, fuzzy, out of focus, extra limbs, " \
"cloned face, disfigured, gross proportions, malformed limbs"

OUTPUT_IMAGE = "output.png"


STEPS = 5
CFG = 12.0
STRENGTH = 1.0
SEED = 42
SAMPLER = "euler"

# ==================

print("Loading model...")
start = time.perf_counter()
cpu_start = time.process_time()

print(f"Model path: {MODEL.absolute()}", 'exists', MODEL.exists())   
sd = StableDiffusion(model_path=str(MODEL), n_threads=4)

print(f"Model loaded in {time.perf_counter() - start:.1f}s")

print("Generating...")
start = time.perf_counter()

images = sd.generate_image(
    prompt=PROMPT,
    negative_prompt=NEGATIVE_PROMPT,
    init_image=INPUT_IMAGE,
    width=WIDTH,
    height=HEIGHT,
    sample_steps=STEPS,
    cfg_scale=CFG,
    strength=STRENGTH,
    seed=SEED,
    sample_method=SAMPLER,
)

elapsed = time.perf_counter() - start

if not images:
    raise RuntimeError("Generation failed")

Path(OUTPUT_IMAGE).parent.mkdir(parents=True, exist_ok=True)
images[0].save(OUTPUT_IMAGE)

cpu = time.process_time() - cpu_start

print(f"Saved: {OUTPUT_IMAGE}")
print(f"Wall time: {elapsed:.1f}s")
print(f"CPU time:  {cpu:.1f}s")
print(f"Effective CPU cores: {cpu / elapsed:.2f}")
print(f"Generation time: {pretty_time(elapsed)}")