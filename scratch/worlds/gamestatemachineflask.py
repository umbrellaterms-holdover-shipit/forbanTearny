import random

class GameState:
    def __init__(self, data=None):
        data = data or {}
        self.phase = data.get("phase", "startup")
        self.turn = data.get("turn", "one")
        self.running = data.get("running", True)
        self.implement = data.get("implement", "")
        self.broken_limbs = set(data.get("broken_limbs", []))

    def to_dict(self):
        return {
            "phase": self.phase,
            "turn": self.turn,
            "running": self.running,
            "implement": self.implement,
            "broken_limbs": list(self.broken_limbs),
        }


def kay_agrees():
    return random.random() > 0.76


# --- STATELESS TURN HANDLERS ---
# Each handler takes game_state and returns (list_of_messages, user_input_was_ignored)

def startup(state):
    state.phase = "one"
    state.turn = "one"
    return [
        "You enter the room. May and Kay are here. They are talking about something. They turn to you and grin"
    ]


def phase_one_turn_one(state):
    state.turn = "two"
    return ['"Oh look, it thinks we care what it has to say" Kay says. "Grab her"']


def phase_one_turn_two(state):
    state.turn = "three"
    return ["May lunges at you, grabbing you by the wrist and tripping you, slamming you into the floor face first"]


def phase_one_turn_three(state):
    state.turn = "four"
    return ["May is on top of you, knee on your back, pinning you down. Kay is standing over you, laughing."]


def phase_one_turn_four(state):
    state.phase = "two"
    state.turn = "one"
    return ["You are at the mercy of May and Kay. They seem to be enjoying this."]


def phase_two_turn_one(state):
    state.turn = "two"
    return ['"What should we do with her?" Kay asks, standing above you']


def phase_two_turn_two(state):
    messages = ['"We could cut out her tongue" May suggests casually']
    
    if kay_agrees():
        messages.append('"Huh, I like that idea, pliers or scissors?" Kay asks')
        if random.random() > 0.5:
            messages.append('"Pliers" May says, "I think it will be fun to pull her tongue out"')
            state.implement = "pliers"
        else:
            messages.append('"Scissors" May says, "I always enjoy the fear in the eyes when we get close"')
            state.implement = "scissors"
        state.phase = "tongue_removal"
        state.turn = "one"
    else:
        response = '"No, not this time", Kay says'
        if random.random() > 0.97:
            response += ', "Break her arm though, I think it will be funny"'
            state.broken_limbs.add('left_arm')
        messages.append(response)
        
        if 'left_arm' in state.broken_limbs:
            messages.append("May wrenches hard on your left arm, pulling it out of its socket")
            messages.append("then she places her left hand on your elbow while holding your wrist in her right")
            messages.append("SNAP! Your arm breaks at the elbow")
        
        state.phase = "three"
        state.turn = "one"
        
    return messages


# --- DISPATCHER ---

PHASE_DISPATCHER = {
    "startup": startup,
    "one": {
        "one": phase_one_turn_one,
        "two": phase_one_turn_two,
        "three": phase_one_turn_three,
        "four": phase_one_turn_four,
    },
    "two": {
        "one": phase_two_turn_one,
        "two": phase_two_turn_two,
    },
}


def process_tick(state_dict, user_input=""):
    """
    Pure state-transition function suitable for Flask endpoints.
    Accepts raw JSON/dict state, advances 1 tick, returns (messages, new_state_dict).
    """
    state = GameState(state_dict)
    messages = []

    # Handle global overrides
    if user_input.strip().lower() == "quit":
        state.running = False
        return ["Quitting the game."], state.to_dict()
    elif user_input.strip().lower() == "hello":
        messages.append("There is no response")

    phase_entry = PHASE_DISPATCHER.get(state.phase)

    if callable(phase_entry):
        messages.extend(phase_entry(state))
    elif isinstance(phase_entry, dict):
        turn_handler = phase_entry.get(state.turn or "one")
        if turn_handler:
            messages.extend(turn_handler(state))
        else:
            messages.append(f"Error: Unknown turn '{state.turn}' in phase '{state.phase}'")
    else:
        messages.append(f"Error: Unknown phase '{state.phase}'")

    return messages, state.to_dict()

    
from flask import Flask, request, jsonify
from flask_cors import CORS

app = Flask(__name__)
CORS(app)

@app.route("/game/tick", methods=["POST"])
def game_tick():
    payload = request.get_json() or {}
    
    # Extract client state and action
    current_state = payload.get("state", {})
    user_input = payload.get("input", "")

    # Process step deterministically
    messages, next_state = process_tick(current_state, user_input)

    return jsonify({
        "messages": messages,
        "state": next_state
    })

if __name__ == "__main__":
    # Run dev server
    app.run(port=5000, debug=True)