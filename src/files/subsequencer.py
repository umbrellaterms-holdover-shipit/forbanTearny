import os
import tqdm
from collections import defaultdict, Counter
from waves.chaos import gametes
import numpy as np
import json

filenames_index_dir = 'index/filenames_by_hash'
files = []
for filename in os.listdir(filenames_index_dir):
    filepath = os.path.join(filenames_index_dir, filename)
    with open(filepath, encoding='utf-8') as f:
        lines = f.readlines()
    files += [x.split(' - ') for x in lines]


byte_sequences = defaultdict(lambda:list())
byte_sequence_counter = Counter()
try:
    for filepath_hash, filepath in tqdm.tqdm(files, desc="Doing cool shit"):
        filepath = filepath.strip()
        try:
            arr = gametes.load_file_as_genome_strand(filepath, 0)
        except PermissionError:
            print(f"Could not load {filepath}, skipping")
            continue
        window_size = 5
        if len(arr) < window_size:
            continue
        windows = np.lib.stride_tricks.sliding_window_view(arr, window_shape=window_size)
        for window in windows:
            key = '-'.join(map(str, window))
            byte_sequence_counter[key] += 1
            byte_sequences[key].append(filepath_hash)
except KeyboardInterrupt:
    print("Stopping...")
except ValueError:
    print("hiccup")
finally:
    keys_to_remove = []
    for key in byte_sequence_counter:
        if byte_sequence_counter[key] < 3:
            keys_to_remove.append(key)
    for key in keys_to_remove:
        byte_sequence_counter.pop(key)
        byte_sequences.pop(key)
    with open('index/byte_sequence_counter.json', 'w') as f:
        json.dump(byte_sequence_counter, f)
    with open('index/byte_sequences.json', 'w', encoding='utf-8') as f:
        json.dump(byte_sequences, f)
