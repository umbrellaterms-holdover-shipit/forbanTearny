"""Inspect your local speech/NLP models without accessing the network."""
from forbantearny.config import project_root, resource_path
from forbantearny.resources import model_inventory

# Configuration: None uses the shared config; override with a path if needed.
ROOT = None
MODELS = None

if __name__ == '__main__':
    print('Project:', project_root(ROOT))
    print('Models: ', resource_path('models', root=ROOT, override=MODELS))
    rows = model_inventory(root=ROOT, models=MODELS)
    for row in rows:
        status = 'PRESENT' if row['available'] else 'MISSING'
        print(f"{status:8} {row['engine']:8} {row['model']}")
        for missing in row['missing']:
            print('   ', missing)
    print(f"{sum(row['available'] for row in rows)}/{len(rows)} models present (not inference-tested).")
