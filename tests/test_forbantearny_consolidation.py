import importlib.util
from pathlib import Path
import sys
import tempfile
from threading import Thread
import unittest
from unittest.mock import MagicMock, Mock, patch

import numpy as np
from forbantearny.audio import record_chunks
from forbantearny.ipc import FileChannel
from forbantearny.speech import feed_vosk

ROOT = Path(__file__).resolve().parents[1]


def script(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / 'apps/emdremember' / (name + '.py'))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class ConsolidationTests(unittest.TestCase):
    def test_continuous_audio_and_overflow(self):
        sd = MagicMock()
        stream = sd.InputStream.return_value.__enter__.return_value
        stream.read.side_effect = [(np.array([[.25], [.5]], dtype=np.float32), False),
                                   (np.zeros((2, 1), dtype=np.float32), True)]
        with patch.dict(sys.modules, {'sounddevice': sd}):
            chunks = record_chunks(2, 16000, device=3)
            samples, rate = next(chunks)
            np.testing.assert_array_equal(samples, [.25, .5])
            self.assertEqual(rate, 16000)
            with self.assertRaisesRegex(RuntimeError, 'overflow'):
                next(chunks)
        sd.InputStream.assert_called_once_with(samplerate=16000, channels=1, dtype='float32', device=3)
        sd.InputStream.return_value.__exit__.assert_called_once()

    def test_recorder_publishes_complete_pcm_and_end_marker(self):
        app = script('recorder')
        def chunks(*args, **kwargs):
            yield np.array([.5, -.5], dtype=np.float32), 16000
            raise KeyboardInterrupt
        with patch.object(app, 'FileChannel') as factory, patch.object(app, 'record_chunks', chunks):
            app.main()
        channel = factory.return_value
        self.assertEqual([c.args[0] for c in channel.write.call_args_list], [b'\x00\x40\x00\xc0', b''])
        factory.assert_called_once_with(app.CHANNEL, slots=1, block_size=4096)

    def test_listener_real_file_channel_and_recognizer_lifecycle(self):
        app = script('listener')
        with tempfile.TemporaryDirectory() as directory:
            channel = FileChannel('test', root=directory, slots=1, block_size=4)
            rec = Mock()
            rec.AcceptWaveform.side_effect = [False, True]
            rec.Result.return_value = '{"text":"first phrase"}'
            rec.FinalResult.return_value = '{"text":"last phrase"}'
            payloads = [b'\x01\x00', b'\x02\x00', b'']
            # Make the test fail rather than hang if no final marker arrives.
            original_read = channel.read
            channel.read = lambda: original_read(timeout=3)
            errors = []
            def produce():
                try:
                    for data in payloads:
                        channel.write(data, timeout=3)
                except Exception as exc:
                    errors.append(exc)
            thread = Thread(target=produce)
            thread.start()
            output = Path(directory) / 'heard.txt'
            try:
                app.listen(channel, rec, output)
            finally:
                thread.join(5)
            self.assertFalse(thread.is_alive())
            self.assertFalse(errors)
            self.assertEqual(output.read_text(), 'first phrase\nlast phrase\n')
            self.assertEqual([c.args[0] for c in rec.AcceptWaveform.call_args_list], payloads[:-1])
            self.assertEqual(channel.inspect()['empty'], 1)

    def test_reject_partial_pcm(self):
        with self.assertRaises(ValueError):
            feed_vosk(Mock(), b'x')

    def test_word_sayer_import_is_inert(self):
        with patch.dict(sys.modules, {'pyttsx3': None}):
            self.assertTrue(callable(script('word_sayer').main))
