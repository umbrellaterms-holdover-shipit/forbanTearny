import sympy as sp
from scipy.constants import hbar

energy_spread_std_dev = sp.Symbol("energy_spread_std_dev", positive=True, real=True)
time_spread_std_dev = sp.Symbol("time_spread_std_dev", positive=True, real=True)
some_var_spread_std_dev = sp.Symbol("some_var_spread_std_dev", positive=True, real=True)
symbolic_hbar = sp.Symbol("hbar", positive=True, real=True)

# Rate of System Evolution
rate_of_change = (time_spread_std_dev*some_var_spread_std_dev)/(symbolic_hbar/2)

# Time Uncertainty Required
time_uncertainty_required = sp.simplify(some_var_spread_std_dev/rate_of_change)

# Energy Uncertainty Required
energy_uncertainty_required = sp.simplify((symbolic_hbar/2)/time_spread_std_dev)

print("Rate of Change")
sp.pprint(rate_of_change)
print("Time Uncertainty")
sp.pprint(time_uncertainty_required)
print("Energy Uncertainty")
sp.pprint(energy_uncertainty_required)