"""Rank input devices by observed peak signal using the shared audio recorder."""
import numpy as np
from forbantearny.audio import record

SECONDS = 5


def main():
    import sounddevice as sd
    results = []
    print('Make continuous noise while testing input devices.')
    for index, device in enumerate(sd.query_devices()):
        if not device['max_input_channels']:
            continue
        name = device['name']
        print(f'Testing {index}: {name}', flush=True)
        try:
            samples, _ = record(SECONDS, int(device['default_samplerate']), device=index)
        except (sd.PortAudioError, ValueError) as exc:
            print(f'  Unavailable: {exc}')
            continue
        results.append((float(np.max(np.abs(samples))), index, name))
    for peak, index, name in sorted(results, reverse=True):
        print(f'{index:3} {peak:.5f} {name}')


if __name__ == '__main__':
    main()
