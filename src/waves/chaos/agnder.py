from forbantearny.config import resource_path
from waves.chaos.keflex import get_keflex
import os

kflex = get_keflex()
print(f"Hi, I'm {kflex.name} and I'll be providing your randomness today")

wordlist_path = os.path.join(resource_path('runtime'), 'wordlist.txt')
with open(wordlist_path) as f:
    wordlist = f.readlines()

wordlist = wordlist[:5000]
output_path = os.path.join(resource_path('runtime'), 'agnder.txt')
num_words = 100

# Simple Version
# words = random.choices(wordlist, k=num_words)


# Mutating Version
words = []
word = kflex.choice(wordlist)
for i in range(num_words-1):
    kflex.ingest(word)
    words.append(kflex.choice(wordlist))

# Write to file
words = [x.strip() for x in words]
with open(output_path, 'w') as f:
    f.write(' '.join(words))