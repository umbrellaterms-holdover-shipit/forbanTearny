from forbantearny.config import resource_path
import os
from waves.chaos import gametes, keflex
import random
from collections import defaultdict
from tqdm import tqdm
from pathlib import Path
import time
from files.exetest import test_executable

TARGET_LIMIT_BYTES = 5.5*1024**3

def ask_individual(individual, partner):
    partner_name = partner.path
    query = f"Do you want to mate with {partner_name}?"
    # individual.ingest(query)
    choices = ['no' for _ in range(individual.randint(1, 13))]
    choices.append('yes')
    decision = individual.choice(choices)
    return decision == 'yes'

def find_mutual_triples(king, keflexes, sample_size=490):
    # Extract preferences
    preferences = defaultdict(set)
    for individual in tqdm(keflexes, desc="Assessing Preferences"):
        candidates = king.sample(keflexes, sample_size)
        for candidate in candidates:
            if ask_individual(individual,candidate):
                preferences[individual.path].add(candidate.path)
    # Assess Mutuality    
    mutuals = defaultdict(set)
    for a in tqdm(keflexes, desc="Assessing Mutuality"):
        for b in preferences[a.path]:
            if a.path in preferences[b]:
                mutuals[a.path].add(b)
    # Find triples
    triples = set()

    # Iterate over unique sorted pairs to avoid duplicate permutations
    population_index = {obj.path: i for i, obj in enumerate(keflexes)}
    for a in tqdm(keflexes, desc="Assessing Triples"):
        for b in mutuals[a.path]:
            # Ensure each pair is only processed once
            if population_index[a.path] < population_index[b]:
                common_mutuals = mutuals[a.path] & mutuals[b]
                for c in common_mutuals:
                    if population_index[b] < population_index[c]:
                        triples.add((a.path, b, c))
    return list(triples)

def dramatic_print(text):
    pad_size = len(text) + 5
    print('\n'*5)
    print('='*pad_size)
    print(text)
    print('='*pad_size)
    print('\n'*3)

def run_generation(file_list, generation_size=1_000, genetic_sources_dir=""):
    print("Listing Genetic Sources")
    genetic_sources = os.listdir(genetic_sources_dir)
    print("Selecting a King")
    filename = random.choice(genetic_sources)
    filepath = os.path.join(genetic_sources_dir, filename)
    file_size_mb = round(os.stat(filepath).st_size/1024**2, 2)
    print(f"Instantiating {filename} ({file_size_mb}MB) as King")
    king = keflex.Keflex.from_filepath(filepath)
    genetic_sources_path = Path(genetic_sources_dir)
    genetic_sources = [f.absolute() for f in genetic_sources_path.rglob('*') if f.is_file()]
    print("Sampling Population")
    start = time.perf_counter()
    king.shuffle(file_list)
    population = file_list[:generation_size]
    # population = king.sample(file_list, k=generation_size)
    
    if len(genetic_sources) > generation_size:
        # genetic_sources = king.sample(genetic_sources, generation_size)
        king.shuffle(genetic_sources)
        genetic_sources = genetic_sources[:generation_size]
    population += genetic_sources
    print ("Sampling Population Took", round((time.perf_counter()-start), 2), "Seconds")
    keflexes = []
    for filepath in tqdm(population, desc="Manufacturing Keflexes"):
        try:
            k = keflex.Keflex.from_filepath(filepath)
            keflexes.append(k)
        except ValueError:
            "Ignore empty files"
            pass
        except Exception as e:
            # print(f"Error on:{filepath}")
            pass

    triples = find_mutual_triples(king, keflexes)
    dramatic_print(f'{len(triples)} trios will reproduce this generation')
    for a, b, c in tqdm(triples, desc="Writing Gametes"):
        new_gamete = gametes.combine_three_files(a , b, c)
        gametes.write_gamete(new_gamete, GENETIC_SOURCES_DIR, 'exe', vocalize=False)
    cull_population(king, GENETIC_SOURCES_DIR)
    return len(triples)

def any_of_these_strings_are_in_this_string(strings, source_string):
    for test_string in strings:
        if test_string in source_string:
            return True
    return False

def cull_population(king, folder_path, target_limit=TARGET_LIMIT_BYTES):
    path = Path(folder_path)

    if not path.is_dir():
        raise ValueError(f"{folder_path} is not a directory")
    
    files = [f for f in path.rglob('*.exe') if f.is_file()]
    total_size = sum(f.stat().st_size for f in files)

    if total_size <= target_limit:
        return # We're not at the limit yet
    
    king.shuffle(files)

    # Delete until we're under the limit
    for file in files:
        if total_size <= target_limit:
            break

        try:
            file_size = file.stat().st_size
            target_exe = str(file.absolute()).replace('/', '\\')
            print("Testing", target_exe)
            did_run, still_running = test_executable(target_exe)
            if not did_run:
                file.unlink()
                total_size -= file_size
            else:
                known = ['MZCxLThi.exe', 'MZChdtpr.exe', 'MZLTRrog.exe']
                if not any_of_these_strings_are_in_this_string(known, target_exe):
                    dramatic_print("HIT!")
                continue
        except OSError:
            # This file can't be removed, move on
            continue

def run_evolution(num_generations, file_list, genetic_sources_dir=""):
    num_reproduced = 0
    for _ in tqdm(range(num_generations), "Simulating Generations"):
        num_reproduced += run_generation(file_list, genetic_sources_dir=genetic_sources_dir)
        print(f"{num_reproduced} have reproduced so far")


if __name__ == "__main__":
    INDEX_DIR = 'index'
    GENETIC_SOURCES_DIR = str(resource_path('runtime') / 'genetic_sources')
    FILE_LIST_FILENAME = 'files.txt'
    INDEX_FILEPATH = os.path.join(INDEX_DIR, FILE_LIST_FILENAME)
    with open(INDEX_FILEPATH, encoding='utf-8') as f:
        FILE_LIST = [l.strip() for l in f.readlines()]
    cull_population(random, GENETIC_SOURCES_DIR)
    # Roughly 100 generations per hour
    run_evolution( 500, FILE_LIST, genetic_sources_dir=GENETIC_SOURCES_DIR)

