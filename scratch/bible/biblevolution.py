from forbantearny.config import resource_path
import os
import sys
import time
import glob
import numpy as np
from elasticsearch import Elasticsearch, helpers

# ---------------------------------------------------------------------------
# Configuration & Constants
# ---------------------------------------------------------------------------
ES_HOST = "http://localhost:9200"
INDEX_NAME = "bible_multilingual_reference"
BIBLES_DIR = os.path.join(resource_path('runtime'), "bibles")

# Genetic Algorithm Hyperparameters
POPULATION_SIZE = 100
SURVIVOR_COUNT = 10     # Top 10% kept
NUM_GENERATIONS = 500
SAMPLE_BLOCK_SIZE = 1024  # 1 KB window for ES evaluation
NUM_SAMPLES = 50         # Number of evaluation windows sampled across the genome

# ---------------------------------------------------------------------------
# 1. File Discovery & Dynamic Sizing
# ---------------------------------------------------------------------------
def discover_bibles(base_dir=BIBLES_DIR):
    """
    Finds all .txt files in var/bibles/<lang>/somename.txt 
    Returns a list of tuples: (lang_code, filepath) and the max file size.
    """
    bible_files = []
    search_pattern = os.path.join(base_dir, "*", "*.txt")
    
    max_size = 0
    
    for filepath in glob.glob(search_pattern):
        lang = os.path.basename(os.path.dirname(filepath))
        bible_files.append((lang, filepath))
        
        file_size = os.path.getsize(filepath)
        if file_size > max_size:
            max_size = file_size
            
    print(f"[+] Discovered {len(bible_files)} translations in {base_dir}")
    print(f"[+] Maximum translation size found: {max_size / (1024*1024):.2f} MB ({max_size} bytes)")
    
    return bible_files, max_size

def load_genome_strand(file_path, target_size):
    """
    Loads a file into a numpy uint8 array.
    Pads with ASCII spaces (0x20) up to target_size. No truncation.
    """
    with open(file_path, "rb") as f:
        data = f.read()
        
    arr = np.frombuffer(data, dtype=np.uint8)
    
    if len(arr) < target_size:
        padding = np.full(target_size - len(arr), 0x20, dtype=np.uint8)
        arr = np.concatenate((arr, padding))
        
    return arr

# ---------------------------------------------------------------------------
# 2. Elasticsearch Reference Oracle Setup
# ---------------------------------------------------------------------------
def init_elasticsearch():
    es = Elasticsearch(ES_HOST)
    try:
        es.info()
        print(f"[+] Connected to Elasticsearch at {ES_HOST}")
        
    except Exception as e:
        print(f"[!] Error connecting to Elasticsearch: {e}")
        sys.exit(1)

    if not es.indices.exists(index=INDEX_NAME):
        mapping = {
            "mappings": {
                "properties": {
                    "translation_id": {"type": "keyword"},
                    "lang": {"type": "keyword"},
                    "content": {"type": "text", "analyzer": "standard"}
                }
            }
        }
        es.indices.create(index=INDEX_NAME, body=mapping)
        print(f"[+] Created index '{INDEX_NAME}'.")
        
    return es

def index_reference_translations(es, bible_files):
    """
    Indexes all discovered translations into Elasticsearch.
    """
    actions = []
    for lang, file_path in bible_files:
        with open(file_path, "r", encoding="utf-8", errors="ignore") as f:
            chunk_id = 0
            while True:
                chunk = f.read(4096)
                if not chunk:
                    break
                doc = {
                    "_index": INDEX_NAME,
                    "_source": {
                        "translation_id": os.path.basename(file_path),
                        "lang": lang,
                        "content": chunk
                    }
                }
                actions.append(doc)
                chunk_id += 1
        print(f"    -> Indexed {chunk_id} chunks for [{lang}] {os.path.basename(file_path)}")
            
    if actions:
        helpers.bulk(es, actions)
        es.indices.refresh(index=INDEX_NAME)
        print(f"[+] Indexed {len(actions)} total reference chunks into Elasticsearch.\n")

# ---------------------------------------------------------------------------
# 3. Biological Operations (Gametogenesis, Meiosis, Crossover)
# ---------------------------------------------------------------------------
def generate_gamete(strand_a, strand_b, target_size):
    mask = np.frombuffer(np.random.bytes(target_size), dtype=np.uint8)
    gamete = (strand_a & mask) | (strand_b & ~mask)
    return gamete

def fertilize(gamete_a, gamete_b):
    return (gamete_a, gamete_b)

