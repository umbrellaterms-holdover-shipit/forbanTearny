from forbantearny.config import resource_path
from space.workov import VocabularyTransitionModel
from waves.chaos.keflex import get_keflex
import os

HTML_SOURCE = str(resource_path('runtime') / 'user_messages.html')
CACHE_BASE = str(resource_path('runtime') / 'vocab_model')

# Automatically loads cached .npz if available, or parses HTML and generates cache
model = VocabularyTransitionModel.get_or_build(
    html_filepath=HTML_SOURCE, 
    base_cache_path=CACHE_BASE
)

kflex = get_keflex()
print(f"Hi, I'm {kflex.name} and I'll be providing your randomness today")

def produce_response(user_input):
    kflex.ingest(user_input)
    response_length = kflex.randint(1, 25)
    response_words = [user_input]
    for _ in range(response_length):
        response = ' '.join(response_words)
        predictions = model.get_next_word_probabilities(response)
        next_word = kflex.choice(predictions)[0]
        response_words.append(next_word)
        kflex.ingest((user_input, response_words))
    response = ' '.join(response_words[1:])
    return response

def produce_next_words(words_so_far):
    kflex.ingest(words_so_far)
    response_length = kflex.randint(1, 250)
    response_words = [words_so_far]
    for _ in range(response_length):
        response = ' '.join(response_words)
        predictions = model.get_next_word_probabilities(response)
        next_word = kflex.choice(predictions)[0]
        response_words.append(next_word)
        kflex.ingest((words_so_far, response_words))
    response = ' '.join(response_words)
    return response

if __name__ == "__main__":


    # while True:
    #     try:
    #         user_input = input("Say Something: ")
    #         print(produce_response(user_input))
    #     except KeyboardInterrupt:
    #         print("Goodbye!")

    target_length = 500
    start = "First"
    words = start.split(' ')
    response = start
    while len(response) < target_length:
        new_words = produce_next_words(response)
        words.append(new_words)
        response = ' '. join(words)

    response = ' '. join(words)

    # Write to file
    output_path = os.path.join(resource_path('runtime'), 'agnder.txt')
    with open(output_path, 'w') as f:
        f.write(response)