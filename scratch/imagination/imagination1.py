from z3 import Bool
import z3


solver = z3.Solver()

small = Bool("small")
weak = Bool("weak")
wants_treasure = Bool("wants_treasure")

steals = Bool("steals")
trades = Bool("trades")
sneaky = Bool("sneaky")