# ---------------------------------------------------------------------------
# 4. Fitness Evaluation & Garbage Filtration
# ---------------------------------------------------------------------------
def evaluate_fitness(es, child_haploid, target_size):
    clean_text = child_haploid.tobytes().decode('utf-8', errors='ignore')
    total_len = len(clean_text)
    
    if total_len == 0:
        return 0.0
    
    total_score = 0.0
    offsets = np.linspace(0, max(0, total_len - SAMPLE_BLOCK_SIZE), num=NUM_SAMPLES, dtype=int)
    
    for offset in offsets:
        sample_chunk = clean_text[offset : offset + SAMPLE_BLOCK_SIZE].strip()
        if len(sample_chunk) < 20:
            continue
            
        try:
            response = es.search(
                index=INDEX_NAME,
                body={
                    "query": {
                        "match_phrase": {
                            "content": {
                                "query": sample_chunk[:128], 
                                "slop": 10
                            }
                        }
                    }
                }
            )
            hits = response['hits']['hits']
            if hits:
                total_score += response['hits']['max_score']
        except Exception:
            pass 
            
    purity_ratio = total_len / target_size
    return total_score * purity_ratio

# ---------------------------------------------------------------------------
# 5. Generational Loop (Selective Breeding)
# ---------------------------------------------------------------------------
def run_breeding_program(es, starting_diploids, target_size):
    population = starting_diploids
    
    print(f"\n[+] Starting Evolutionary Loop across {NUM_GENERATIONS} Generations...")
    print(f"[+] Genome Size: {target_size} bytes | Population: {POPULATION_SIZE} | Keeping Top: {SURVIVOR_COUNT}\n")
    
    for gen in range(1, NUM_GENERATIONS + 1):
        gen_start = time.time()
        children_eval = []
        
        for _ in range(POPULATION_SIZE):
            p1_idx, p2_idx = np.random.choice(len(population), size=2, replace=False)
            parent_1 = population[p1_idx]
            parent_2 = population[p2_idx]
            
            gamete_1 = generate_gamete(parent_1[0], parent_1[1], target_size)
            gamete_2 = generate_gamete(parent_2[0], parent_2[1], target_size)
            
            child_diploid = fertilize(gamete_1, gamete_2)
            
            score = evaluate_fitness(es, child_diploid[0], target_size)
            children_eval.append((score, child_diploid))
            
        children_eval.sort(key=lambda x: x[0], reverse=True)
        population = [item[1] for item in children_eval[:SURVIVOR_COUNT]]
        
        top_score = children_eval[0][0]
        avg_score = sum(item[0] for item in children_eval[:SURVIVOR_COUNT]) / SURVIVOR_COUNT
        
        # Write the top scoring genome to a file for inspection
        if gen % 10 == 0 or gen == NUM_GENERATIONS:
            best_haploid = children_eval[0][1][0]
            clean_text = best_haploid.tobytes().decode('utf-8', errors='ignore')
            with open(f"{resource_path('runtime')}/geneticbibles/best_genome_gen{gen:03d}.txt", 'w', encoding='utf-8') as f:
                f.write(clean_text)
        
        del children_eval
        
        elapsed = time.time() - gen_start
        print(f"Gen {gen:02d} [{elapsed:.2f}s] -> Top Fitness: {top_score:.4f} | Avg Top 10%: {avg_score:.4f}")

# ---------------------------------------------------------------------------
# Execution Entry Point
# ---------------------------------------------------------------------------
if __name__ == "__main__":
    es_client = init_elasticsearch()
    
    # 1. Discover translation files and dynamic target size
    bible_files, dynamic_target_size = discover_bibles(BIBLES_DIR)
    
    if not bible_files:
        print(f"[!] No translations found in {BIBLES_DIR}/*/*.txt. Exiting.")
        sys.exit(1)
        
    if dynamic_target_size == 0:
        print(f"[!] Target size is 0 bytes. Check if your files are empty.")
        sys.exit(1)
    
    # 2. Index them into Elasticsearch
    print("\n[+] Indexing translations into Elasticsearch...")
    index_reference_translations(es_client, bible_files)
    
    # 3. Load actual translations into memory using dynamic size
    print(f"[+] Loading translations into memory as {dynamic_target_size} byte strands...")
    strands = [load_genome_strand(filepath, dynamic_target_size) for lang, filepath in bible_files]
    
    # 4. Seed initial generation by randomly pairing up translations into Diploids
    print("[+] Seeding Generation 0 (Initial Diploids)...")
    initial_parents = []
    
    for _ in range(SURVIVOR_COUNT):
        s1 = strands[np.random.randint(len(strands))]
        s2 = strands[np.random.randint(len(strands))]
        initial_parents.append(fertilize(s1, s2))
    
    # 5. Run the breeding program
    run_breeding_program(es_client, initial_parents, dynamic_target_size)
