from forbantearny.config import resource_path
import numpy as np
import pickle
import os
import string

def load_bytes_as_genome_strand(data:bytes, target_size):
    arr = np.frombuffer(data, dtype=np.uint8)
    
    arr = pad_array_to_size(arr, target_size)
        
    return arr

def pad_array_to_size(arr, size):
    if len(arr) < size:
        padding = np.full(size - len(arr), 0x00, dtype=np.uint8)
        arr = np.concatenate((arr, padding))
    return arr

def load_file_as_genome_strand(file_path, target_size):
    """
    Loads a file into a numpy uint8 array.
    Pads with Zeroes (0x00) up to target_size. No truncation.
    """
    with open(file_path, "rb") as f:
        data = f.read()

    return load_bytes_as_genome_strand(data, target_size)

def load_object_as_genome_strand(an_object, target_size):
    data = bytes(pickle.dumps(an_object))
    return load_bytes_as_genome_strand(data, target_size)

def combine_gamete(strand_a, strand_b, mask):
    gamete = (strand_a & mask) | (strand_b & ~mask)
    return gamete

def xor_strands(strand_a, strand_b):
    return strand_a ^ strand_b

def and_strands(strand_a, strand_b):
    return strand_a & strand_b

def or_strands(strand_a, strand_b):
    return strand_a | strand_b

def load_genetic_sources(source_dir):
    return os.listdir(source_dir)

def generate_gamete_name(gamete_string, target_length=8):
    chars = []
    for char in gamete_string:
        if char in string.ascii_letters:
            chars.append(char)
        if len(chars) >= target_length:
            return ''.join(chars)

def combine_file_and_object_with_random_mask(a_filepath, an_object, min_size):
    strand1 = load_file_as_genome_strand(a_filepath, min_size)
    min_size = max(len(strand1), min_size)
    strand2 = load_object_as_genome_strand(an_object, min_size)
    min_size = max(len(strand1), len(strand2), min_size)
    mask = np.frombuffer(np.random.bytes(min_size), dtype=np.uint8)
    gamete = combine_gamete(strand1, strand2, mask)
    return gamete

def combine_three_files(filepath_a, filepath_b,filepath_c, min_size=0):
    strand_a = load_file_as_genome_strand(filepath_a, min_size)
    min_size = max(len(strand_a), min_size)
    strand_b = load_file_as_genome_strand(filepath_b, min_size)
    min_size = max(len(strand_a), len(strand_b), min_size)
    strand_c = load_file_as_genome_strand(filepath_c, min_size)
    min_size = max(len(strand_a), len(strand_b), len(strand_c), min_size)
    strand_a = pad_array_to_size(strand_a, min_size)
    strand_b = pad_array_to_size(strand_b, min_size)
    strand_c = pad_array_to_size(strand_c, min_size)
    gamete = combine_gamete(strand_a, strand_b, strand_c)
    return gamete

def write_gamete(gamete, to_dir, extension='txt', vocalize=True):
    gamete_bytes = gamete.tobytes()
    gamete_string = gamete_bytes.decode('utf-8', errors='ignore')
    gamete_name = generate_gamete_name(gamete_string)
    filename = f'{gamete_name}.{extension}'
    filepath = os.path.join(to_dir, filename)
    with open(filepath, 'wb') as f:
        f.write(gamete_bytes)
    if vocalize:
        print("Wrote gamete to", filepath)


if __name__ == "__main__":
    print("Loading genetic sources")
    first_n = 3
    source_dir = str(resource_path('runtime') / 'genetic_sources')
    target_size = 10_000
    genetic_sources = load_genetic_sources(source_dir)
    print(f"Found {len(genetic_sources)} sources, first {first_n}:", genetic_sources[:first_n])
    print("Loading file as gamete")
    filepath = os.path.join(source_dir, genetic_sources[4])
    print("Combining strands")
    gamete = combine_file_and_object_with_random_mask(filepath, load_genetic_sources, target_size)
    write_gamete(gamete, source_dir)

    