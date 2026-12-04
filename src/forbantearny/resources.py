"""Inspect the local English speech assets without loading or downloading models."""
from importlib.util import find_spec
from .config import resource_path

WHISPER_MODELS = ('tiny.en', 'base.en', 'small.en', 'medium.en', 'large-v3', 'large-v3-turbo')
VOSK_MODELS = ('vosk-model-small-en-us-0.15', 'vosk-model-en-us-0.22-lgraph',
               'vosk-model-en-us-0.22', 'vosk-model-en-us-0.42-gigaspeech')
SPACY_MODELS = ('en_core_web_sm', 'en_core_web_md', 'en_core_web_lg', 'en_core_web_trf')


def model_inventory(*, root=None, models=None):
    """Return a list of dictionaries describing expected assets and missing files.

    Presence checks are not checksums or inference tests. The two large Whisper
    models are multilingual; all other Whisper entries are English-specific.
    """
    directory = resource_path('models', root=root, override=models)
    results = []

    def add(engine, name, paths):
        missing = [str(p) for p in paths if not p.is_file() or p.stat().st_size == 0]
        results.append({'engine': engine, 'model': name, 'available': not missing,
                        'missing': missing})

    for name in WHISPER_MODELS:
        path = directory / f'whisper-{name}-ct2'
        add('whisper', name, [path / f for f in ('model.bin', 'config.json', 'tokenizer.json')])
    for name in VOSK_MODELS:
        add('vosk', name, [directory / name / f for f in ('am/final.mdl', 'conf/model.conf')])
    for precision in ('fp32', 'fp16', 'int8'):
        suffix = '' if precision == 'fp32' else f'.{precision}'
        add('kokoro', precision, [directory / f'kokoro-v1.0{suffix}.onnx', directory / 'voices-v1.0.bin'])
    for quality in ('low', 'medium', 'high'):
        name = f'en_US-lessac-{quality}.onnx'
        add('piper', quality, [directory / name, directory / f'{name}.json'])
    for name in SPACY_MODELS:
        available = find_spec(name) is not None
        results.append({'engine': 'spacy', 'model': name, 'available': available,
                        'missing': [] if available else [f'Python package: {name}']})
    return results
