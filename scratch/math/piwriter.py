import gmpy2

digits = 42*10**5
gmpy2.get_context().precision = (int(digits*3.322)) + 100

pi_val = gmpy2.const_pi()

pi_str = f'{pi_val:.{digits}g}'

with open('pi42M.txt', 'w') as f:
    f.write(pi_str)