from forbantearny.config import resource_path
import waves.chaos.gametes as gametes
import random
import os
import time
import numpy as np

class Keflex(random.Random):

    @classmethod
    def from_filepath(self, filepath):
        array = gametes.load_file_as_genome_strand(filepath, target_size=0)
        return Keflex(array, name=os.path.split(filepath)[-1], path=filepath)

    def __init__(self, arr: np.ndarray, offset_by_clock: bool = True, name:str="", path=""):
        if arr.size == 0:
            raise ValueError("Array cannot be empty.")
            
        self.array = arr
        self.name = name
        self.path = path
        
        # Start at a clock-based offset if requested
        if offset_by_clock:
            self._byte_ptr = time.time_ns() % len(self._data)
        else:
            self._byte_ptr = 0

        self._bit_buffer = 0
        self._bits_in_buffer = 0
        super().__init__()

    @property
    def _data(self):
        return self.array.astype(np.uint8, copy=False).ravel()

    def ingest(self, an_object):
        new_gamete = gametes.load_object_as_genome_strand(an_object, len(self._data))
        if len(new_gamete) < len(self._data):
            new_gamete = gametes.pad_array_to_size(new_gamete, len(self._data))
        else:
            self.array = gametes.pad_array_to_size(self.array, len(new_gamete))
        self.array = np.roll(self.array, self._byte_ptr)
        self.array = gametes.xor_strands(self.array, new_gamete)

    def _get_next_byte(self) -> int:
        # Fetch current byte
        b = int(self._data[self._byte_ptr])
        # Increment pointer and wrap around to index 0 when reaching the end
        self._byte_ptr = (self._byte_ptr + 1) % len(self._data)
        return b

    def getrandbits(self, k: int) -> int:
        if k <= 0:
            raise ValueError("number of bits must be > 0")
        
        # Read enough bytes from the array loop to satisfy 'k' bits
        while self._bits_in_buffer < k:
            next_byte = self._get_next_byte()
            self._bit_buffer |= (next_byte << self._bits_in_buffer)
            self._bits_in_buffer += 8

        # Extract 'k' bits from the low end of the buffer
        mask = (1 << k) - 1
        result = self._bit_buffer & mask
        
        # Discard used bits
        self._bit_buffer >>= k
        self._bits_in_buffer -= k
        
        return result

    def random(self) -> float:
        # standard CPython random() requests 53 bits for float64 precision
        return self.getrandbits(53) * (2 ** -53)

    def seed(self, *args, **kw): 
        pass

    def getstate(self): 
        return (self._byte_ptr, self._bit_buffer, self._bits_in_buffer)

    def setstate(self, state): 
        self._byte_ptr, self._bit_buffer, self._bits_in_buffer = state

def get_keflex(source_dir=None):
    source_dir = str(resource_path('runtime') / 'genetic_sources') if source_dir is None else source_dir
    genetic_sources = gametes.load_genetic_sources(source_dir)
    filename = random.choice(genetic_sources)
    filepath = os.path.join(source_dir, filename)
    return Keflex.from_filepath(filepath)

if __name__ == "__main__":
    source_dir = str(resource_path('runtime') / 'genetic_sources')
    genetic_sources = gametes.load_genetic_sources(source_dir)
    for _ in range(25):
        filenames = random.sample(genetic_sources, k=3)
        filenames = [os.path.join(source_dir, f) for f in filenames]
        gamete = gametes.combine_three_files(*filenames, min_size=0)
        gametes.write_gamete(gamete, source_dir)

    filenames = random.sample(genetic_sources, k=3)
    filenames = [os.path.join(source_dir, f) for f in filenames]
    gamete = gametes.combine_three_files(*filenames, min_size=0)
    gametes.write_gamete(gamete, source_dir)
    print("Producing Keflex from New Gamete")
    new_keflex = Keflex(gamete)
    print("Producing Keflex from file")
    file_keflex = Keflex.from_filepath(filenames[0])
    print("Randoms")
    print(new_keflex.randint(1,100))
    print(file_keflex.randint(1,100))
    print("Choice")
    print(new_keflex.choice(['a', 'b', 'c', 'd', print]))
    