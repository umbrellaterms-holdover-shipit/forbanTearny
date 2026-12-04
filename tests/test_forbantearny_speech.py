import sys
import tempfile
import unittest
from pathlib import Path
from types import SimpleNamespace
from unittest.mock import Mock, patch

import numpy as np
from forbantearny.audio import resample
from forbantearny.speech import speak, transcribe, clear_model_cache


class SpeechTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.models = self.root / 'apex-ignore/models'
        clear_model_cache()
        self.addCleanup(clear_model_cache)

    def assets(self, *names):
        for name in names:
            path = self.models / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b'fake model for mock tests')

    def test_resample(self):
        x = np.zeros((2205, 2), dtype=np.float32)
        y, rate = resample(x, 22050, 16000)
        self.assertEqual((y.shape, rate, y.dtype), ((1600, 2), 16000, np.float32))
        np.testing.assert_array_equal(y, 0)
        self.assertEqual(resample(x[:0], 22050, 16000)[0].shape, (0, 2))
        with self.assertRaises(ValueError):
            resample(x, 22050, 0)

    def test_missing_assets(self):
        with self.assertRaisesRegex(FileNotFoundError, 'model.bin'):
            transcribe([.1], 16000, root=self.root)
        with self.assertRaisesRegex(FileNotFoundError, 'voices-v1.0.bin'):
            speak('hello', root=self.root)
        with self.assertRaisesRegex(FileNotFoundError, 'final.mdl'):
            transcribe([.1], 16000, engine='vosk', root=self.root)

    def test_whisper_local_and_cache(self):
        self.assets(*(f'whisper-tiny.en-ct2/{f}' for f in ('model.bin', 'config.json', 'tokenizer.json')))
        fake = Mock()
        model = fake.WhisperModel.return_value
        model.transcribe.side_effect = lambda *a, **k: (iter([SimpleNamespace(text=' one '), SimpleNamespace(text=' two')]), None)
        with patch.dict(sys.modules, {'faster_whisper': fake}):
            x = np.zeros((2205, 2), dtype=np.float32)
            for _ in range(2):
                self.assertEqual(transcribe(x, 22050, root=self.root), 'one two')
            fake.WhisperModel.assert_called_once_with(str(self.models / 'whisper-tiny.en-ct2'), device='cpu', compute_type='int8', local_files_only=True)
            args, kwargs = model.transcribe.call_args
            self.assertEqual(args[0].shape, (1600,))
            self.assertEqual(kwargs, {'language': 'en', 'beam_size': 5})
            clear_model_cache()
            transcribe(x, 22050, root=self.root)
            self.assertEqual(fake.WhisperModel.call_count, 2)

    def test_vosk_final_result_and_pcm(self):
        name = 'vosk-model-small-en-us-0.15'
        self.assets(f'{name}/am/final.mdl', f'{name}/conf/model.conf')
        fake = Mock()
        rec = fake.KaldiRecognizer.return_value
        rec.AcceptWaveform.side_effect = [True, False]
        rec.Result.return_value = '{"text":"first"}'
        rec.FinalResult.return_value = '{"text":"last"}'
        with patch.dict(sys.modules, {'vosk': fake}):
            text = transcribe(np.full(5000, .5), 16000, engine='vosk', root=self.root)
        self.assertEqual(text, 'first last')
        fake.Model.assert_called_once_with(model_path=str(self.models / name))
        fake.KaldiRecognizer.assert_called_once_with(fake.Model.return_value, 16000)
        self.assertEqual([len(c.args[0]) for c in rec.AcceptWaveform.call_args_list], [8000, 2000])
        self.assertEqual(rec.AcceptWaveform.call_args_list[0].args[0][:2], b'\x00\x40')

    def test_kokoro_config_override_and_output(self):
        self.assets('kokoro-v1.0.int8.onnx', 'voices-v1.0.bin')
        (self.root / 'config.toml').write_text("[tts]\nkokoro_model='int8'\nvoice='af_other'\nspeed=0.8\n")
        fake = Mock()
        fake.Kokoro.return_value.create.return_value = (np.array([.1, -.2]), 24000)
        with patch.dict(sys.modules, {'kokoro_onnx': fake}):
            x, rate = speak('hello', root=self.root, voice='af_sarah')
        fake.Kokoro.assert_called_once_with(str(self.models / 'kokoro-v1.0.int8.onnx'), str(self.models / 'voices-v1.0.bin'))
        fake.Kokoro.return_value.create.assert_called_once_with('hello', voice='af_sarah', speed=.8, lang='en-us')
        self.assertEqual((x.dtype, rate), (np.float32, 24000))
        np.testing.assert_allclose(x, [.1, -.2])

    def test_validation_and_empty(self):
        self.assertEqual(transcribe(np.array([], dtype=np.float32), 16000, root=self.root), '')
        for kwargs in ({'engine': 'bad'}, {'model': '../remote'}, {'engine':'vosk','model':'bad'}):
            with self.assertRaises(ValueError):
                transcribe([.1], 16000, root=self.root, **kwargs)
        for kwargs in ({'engine':'piper'}, {'model':'bad'}, {'speed':0}, {'speed':float('inf')}):
            with self.assertRaises(ValueError):
                speak('hello', root=self.root, **kwargs)
        with self.assertRaises(ValueError):
            speak(' ', root=self.root)

    def test_custom_model_dir(self):
        self.assets('kokoro-v1.0.onnx','voices-v1.0.bin')
        fake = Mock()
        fake.Kokoro.return_value.create.return_value = ([.1], 24000)
        with patch.dict(sys.modules, {'kokoro_onnx':fake}):
            speak('hello', root=self.root / 'other', models=self.models)
        fake.Kokoro.assert_called_once_with(str(self.models / 'kokoro-v1.0.onnx'), str(self.models / 'voices-v1.0.bin'))

    def test_kokoro_empty_output(self):
        self.assets('kokoro-v1.0.onnx','voices-v1.0.bin')
        fake = Mock()
        fake.Kokoro.return_value.create.return_value = (np.empty(0), 24000)
        with patch.dict(sys.modules, {'kokoro_onnx':fake}), self.assertRaises(RuntimeError):
            speak('hello', root=self.root)


if __name__ == '__main__':
    unittest.main()
