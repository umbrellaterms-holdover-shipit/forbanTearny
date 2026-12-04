from forbantearny.config import resource_path
from waves.chaos.keflex import Keflex
import matplotlib.pyplot as plt
import os
import random
from collections import Counter
import time

source_dir = str(resource_path('runtime') / 'genetic_sources')
#asv = Keflex.from_filepath(os.path.join(source_dir, 'asv.txt'))
filename = random.choice(os.listdir(source_dir))
genetic = Keflex.from_filepath(os.path.join(source_dir, filename))

num_trials = 1_000_000
start = time.perf_counter()
asv_trials = [genetic.randint(1, 100) for _ in range(num_trials)]
print(f"ASV done in {time.perf_counter() - start:.2f} seconds")
start = time.perf_counter()
random_trials = [random.randint(1, 100) for _ in range(num_trials)]
print(f"Random done in {time.perf_counter() - start:.2f} seconds")

# Data Weranginlgy
numbers = list(range(1, 101))
counts = Counter(asv_trials)
frequencies = [counts[n] for n in numbers]

# Render bar chart
plt.figure(figsize=(12,5))
plt.bar(numbers, frequencies, color="skyblue", edgecolor="black", linewidth=0.5)
plt.title(f"Selection Distribution for {filename}")
plt.xlabel("Number")
plt.ylabel("Count")
plt.tight_layout()
plt.show()
