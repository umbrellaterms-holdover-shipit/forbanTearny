import multiprocessing as mp
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

from forbantearny.ipc import FileChannel


def _write_many(root, prefix):
    ch = FileChannel('multi', root=root, slots=3)
    for i in range(12):
        ch.write(f'{prefix}:{i}'.encode(), timeout=15)


def _read_many(root, result):
    ch = FileChannel('multi', root=root, slots=3)
    data = []
    for _ in range(12):
        block = ch.read(timeout=15)
        data.append(block.data)
        block.ack()
    result.put(data)


class FileChannelTests(unittest.TestCase):
    def setUp(self):
        self.temp = TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.channel = FileChannel('test', root=self.root, slots=2, block_size=8)

    def test_roundtrip_and_reuse(self):
        for data in (b'hello', b'', b'12345678'):
            self.channel.write(data, timeout=0)
            block = self.channel.read(timeout=0)
            self.assertEqual(block.data, data)
            self.assertEqual(self.channel.inspect()['reading'], 1)
            block.ack()
            self.assertEqual(self.channel.inspect()['empty'], 2)
            with self.assertRaises(RuntimeError):
                block.ack()

    def test_save_and_skip(self):
        self.channel.write(b'one')
        block = self.channel.read()
        saved = block.save()
        self.assertEqual(saved.read_bytes(), b'one')
        self.assertEqual(saved.parent, self.channel.saved)
        with self.assertRaises(RuntimeError):
            block.save()
        self.channel.write(b'two')
        self.channel.read().skip()
        self.assertEqual(list(self.channel.saved.iterdir()), [saved])
        self.assertEqual(self.channel.inspect()['empty'], 2)

    def test_capacity_and_claim(self):
        self.channel.write(b'a')
        self.channel.write(b'b')
        claimed = self.channel.read()
        with self.assertRaises(TimeoutError):
            self.channel.write(b'c', timeout=0)
        claimed.ack()
        self.channel.write(b'c', timeout=0)
        for _ in range(2):
            self.channel.read().ack()

    def test_timeouts(self):
        for timeout in (0, 0.02):
            with self.assertRaises(TimeoutError):
                self.channel.read(timeout=timeout)
        for timeout in (-1, float('inf'), float('nan')):
            with self.assertRaises(ValueError):
                self.channel.read(timeout=timeout)

    def test_invalid_capacity_and_names(self):
        with self.assertRaises(ValueError):
            self.channel.write(b'123456789')
        for name in ('../elsewhere', 'a/b', 'NUL', ''):
            with self.assertRaises(ValueError):
                FileChannel(name, root=self.root)
        with self.assertRaises(ValueError):
            FileChannel('bad', root=self.root, slots=0)
        self.assertEqual(self.channel.inspect()['empty'], 2)

    def test_unpublished_and_abandoned_slots(self):
        slot = self.channel.path / 'slot_0000'
        slot.mkdir()
        (slot / 'writing').write_bytes(b'partial')
        with self.assertRaises(TimeoutError):
            self.channel.read(timeout=0)
        self.channel.write(b'complete', timeout=0)
        claimed = self.channel.read(timeout=0)
        self.assertEqual(claimed.data, b'complete')
        self.assertEqual(self.channel.inspect()['writing'], 1)
        self.assertEqual(self.channel.inspect()['reading'], 1)
        with self.assertRaises(TimeoutError):
            self.channel.write(b'x', timeout=0)
        claimed.ack()
        self.assertEqual((slot / 'writing').read_bytes(), b'partial')

    def test_default_root(self):
        with patch('forbantearny.ipc.channel.resource_path', return_value=self.root) as resolve:
            ch = FileChannel('default')
        resolve.assert_called_once_with('ipc')
        self.assertEqual(ch.path, self.root / 'default')

    def test_multiple_processes(self):
        ctx = mp.get_context('spawn')
        result = ctx.Queue()
        jobs = [ctx.Process(target=_read_many, args=(self.root, result)) for _ in range(2)]
        jobs += [ctx.Process(target=_write_many, args=(self.root, p)) for p in ('a', 'b')]
        try:
            for job in jobs:
                job.start()
            received = result.get(timeout=20) + result.get(timeout=20)
            for job in jobs:
                job.join(5)
                self.assertEqual(job.exitcode, 0)
            expected = [f'{p}:{i}'.encode() for p in ('a', 'b') for i in range(12)]
            self.assertCountEqual(received, expected)
            self.assertEqual(FileChannel('multi', root=self.root, slots=3).inspect()['empty'], 3)
        finally:
            for job in jobs:
                if job.is_alive():
                    job.terminate()
                if job.pid is not None:
                    job.join()
            result.close()
            result.join_thread()


if __name__ == '__main__':
    unittest.main()
