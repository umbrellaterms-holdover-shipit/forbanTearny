from dataclasses import replace
from pathlib import Path
import shutil
import numpy as np
import pytest
from scipy.io import wavfile
from bell_lab.models import Bell, Mode
from bell_lab.synthesis import synthesize, resolve_modes
from bell_lab.audio import export_wav
from bell_lab.cli import main


@pytest.mark.parametrize('profile', ['bell', 'chime', 'glass', 'gong'])
def test_audio(profile, tmp_path):
    bell = Bell('test', profile=profile, decay=.1)
    audio = synthesize(bell, max_duration=1)
    assert np.all(np.isfinite(audio))
    assert np.max(np.abs(audio)) == pytest.approx(.9)
    assert audio[0] == 0 and audio[-1] == 0
    assert np.array_equal(audio, synthesize(bell, max_duration=1))
    path = tmp_path / 'test.wav'
    export_wav(path, audio)
    rate, pcm = wavfile.read(path)
    assert rate == 44100 and pcm.dtype == np.int16 and pcm.ndim == 1
    assert np.max(np.abs(pcm)) < 32767


def test_explicit_frequency_and_override():
    bell = Bell('exact', modes=(Mode(440, 1, .1),))
    assert resolve_modes(bell) == bell.modes
    a = synthesize(bell, max_duration=.5)
    b = synthesize(replace(bell, pitch=220, brightness=0, inharmonicity=1, profile='gong'), max_duration=.5)
    assert np.array_equal(a, b)
    frequency = np.fft.rfftfreq(len(a), 1/44100)[np.argmax(np.abs(np.fft.rfft(a)))]
    assert frequency == pytest.approx(440, abs=2)
    assert not np.array_equal(a, synthesize(replace(bell, modes=(Mode(880, 1, .1),)), max_duration=.5))


def test_profiles_and_parameter_effects():
    base = Bell('base')
    modes = resolve_modes(base)
    assert len({tuple(m.frequency for m in resolve_modes(replace(base, profile=p))) for p in ['bell','chime','glass','gong']}) == 4
    bright = resolve_modes(replace(base, brightness=1))
    soft = resolve_modes(replace(base, strike=0))
    assert bright[-1].amplitude > modes[-1].amplitude > soft[-1].amplitude
    assert resolve_modes(replace(base, pitch=880))[0].frequency == 2*modes[0].frequency


def test_nyquist_and_duration():
    with pytest.raises(ValueError, match='Nyquist'):
        synthesize(Bell('high', modes=(Mode(30000, 1, 1),)))
    assert len(synthesize(Bell('long', decay=100), max_duration=.1)) == 4410


def test_gradual_fade_within_duration_cap():
    bell = Bell('sustained', modes=(Mode(440, 1, 100),))
    rate = 8000
    reference = synthesize(bell, sample_rate=rate, max_duration=3, fade_seconds=.01)
    faded = synthesize(bell, sample_rate=rate, max_duration=3)
    assert len(faded) == 3 * rate
    np.testing.assert_allclose(faded[:2*rate], reference[:2*rate])
    envelope = .5 + .5 * np.cos(np.linspace(0, np.pi, rate))
    np.testing.assert_allclose(faded[2*rate:-80], reference[2*rate:-80] * envelope[:-80], atol=1e-12)
    assert faded[-1] == 0


def test_fade_longer_than_audio():
    bell = Bell('short')
    a = synthesize(bell, max_duration=.1, fade_seconds=1)
    b = synthesize(bell, max_duration=.1, fade_seconds=.1)
    assert np.array_equal(a, b) and a[-1] == 0


@pytest.mark.parametrize('seconds', [0, -1, float('nan'), float('inf')])
def test_invalid_fade_duration(seconds):
    with pytest.raises(ValueError, match='fade_seconds'):
        synthesize(Bell('invalid'), fade_seconds=seconds)


def test_cli_bank_directories(tmp_path):
    source, output = tmp_path/'banks', tmp_path/'output'
    source.mkdir()
    for name in ('bronze', 'glass', 'experimental'):
        shutil.copyfile(Path('banks')/f'{name}.yaml', source/f'{name}.yaml')
    main(['render', str(source), '--output', str(output), '--max-duration', '.05'])
    assert len(list(output.glob('*/*.wav'))) == 9
    assert (output/'bronze'/'cathedral.wav').exists()
