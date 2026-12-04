import os
import time
import requests

# 1. Configuration
ACCESS_KEY = "3M1_6NSn4B9yyq0GRhdPIBCH1ycIL08Af9yuG36uySA"
TARGET_COUNT = 30
BATCH_SIZE = 30  # Max allowed by Unsplash per call

OUTPUT_DIR = "C:/Users/Admin/Downloads/unsplash_random_images"

# Create output folder
os.makedirs(OUTPUT_DIR, exist_ok=True)

headers = {"Authorization": f"Client-ID {ACCESS_KEY}"}

downloaded = 0

print(f"Starting download of {TARGET_COUNT} images...")

# 2. Fetch and Download Loop
while downloaded < TARGET_COUNT:
    count_to_fetch = min(BATCH_SIZE, TARGET_COUNT - downloaded)

    # API batch call: fetches JSON metadata for up to 30 images at once
    url = f"https://api.unsplash.com/photos/random?count={count_to_fetch}"
    response = requests.get(url, headers=headers)

    if response.status_code != 200:
        print(f"Error fetching metadata batch: {response.status_code} - {response.text}")
        break

    photos = response.json()

    for photo in photos:
        photo_id = photo["id"]

        # Track download per Unsplash guidelines
        download_location_url = photo["links"]["download_location"]
        track_resp = requests.get(download_location_url, headers=headers)

        if track_resp.status_code == 200:
            image_url = track_resp.json()["url"]
        else:
            image_url = photo["urls"]["raw"]

        # Download individual binary file
        img_data = requests.get(image_url).content
        filename = os.path.join(OUTPUT_DIR, f"image_{downloaded + 1:03d}_{photo_id}.jpg")

        with open(filename, "wb") as f:
            f.write(img_data)

        downloaded += 1
        print(f"Saved [{downloaded}/{TARGET_COUNT}]: {filename}")

        # Politeness sleep between file downloads (0.5 seconds)
        time.sleep(0.1)

    # Extra politeness sleep between metadata API calls (1.0 second)
    time.sleep(1.0)

print("\nDone!")