import math
import random
from collections import Counter, defaultdict

# =====================================================================
# 1. THE DATASET (Simulated CSV Structure: Title, Year, Cast)
# =====================================================================
# We establish clear regional "domains" (Marvel Universe vs. Tarantino/Crime)
# to see how your personal expertise or blind spots impact the error variance.
csv_rows = [
    # Domain A: Marvel Cinematic Universe
    {"Title": "The Avengers", "Year": 2012, "Cast": ["Robert Downey Jr.", "Chris Evans", "Scarlett Johansson", "Chris Hemsworth"]},
    {"Title": "Captain America: Winter Soldier", "Year": 2014, "Cast": ["Chris Evans", "Scarlett Johansson", "Samuel L. Jackson"]},
    {"Title": "Iron Man 2", "Year": 2010, "Cast": ["Robert Downey Jr.", "Scarlett Johansson", "Don Cheadle"]},
    {"Title": "Thor: Ragnarok", "Year": 2017, "Cast": ["Chris Hemsworth", "Mark Ruffalo", "Tessa Thompson"]},
    {"Title": "Avengers: Infinity War", "Year": 2018, "Cast": ["Robert Downey Jr.", "Chris Evans", "Chris Hemsworth", "Mark Ruffalo"]},
    
    # Domain B: Tarantino / Classic Crime
    {"Title": "Pulp Fiction", "Year": 1994, "Cast": ["John Travolta", "Samuel L. Jackson", "Uma Thurman"]},
    {"Title": "Kill Bill: Vol 1", "Year": 2003, "Cast": ["Uma Thurman", "Lucy Liu", "David Carradine"]},
    {"Title": "Once Upon a Time in Hollywood", "Year": 2019, "Cast": ["Brad Pitt", "Leonardo DiCaprio", "Margot Robbie"]},
    {"Title": "Inglourious Basterds", "Year": 2009, "Cast": ["Brad Pitt", "Christoph Waltz", "Samuel L. Jackson"]},
    {"Title": "Django Unchained", "Year": 2012, "Cast": ["Leonardo DiCaprio", "Jamie Foxx", "Samuel L. Jackson", "Christoph Waltz"]}
]

# =====================================================================
# 2. THE TRUE WORLD MATHEMATICAL PROBABILITIES
# =====================================================================
# Count individual baseline appearances
actor_appearances = Counter()
for row in csv_rows:
    for actor in row["Cast"]:
        actor_appearances[actor] += 1

# Count pairwise co-occurrences
co_occurrences = defaultdict(Counter)
for row in csv_rows:
    cast = row["Cast"]
    for actor_a in cast:
        for actor_b in cast:
            if actor_a != actor_b:
                co_occurrences[actor_a][actor_b] += 1

all_actors = list(actor_appearances.keys())

def get_true_conditional_probability(actor_conditional, actor_target):
    """Calculates P(Target Actor | Conditional Actor)"""
    total_appearances = actor_appearances[actor_conditional]
    shared_appearances = co_occurrences[actor_conditional][actor_target]
    return shared_appearances / total_appearances

# =====================================================================
# 3. INTERACTIVE GAME LOOP & ERROR TRACKING
# =====================================================================
player_errors = []

print("=====================================================================")
print("INFORMATION THEORY PROFILE ENVIRONMENT")
print("=====================================================================")
print("Instructions: You will be given a known actor. Guess the probability (0.0 to 1.0)")
print("that the second actor is also in the cast list. Type 'exit' to stop.")
print("=====================================================================\n")

round_num = 1
while True:
    # Sample two random unique actors from the universe
    actor_a, actor_b = random.sample(all_actors, 2)
    
    # Calculate the ground truth
    p_true = get_true_conditional_probability(actor_a, actor_b)
    
    print(f"--- Round {round_num} ---")
    print(f"Given that [{actor_a}] is in the movie...")
    user_input = input(f"What is the probability that [{actor_b}] is also in it? (0.0 - 1.0): ")
    
    if user_input.strip().lower() == 'exit':
        print("\nExiting and compiling final statistical profile...")
        break
        
    try:
        q_guess = float(user_input)
        if not (0.0 <= q_guess <= 1.0):
            print("Please enter a value between 0.0 and 1.0.\n")
            continue
    except ValueError:
        print("Invalid input. Please enter a floating point number.\n")
        continue

    # Laplace Smoothing / Clamping on the player's guess to prevent infinite logs
    q_smooth = max(0.001, min(0.999, q_guess))
    
    # Calculate the informational wrongness using Binary KL-Divergence (relative entropy)
    # Perfect guess = 0.0 bits of error.
    if p_true == 1.0:
        kl_error = p_true * math.log2(p_true / q_smooth)
    elif p_true == 0.0:
        kl_error = (1.0 - p_true) * math.log2((1.0 - p_true) / (1.0 - q_smooth))
    else:
        kl_error = (p_true * math.log2(p_true / q_smooth)) + ((1.0 - p_true) * math.log2((1.0 - p_true) / (1.0 - q_smooth)))
        
    player_errors.append(kl_error)
    
    # Calculate running statistics
    running_avg_error = sum(player_errors) / len(player_errors)
    if len(player_errors) > 1:
        running_variance = sum((x - running_avg_error) ** 2 for x in player_errors) / (len(player_errors) - 1)
        running_sd = math.sqrt(running_variance)
    else:
        running_sd = 0.0
        
    print(f"\n[REALITY] Actual P({actor_b} | {actor_a}) = {p_true:.2f}")
    print(f"[ERROR]   Your divergence penalty: {kl_error:.4f} bits")
    print(f"[METRICS] Running Avg Error: {running_avg_error:.4f} bits | Error SD: {running_sd:.4f} bits\n")
    
    round_num += 1

# =====================================================================
# 4. FINAL ASSESSMENT (The CLT Reflection)
# =====================================================================
if player_errors:
    print("\n=====================================================================")
    print("FINAL GUESSER SYSTEM ANATOMY")
    print("=====================================================================")
    print(f"Total Questions Addressed: {len(player_errors)}")
    print(f"Global Expected Error (Bias): {sum(player_errors)/len(player_errors):.4f} bits")
    
    if len(player_errors) >= 5:
        print("\nCentral Limit Theorem Observation:")
        print("Your jagged domain errors (e.g., getting Marvel perfect vs. failing Tarantino)")
        print(f"have stabilized into a predictable deviation profile with an SD of {running_sd:.4f}.")
        print("The system can now use this distribution to predict your future accuracy metrics.")
    else:
        print("\n[Note] Play more than 5 rounds next time to observe the stabilizing CLT convergence.")