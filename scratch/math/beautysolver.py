import sympy as sp

#Known Constants
height, chest, hip, waist, shoulders = sp.symbols('height, chest, hip, waist, shoulders', real=True, positive=True)
target_waist_hip_ratio, target_shoulder_waist_ratio, target_height_waist_ratio, target_chest_waist_ratio = sp.symbols('target_waist_hip_ratio, target_shoulder_waist_ratio, target_height_waist_ratio, target_chest_waist_ratio', real=True, positive=True)

#System of Equations
eq1 = sp.Eq(waist/hip, target_waist_hip_ratio) # Waist to Hip Ratio
eq2 = sp.Eq(shoulders/waist, target_shoulder_waist_ratio) # Shoulder to Waist Ratio
eq3 = sp.Eq(height/waist, target_height_waist_ratio) # Height to Waist Ratio
eq4 = sp.Eq(chest/waist, target_chest_waist_ratio) # Chest Waist Ratio

# Solve for the first two
solutions = sp.solve([eq1, eq2, eq3, eq4], (hip, waist, height, chest), dict=True)

# Print Solutions
print("Algebraic Solutions")
for sol in solutions:
    print(f'Required Waist: {sol[waist]}')
    print(f'Required Hip: {sol[hip]}')
    print(f'Required Height: {sol[height]}')
    print(f'Required Chest: {sol[chest]}')

# Insert Actual Values
values = {
    #hip: 34,
    #height: 70,
    waist: 30,
    #chest: 36,
    shoulders:38,
    target_shoulder_waist_ratio:1.19,
    target_waist_hip_ratio: 0.71,
    target_height_waist_ratio: 2.32,
    target_chest_waist_ratio: 1.15
}

for sol in solutions:
    w_val = sol[waist].subs(values)
    h_val = sol[hip].subs(values)
    c_val = sol[chest].subs(values)
    hi_val = sol[height].subs(values)
    print(f"Numerical Results for Shoulders={values[shoulders]}:")
    print(f"Target Waist: {round(w_val, 2)}")
    print(f"Target Hip: {round(h_val, 2)}")
    print(f"Target Chest: {round(c_val, 2)}")
    print(f"Target Height: {round(hi_val/12, 2)} feet")
    
