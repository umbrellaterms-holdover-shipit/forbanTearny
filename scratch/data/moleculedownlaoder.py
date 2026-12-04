import os
import ssl
import urllib.request

# Target directory
output_dir = r"C:\Users\Admin\molecules"
os.makedirs(output_dir, exist_ok=True)

# # Create an unverified SSL context to bypass Blender's missing certificate bundle
# ssl_context = ssl._create_unverified_context()

# # Curated library mapped directly to PubChem CIDs for guaranteed 3D matches
# culinary_library = {
#     # 1. VEGETABLES & ALLIUMS
#     "allicin": 65036,
#     "diallyl_disulfide": 16590,
#     "sulforaphane": 5350,
#     "allyl_isothiocyanate": 5971,
#     "hexanal": 6184,
#     "z3_hexenal": 5281167,
#     "isobutyl_methoxypyrazine": 32594,
#     "solanine": 30000,
#     "geosmin": 29746,
#     # 2. STARCHES & SUGARS
#     "d_glucose": 5793,
#     "d_fructose": 5280343,
#     "sucrose": 5988,
#     "maltose": 6252,
#     "amylose": 53477771,
#     "cellulose": 14055602,
#     "pectin": 441476,
#     # 3. FATS, OILS & EMULSIFIERS
#     "stearic_acid": 5281,
#     "palmitic_acid": 985,
#     "lauric_acid": 3893,
#     "oleic_acid": 445639,
#     "linoleic_acid": 5280450,
#     "glycerol": 753,
#     "triolein": 5497163,
#     "lecithin": 44262137,
#     "cholesterol": 5997,
#     # 4. MEATS, AMINO ACIDS & UMAMI
#     "glycine": 750,
#     "l_alanine": 5950,
#     "l_cysteine": 5862,
#     "l_glutamic_acid": 33032,
#     "l_lysine": 5962,
#     "l_proline": 145742,
#     "inosine_monophosphate": 135398641,
#     "guanosine_monophosphate": 135398628,
#     "msg": 23689120,
#     "heme": 444097,
#     # 5. SPICES & AROMATICS
#     "capsaicin": 1548887,
#     "piperine": 638024,
#     "gingerol": 442793,
#     "zingerone": 31211,
#     "trans_cinnamaldehyde": 637511,
#     "eugenol": 3314,
#     "vanillin": 1183,
#     "thymol": 6989,
#     "carvacrol": 10864,
#     "anethole": 637563,
#     "limonene": 22311,
#     "myrcene": 31253,
#     "linalool": 6549,
#     # 6. WATER, ACIDS & SALTS
#     "water": 962,
#     "sodium_chloride": 5234,
#     "acetic_acid": 176,
#     "citric_acid": 311,
#     "lactic_acid": 612,
#     "malic_acid": 525,
#     # 7. MAILLARD & COOKING PRODUCTS
#     "2_acetyl_1_pyrroline": 522833,
#     "2_methylpyrazine": 21820,
#     "trimethylpyrazine": 14296,
#     "furaneol": 19309,
#     "diacetyl": 650,
#     "acrolein": 7847,
# }

# print(f"Starting bulk download of {len(culinary_library)} molecules...")

# successful = 0
# for name, cid in culinary_library.items():
#     file_path = os.path.join(output_dir, f"{name}.sdf")

#     # PubChem 3D SDF endpoint via CID
#     url = f"https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/cid/{cid}/SDF?record_type=3d"

#     try:
#         # Pass the unverified context to urllib
#         req = urllib.request.Request(
#             url, headers={"User-Agent": "Mozilla/5.0"}
#         )
#         with urllib.request.urlopen(
#             req, context=ssl_context
#         ) as response, open(file_path, "wb") as out_file:
#             out_file.write(response.read())

#         print(f"✓ Downloaded: {name}.sdf")
#         successful += 1
#     except Exception as e:
#         print(f"✗ Failed to download {name} (CID: {cid}): {e}")

# print(
#     f"\nDone! Successfully saved {successful}/{len(culinary_library)} SDF files to {output_dir}"
# )

# import os
# import ssl
# import urllib.parse
# import urllib.request

# output_dir = r"C:\Users\Admin\molecules"
# ssl_context = ssl._create_unverified_context()

# # Replacement map using clean chemical names
# missing_molecules = {
#     "maltose": "maltose",
#     "cellulose": "cellobiose",  # Using cellobiose (the repeating disaccharide unit of cellulose)
#     "stearic_acid": "stearic acid",
#     "triolein": "triolein",
#     "lecithin": "phosphatidylcholine",
#     "guanosine_monophosphate": "guanosine monophosphate",
#     "msg": "monosodium glutamate",
#     "heme": "hemin",  # Stable targetable heme derivative
#     "sodium_chloride": "sodium chloride",
# }

# print(f"Retrying download for {len(missing_molecules)} missing molecules...")

# for file_name, search_term in missing_molecules.items():
#     file_path = os.path.join(output_dir, f"{file_name}.sdf")
#     encoded_name = urllib.parse.quote(search_term)

#     # First attempt: Try fetching 3D structure directly by chemical name
#     url = f"https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/name/{encoded_name}/SDF?record_type=3d"

#     try:
#         req = urllib.request.Request(
#             url, headers={"User-Agent": "Mozilla/5.0"}
#         )
#         with urllib.request.urlopen(
#             req, context=ssl_context
#         ) as response, open(file_path, "wb") as out_file:
#             out_file.write(response.read())
#         print(f"✓ Downloaded 3D: {file_name}.sdf")
#     except Exception:
#         # Second attempt: Fallback to 2D structure if PubChem has no pre-computed 3D conformer
#         url_2d = f"https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/name/{encoded_name}/SDF"
#         try:
#             req = urllib.request.Request(
#                 url_2d, headers={"User-Agent": "Mozilla/5.0"}
#             )
#             with urllib.request.urlopen(
#                 req, context=ssl_context
#             ) as response, open(file_path, "wb") as out_file:
#                 out_file.write(response.read())
#             print(f"✓ Downloaded 2D fallback: {file_name}.sdf")
#         except Exception as e:
#             print(f"✗ Failed {file_name}: {e}")

import os
import ssl
import urllib.request

output_dir = r"C:\Users\Admin\molecules"
ssl_context = ssl._create_unverified_context()

# Direct URLs for true 3D equivalents
fixes = {
    # Glutamic acid (3D neutral equivalent for MSG)
    "msg_glutamate": "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/cid/33032/SDF?record_type=3d",
    # Hemin / Heme 3D coordinates from PubChem CID 16760558
    "heme_3d": "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/cid/16760558/SDF?record_type=3d",
}

for name, url in fixes.items():
    file_path = os.path.join(output_dir, f"{name}.sdf")
    try:
        req = urllib.request.Request(
            url, headers={"User-Agent": "Mozilla/5.0"}
        )
        with urllib.request.urlopen(
            req, context=ssl_context
        ) as response, open(file_path, "wb") as out_file:
            out_file.write(response.read())
        print(f"✓ Downloaded 3D: {name}.sdf")
    except Exception as e:
        print(f"✗ Failed {name}: {e}")