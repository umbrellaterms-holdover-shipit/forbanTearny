"""Three independent processes exchange bytes through two filesystem channels."""
from multiprocessing import get_context
from pathlib import Path
from tempfile import TemporaryDirectory

from forbantearny.ipc import FileChannel

# Change these to experiment. None uses a temporary directory, cleaned at exit.
ROOT = None
MESSAGES = ['floorkna', 'rie', 'torreshstshie', 'queair', 'uior']
SLOTS = 2
TIMEOUT = 10


def channel(name, root):
    return FileChannel(name, root=root, slots=SLOTS)


def produce(root):
    out = channel('words', root)
    for word in MESSAGES:
        out.write(word.encode('utf-8'), timeout=TIMEOUT)


def transform(root):
    source, target = channel('words', root), channel('transformed', root)
    for _ in MESSAGES:
        block = source.read(timeout=TIMEOUT)
        target.write(block.data.upper(), timeout=TIMEOUT)
        block.ack()


def consume(root):
    source = channel('transformed', root)
    for i in range(1, len(MESSAGES) + 1):
        block = source.read(timeout=TIMEOUT)
        if i % 2 == 0:
            print('SKIP:', block.data.decode(), flush=True)
            block.skip()
        else:
            print('SAVE:', block.data.decode(), block.save().name, flush=True)


def run(root):
    # A fresh unique subdirectory avoids consuming leftovers from earlier runs.
    with TemporaryDirectory(prefix='file-ipc-', dir=root) as work:
        ctx = get_context('spawn')
        jobs = [ctx.Process(target=fn, args=(work,)) for fn in (produce, transform, consume)]
        try:
            for job in jobs:
                job.start()
            for job in jobs:
                job.join(TIMEOUT + 5)
            if any(job.exitcode != 0 for job in jobs):
                raise RuntimeError(f'Process failure: {[j.exitcode for j in jobs]}')
            saved = sorted(p.read_bytes().decode() for p in channel('transformed', work).saved.glob('*.bin'))
            print('Saved blocks:', saved)
            print('The temporary channel directory is cleaned on exit.')
        finally:
            for job in jobs:
                if job.is_alive():
                    job.terminate()
                if job.pid is not None:
                    job.join()


if __name__ == '__main__':
    if ROOT is not None:
        Path(ROOT).mkdir(parents=True, exist_ok=True)
    run(ROOT)
