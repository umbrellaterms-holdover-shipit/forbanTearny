"""Generate speech and compare local recognizers, no microphone required."""
from forbantearny.audio import play, write_wav
from forbantearny.config import resource_path
from forbantearny.resources import model_inventory
from forbantearny.speech import speak, transcribe

TEXT = 'The little machine found a new word. Floorkna.'
KOKORO_MODEL = 'fp32'
WHISPER_MODEL = 'tiny.en'
VOSK_MODEL = 'vosk-model-small-en-us-0.15'
PLAY = False


def main():
    available = {(r['engine'], r['model']): r['available'] for r in model_inventory()}
    if not available.get(('kokoro', KOKORO_MODEL)):
        print('Missing local Kokoro assets. Run the model inventory script or scripts/download-models-english.ps1 first.')
        return
    audio = speak(TEXT, model=KOKORO_MODEL)
    path = write_wav(resource_path('runtime') / 'speech-demo' / 'utterance.wav', *audio)
    print('Original:', TEXT)
    print('Saved:', path)
    for engine, model in [('whisper', WHISPER_MODEL), ('vosk', VOSK_MODEL)]:
        if available.get((engine, model)):
            print(engine + ':', transcribe(*audio, engine=engine, model=model))
        else:
            print(engine + ': missing local model ' + model)
    if PLAY:
        play(*audio)


if __name__ == '__main__':
    main()
