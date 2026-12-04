from forbantearny.config import resource_path
from waves.chaos import gametes
from waves.chaos.keflex import Keflex
import os
from collections import Counter
import shutil
import random
from typing import List



if __name__ == "__main__":
    source_dir = str(resource_path('runtime') / 'genetic_sources')
    genetic_sources = gametes.load_genetic_sources(source_dir)
    num_trials = 100

    scorecard = {}

    keflexes = [Keflex.from_filepath(os.path.join(source_dir, f)) for f in genetic_sources]
    for kflex in keflexes:
        choices = ['a', 'b', 'c', 'd', 'e']
        random_trials = [kflex.choice(choices) for _ in range(num_trials)]
        counts = Counter(random_trials)
        most_picked = counts.most_common(3)[0]
        if most_picked in scorecard:
            scorecard[most_picked].append(kflex)
        else:
            scorecard[most_picked] = [kflex]

    # Sort scorecard by length of list
    sorted_scorecard = sorted(list(scorecard.items()), key=lambda x: len(x[1]), reverse=True)
    # Delete N% of biggest slice
    biggest_slice:List = sorted_scorecard[0][1]
    random.shuffle(biggest_slice)
    if sorted_scorecard[0][0][0] == 'a':
        for kflex in biggest_slice:
            filename = kflex.name
            filepath = os.path.join(source_dir, filename)
            print("Pruning", filepath)
            os.remove(filepath)
    print(sorted_scorecard[0][0][0], len(biggest_slice))