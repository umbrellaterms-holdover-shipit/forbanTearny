from forbantearny.config import resource_path
import os
import re
import json
from collections import defaultdict, Counter
import numpy as np
from scipy.sparse import csr_matrix, save_npz, load_npz
from bs4 import BeautifulSoup

class VocabularyTransitionModel:
    def __init__(self, html_filepath=None):
        self.html_filepath = html_filepath
        self.words = []
        self.vocab = []
        self.word_to_idx = {}
        self.idx_to_word = {}
        self.prob_matrix = None
        
        if html_filepath:
            self._build_model()

    def _tokenize(self, text):
        """Extract lowercase words/tokens from raw text."""
        return re.findall(r"\b\w+(?:'\w+)?\b", text.lower())

    def _build_model(self):
        # 1. Parse HTML and extract text from paragraphs
        with open(self.html_filepath, 'r', encoding='utf-8') as f:
            soup = BeautifulSoup(f.read(), 'html.parser')
        
        paragraphs = [p.get_text() for p in soup.find_all('p')]
        
        # 2. Tokenize all text into a sequence of words
        for p in paragraphs:
            tokens = self._tokenize(p)
            if tokens:
                self.words.extend(tokens)

        if not self.words:
            raise ValueError("No text tokens found in the provided HTML file.")

        # 3. Build vocabulary mappings
        self.vocab = sorted(list(set(self.words)))
        self.word_to_idx = {w: i for i, w in enumerate(self.vocab)}
        self.idx_to_word = {i: w for i, w in enumerate(self.vocab)}
        
        vocab_size = len(self.vocab)

        # 4. Count bigram transitions (w1 -> w2)
        transition_counts = defaultdict(Counter)
        for w1, w2 in zip(self.words[:-1], self.words[1:]):
            transition_counts[w1][w2] += 1

        # 5. Build sparse transition probability matrix P[i, j] = P(w_j | w_i)
        rows, cols, data = [], [], []
        
        for w1, next_counts in transition_counts.items():
            i = self.word_to_idx[w1]
            total_transitions = sum(next_counts.values())
            
            for w2, count in next_counts.items():
                j = self.word_to_idx[w2]
                prob = count / total_transitions
                
                rows.append(i)
                cols.append(j)
                data.append(prob)

        # CSR matrix for fast row slicing and memory efficiency
        self.prob_matrix = csr_matrix(
            (data, (rows, cols)), 
            shape=(vocab_size, vocab_size)
        )

    def get_next_word_probabilities(self, input_text):
        """
        Given a word or phrase, returns a sorted list of (word, probability) tuples
        for every possible next word, sorted by descending probability.
        """
        tokens = self._tokenize(input_text)
        if not tokens:
            return []
        
        last_word = tokens[-1]
        
        if last_word not in self.word_to_idx:
            print(f"Warning: '{last_word}' is not in the vocabulary.")
            return []

        row_idx = self.word_to_idx[last_word]
        row = self.prob_matrix.getrow(row_idx)
        
        next_indices = row.indices
        probs = row.data
        
        results = [
            (self.idx_to_word[idx], prob) 
            for idx, prob in zip(next_indices, probs)
        ]
        results.sort(key=lambda x: x[1], reverse=True)
        
        return results

    def save(self, base_filepath="vocab_model"):
        """Saves matrix as compressed binary .npz and metadata as JSON."""
        npz_file = f"{base_filepath}_matrix.npz"
        meta_file = f"{base_filepath}_meta.json"

        save_npz(npz_file, self.prob_matrix, compressed=True)

        metadata = {
            "vocab": self.vocab,
            "word_to_idx": self.word_to_idx,
            "idx_to_word": {str(k): v for k, v in self.idx_to_word.items()}
        }
        with open(meta_file, "w", encoding="utf-8") as f:
            json.dump(metadata, f)
            
        print(f"Saved cache to '{npz_file}' and '{meta_file}'.")

    @classmethod
    def load(cls, base_filepath="vocab_model"):
        """Restores model state from binary cache without parsing HTML."""
        instance = cls.__new__(cls)
        
        npz_file = f"{base_filepath}_matrix.npz"
        meta_file = f"{base_filepath}_meta.json"

        instance.prob_matrix = load_npz(npz_file)
        
        with open(meta_file, "r", encoding="utf-8") as f:
            metadata = json.load(f)

        instance.vocab = metadata["vocab"]
        instance.word_to_idx = metadata["word_to_idx"]
        instance.idx_to_word = {int(k): v for k, v in metadata["idx_to_word"].items()}
        instance.html_filepath = None
        instance.words = []
        
        return instance

    @classmethod
    def get_or_build(cls, html_filepath="user_messages.html", base_cache_path="vocab_model"):
        """Checks if cached binary files exist. Loads them if present, otherwise builds and saves."""
        npz_file = f"{base_cache_path}_matrix.npz"
        meta_file = f"{base_cache_path}_meta.json"

        if os.path.exists(npz_file) and os.path.exists(meta_file):
            print(f"Loading cached model from '{base_cache_path}'...")
            return cls.load(base_cache_path)
        else:
            print(f"Cache missing. Building model from '{html_filepath}'...")
            model = cls(html_filepath)
            model.save(base_cache_path)
            return model


# --- Test / Execution Logic ---
if __name__ == "__main__":
    HTML_SOURCE = str(resource_path('runtime') / 'user_messages.html')
    CACHE_BASE = str(resource_path('runtime') / 'vocab_model')

    # Automatically loads cached .npz if available, or parses HTML and generates cache
    model = VocabularyTransitionModel.get_or_build(
        html_filepath=HTML_SOURCE, 
        base_cache_path=CACHE_BASE
    )

    # Test Query
    test_input = "the problem"
    predictions = model.get_next_word_probabilities(test_input)

    print(f"\nNext word probabilities after '{test_input}':")
    print("-" * 40)
    for word, prob in predictions:
        print(f"{word:<20} {prob * 100:6.2f}%")
