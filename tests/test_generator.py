from copy import deepcopy
import numpy as np
import pytest
from bell_lab.config import read_yaml, load_bank
from bell_lab.generator import generate, generate_file, sample


def test_reproducibility_bounds_roundtrip(tmp_path):
    recipe = read_yaml('recipes/random_bells.yaml')
    a = generate(recipe)
    assert a == generate(recipe)
    other = deepcopy(recipe)
    other['generator']['seed'] += 1
    assert a != generate(other)
    assert len(a['bells']) == 144
    for bell in a['bells']:
        for key in ('pitch', 'decay', 'brightness', 'inharmonicity', 'strike'):
            spec = recipe['generator']['parameters'][key]
            assert spec['min'] <= bell[key] <= spec['max']
    first, second = tmp_path / 'a.yaml', tmp_path / 'b.yaml'
    generate_file('recipes/random_bells.yaml', first)
    generate_file('recipes/random_bells.yaml', second)
    assert first.read_bytes() == second.read_bytes()
    assert len(load_bank(first)) == 144
    assert 'distribution:' not in first.read_text()


@pytest.mark.parametrize('spec', [
    {'distribution': 'log_uniform', 'min': 0, 'max': 10},
    {'distribution': 'uniform', 'min': 2, 'max': 1},
    {'distribution': 'normal', 'min': 0, 'max': 1, 'mean': .5, 'std': 0},
    {'distribution': 'choice', 'values': ['a'], 'probabilities': [.2]},
])
def test_invalid_distribution(spec):
    with pytest.raises(ValueError):
        sample(spec, np.random.default_rng(42))
