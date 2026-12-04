import random

class GameState:
    def __getattr__(self, name):
        return ""
    
    def appendsert(self, name, value):
        val = getattr(self, name)
        if not isinstance(val, list):
            val = []
            setattr(self, name, val)
        val.append(value)


def kay_agrees():
    return random.random() > 0.76


def may_agrees():
    return random.random() > 0.39


def get_user_input(game_state):
    return input("What do you do next?: ")


def startup(game_state):
    print("You enter the room. May and Kay are here. They are talking about something. They turn to you and grin")
    game_state.phase = "one"


def phase_one(game_state):
    if game_state.turn == "one" or not game_state.turn:
        print('"Oh look, it thinks we care what it has to say" Kay says. "Grab her"')
        game_state.turn = "two"
    elif game_state.turn == "two":
        print("May lunges at you, grabbing you by the wrist and tripping you, slamming you into the floor face first")
        game_state.turn = "three"
    elif game_state.turn == "three":
        print("May is on top of you, knee on your back, pinning you down. Kay is standing over you, laughing.")
        game_state.turn = "four"
    elif game_state.turn == "four":
        print("You are at the mercy of May and Kay. They seem to be enjoying this.")
        game_state.turn = "one"
        game_state.phase = "two"


def phase_two(game_state):
    if game_state.turn == "one" or not game_state.turn:
        print('"What should we do with her?" Kay asks, standing above you')
        game_state.turn = "two"
    elif game_state.turn == "two":
        print('"We could cut out her tongue" May suggests casually')
        get_user_input(game_state)  # Pauses, input ignored
        
        if kay_agrees():
            print('"Huh, I like that idea, pliers or scissors?" Kay asks')
            get_user_input(game_state)  # Pauses, input ignored
            game_state.phase = "tongue_removal"
            if random.random() > 0.5:
                print('"Pliers" May says, "I think it will be fun to pull her tongue out"')
                game_state.implement = "pliers"
            else:
                print('"Scissors" May says, "I always enjoy the fear in the eyes when we get close"')
                game_state.implement = "scissors"
        else:
            response = '"No, not this time", Kay says'
            if random.random() > 0.97:
                response += ', "Break her arm though, I think it will be funny"'
                game_state.appendsert('broken_limbs', 'left_arm')
            print(response)
            get_user_input(game_state)  # Pauses, input ignored
            
            if 'left_arm' in game_state.broken_limbs:
                print("May wrenches hard on your left arm, pulling it out of its socket")
                print("then she places her left hand on your elbow while holding your wrist in her right")
                print("SNAP! Your arm breaks at the elbow")

            game_state.phase = "three"
            game_state.turn = "one"


PHASES = {
    "startup": startup,
    "one": phase_one,
    "two": phase_two,
}


def run_game(game_state):
    while game_state.running:
        try:
            handler = PHASES.get(game_state.phase)
            if handler:
                handler(game_state)
            else:
                print(f"Unknown phase: {game_state.phase}")
                break

            if not game_state.running:
                break

            user_input = get_user_input(game_state)
            game_state.user_input = user_input

            if game_state.user_input == "quit":
                game_state.running = False
                print("Quitting the game.")
            elif game_state.user_input == "hello":
                print("There is no response")

        except KeyboardInterrupt:
            print("\nGame interrupted. Exiting.")
            break


if __name__ == "__main__":
    game_state = GameState()
    game_state.running = True
    game_state.phase = "startup"
    run_game(game_state)
