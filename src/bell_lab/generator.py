"""Seeded recipe sampling; outputs definitions only."""
import numpy as np
from scipy.stats import truncnorm
from .config import read_yaml, parse_bank, save_bank
from .models import number, safe_name


def sample(spec, rng):
    if not isinstance(spec, dict):
        raise ValueError('distribution must be a mapping')
    kind = spec.get('distribution')
    keys = {'uniform': {'min', 'max'}, 'log_uniform': {'min', 'max'},
            'normal': {'min', 'max', 'mean', 'std'}, 'choice': {'values', 'probabilities'}}
    if kind not in keys or set(spec) - keys[kind] - {'distribution'}:
        raise ValueError(f'unknown distribution or fields: {kind!r}')
    if kind == 'choice':
        values = spec.get('values')
        if not isinstance(values, list) or not values:
            raise ValueError('choice values must be a nonempty list')
        probabilities = spec.get('probabilities')
        if probabilities is not None:
            if not isinstance(probabilities, list) or len(probabilities) != len(values):
                raise ValueError('probabilities must match values')
            for p in probabilities:
                number(p, 'probability', high=1)
            if not np.isclose(sum(probabilities), 1):
                raise ValueError('probabilities must sum to 1')
        return values[int(rng.choice(len(values), p=probabilities))]
    low = number(spec['min'], 'min', low=-np.inf)
    high = number(spec['max'], 'max', low=-np.inf)
    if high < low:
        raise ValueError('max must be >= min')
    if kind == 'log_uniform' and low <= 0:
        raise ValueError('log_uniform requires positive bounds')
    if kind == 'normal':
        mean = number(spec['mean'], 'mean', low=-np.inf)
        std = number(spec['std'], 'std', positive=True)
        if low == high:
            return float(low)
        return float(truncnorm.rvs((low-mean)/std, (high-mean)/std, loc=mean, scale=std, random_state=rng))
    if kind == 'log_uniform':
        return float(np.exp(rng.uniform(np.log(low), np.log(high))))
    return float(rng.uniform(low, high))


def generate(data):
    if set(data) != {'generator'} or not isinstance(data['generator'], dict):
        raise ValueError('expected generator mapping')
    recipe = data['generator']
    if set(recipe) - {'count', 'seed', 'name_prefix', 'parameters'}:
        raise ValueError('generator: unknown fields')
    count, seed = recipe.get('count'), recipe.get('seed')
    if isinstance(count, bool) or not isinstance(count, int) or count < 1:
        raise ValueError('count: expected positive integer')
    if isinstance(seed, bool) or not isinstance(seed, int) or seed < 0:
        raise ValueError('seed: expected nonnegative integer')
    prefix = safe_name(recipe.get('name_prefix', 'bell'))
    parameters = recipe.get('parameters')
    if not isinstance(parameters, dict) or 'pitch' not in parameters:
        raise ValueError('parameters: mapping with pitch required')
    if set(parameters) - {'profile', 'pitch', 'decay', 'brightness', 'inharmonicity', 'strike'}:
        raise ValueError('parameters: unknown parameter')
    rng, bells = np.random.default_rng(seed), []
    for i in range(1, count + 1):
        bell = {'name': f'{prefix}_{i:04d}'}
        for key in sorted(parameters):
            try:
                bell[key] = sample(parameters[key], rng)
            except (ValueError, TypeError, KeyError) as exc:
                raise ValueError(f'parameter {key}: {exc}') from exc
        bells.append(bell)
    bank = {'bells': bells}
    parse_bank(bank)
    return bank


def generate_file(recipe, output):
    try:
        bank = generate(read_yaml(recipe))
        save_bank(bank, output)
        return bank
    except (ValueError, TypeError, KeyError) as exc:
        raise ValueError(f'{recipe}: {exc}') from exc
