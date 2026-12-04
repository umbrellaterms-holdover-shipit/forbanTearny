# ----------------------- Seed Z3 model -----------------------

from z3 import *

s = Solver()

# Facts about a possible situation
gain = Bool("gain")
attraction = Bool("attraction")
at_work = Bool("at_work")
sweet = Bool("sweet")
rude = Bool("rude")
struggling = Bool("struggling")
urgent_need = Bool("urgent_need")
outside_scam = Bool("outside_scam")
has_scam_money = Bool("has_scam_money")
cher_calls_out_wrongdoing = Bool("cher_calls_out_wrongdoing")
anonymous_return = Bool("anonymous_return")
cher_has_authority = Bool("cher_has_authority")
valuable_opportunity = Bool("valuable_opportunity")
mel_is_professionally_useful = Bool("mel_is_professionally_useful")

# Possible responses
flirts = Bool("flirts")
takes_money = Bool("takes_money")
feels_bad = Bool("feels_bad")
gives_discount = Bool("gives_discount")
says_would_scam = Bool("says_would_scam")
completes_scam = Bool("completes_scam")
returns_money = Bool("returns_money")
becomes_defensive = Bool("becomes_defensive")

believes_in_love = Bool("believes_in_love")
cynical_about_marriage = Bool("cynical_about_marriage")

margaret_professional = Bool("margaret_professional")
margaret_apologizes = Bool("margaret_apologizes")
margaret_repairs_relationship = Bool("margaret_repairs_relationship")

# A person isn't both sweet and rude here
s.add(Not(And(sweet, rude)))


# R001: Rose flirts for gain, attraction, or both.
# Approximation: "readily" becomes a hard rule.
s.add(Implies(
    Or(gain, attraction),
    flirts
))

# R002: Sympathy need not result in restitution.
# No implication from feels_bad to returns_money.


# R003: At work, Rose accepts money from a
# struggling, sweet customer and feels bad.
s.add(Implies(
    And(at_work, sweet, struggling),
    And(takes_money, feels_bad)
))

# A rude customer gets less consideration.
s.add(Implies(
    And(at_work, rude, struggling),
    takes_money
))

# R004: Under urgent need, she says she'd scam
# a sympathetic target. Completion remains unknown.
s.add(Implies(
    And(outside_scam, sweet, struggling, urgent_need),
    says_would_scam
))

# R005: The specific Cher confrontation (S007).
# She reacts defensively even with safe restitution.
s.add(Implies(
    And(has_scam_money,
        cher_calls_out_wrongdoing,
        anonymous_return),
    becomes_defensive
))

# R006: Love and marriage are separate beliefs.
s.add(believes_in_love)
s.add(cynical_about_marriage)

# R007: Margaret treats Cher professionally once
# Cher controls something she values.
s.add(Implies(
    And(cher_has_authority, valuable_opportunity),
    And(margaret_professional, Not(margaret_apologizes))
))

# But Mel's importance alone didn't make Margaret
# repair her relationship with Cher (S017).
s.add(Implies(
    And(mel_is_professionally_useful,
        Not(cher_has_authority)),
    Not(margaret_repairs_relationship)
))

# Proposed NO answers. Review before adding to the seed.
# a0bce0651a1710e3
s.add(Not(And(feels_bad, Not(sweet))))
