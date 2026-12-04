# Protected YES answers. These are not world constraints.
from z3 import *

at_work = Bool('at_work')
attraction = Bool('attraction')
cher_has_authority = Bool('cher_has_authority')
feels_bad = Bool('feels_bad')
flirts = Bool('flirts')
gain = Bool('gain')
margaret_repairs_relationship = Bool('margaret_repairs_relationship')
mel_is_professionally_useful = Bool('mel_is_professionally_useful')
outside_scam = Bool('outside_scam')
rude = Bool('rude')
struggling = Bool('struggling')
sweet = Bool('sweet')
takes_money = Bool('takes_money')
valuable_opportunity = Bool('valuable_opportunity')

POSSIBILITIES = {
    '04967467afa04614': And(Not(mel_is_professionally_useful), Not(valuable_opportunity)),
    '0f2b9decaed332fa': And(Not(at_work), Not(sweet)),
    '1a4f8145fb90bee5': And(cher_has_authority, Not(valuable_opportunity)),
    '23a282d79c8f8ffc': And(Not(rude), Not(sweet)),
    '2d4e070af8ebcf30': And(Not(attraction), flirts),
    '5755a39262837ad9': And(Not(attraction), Not(gain)),
    '751be18077e2727f': And(Not(margaret_repairs_relationship), Not(valuable_opportunity)),
    '795fd885e6ac98a8': And(flirts, gain),
    '87bc1001a2c5b6b8': And(Not(at_work), Not(rude)),
    '889ef04595eb6662': And(Not(struggling), Not(sweet)),
    'b42bbae75b988ab6': And(Not(sweet), takes_money),
    'bd2707e17091c3c6': And(Not(outside_scam), Not(sweet)),
    'c7cefd1f43ffdf73': And(Not(cher_has_authority), Not(margaret_repairs_relationship)),
    'd0f63d83a928af81': And(Not(rude), Not(struggling)),
    'da66edb55a6761ff': And(Not(cher_has_authority), Not(mel_is_professionally_useful)),
    'e4c3695421771908': And(outside_scam, Not(sweet)),
    'e6e117d6cf0a1f3c': And(attraction, flirts),
    'faf18958d78800aa': And(Not(feels_bad), Not(sweet)),
    'ff938468241c030d': And(flirts, Not(gain)),
}
