import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch
import zipfile

SCRIPTS = Path(__file__).resolve().parents[1] / 'scripts'
sys.path.insert(0, str(SCRIPTS))
try:
    import workspace_submit as submit
    import workspace_accept as accept
    import workspace_sync as sync
finally:
    sys.path.remove(str(SCRIPTS))


class SubmissionTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.state = {'build': 21, 'sha256': 'a'*64, 'files': {'scratch/example.py': sync.digest(b'old'), 'scratch/missing.py': sync.digest(b'old')}}
        self.write('.gitignore', b'ignored.py\n')
        self.write('scratch/example.py', b'new')
        self.write('scratch/new.py', b'hello')
        self.write('scratch/ignored.py', b'ignore')
        self.write('apex-ignore/data/private.py', b'private')
        self.write('apps/flowtext/frontend/.npm-cache/cache.py', b'cache')
        self.write('apps/flowtext/frontend/dist/code.js', b'generated')
        self.write('apps/flowtext/frontend/package-lock.json', b'{}')
        self.write('assets/audio/you_dont_need_to_think.wav', b'test')
        self.write('assets/datasets/unknown.json', b'private data')
        self.write('src/secret.key', b'private')
        self.write('scratch/workspace_sync.py', b'old utility')
        self.write('pyproject.toml', b'local')

    def write(self, name, data):
        p = self.root / name
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)

    def packet(self, manifest, contents):
        data = submit.packet_bytes(manifest, contents)
        path = self.root / f'submission-{manifest["base_build"]:04d}-{sync.digest(data)}.zip'
        path.write_bytes(data)
        return path

    def test_collection(self):
        m, c = submit.collect(self.root, self.state)
        self.assertEqual(set(c), {'scratch/example.py', 'scratch/new.py', 'apps/flowtext/frontend/package-lock.json', 'assets/audio/you_dont_need_to_think.wav'})
        self.assertNotIn('scratch/missing.py', {x['path'] for x in m['changes']})
        self.assertEqual(submit.packet_bytes(m,c), submit.packet_bytes(*submit.collect(self.root,self.state)))

    def test_opt_in(self):
        with patch.object(submit, 'EXTRA_ASSETS', ['assets/datasets/unknown.json']), patch.object(submit, 'INCLUDE_PROJECT_SETTINGS', True), patch.object(submit, 'DELETE_PATHS', ['scratch/missing.py']):
            m,c = submit.collect(self.root,self.state)
        self.assertIn('pyproject.toml', c)
        self.assertIn('assets/datasets/unknown.json', c)
        self.assertIn({'path':'scratch/missing.py','before':sync.digest(b'old'),'after':None},m['changes'])

    def test_merge_and_repeat(self):
        m,c = submit.collect(self.root,self.state)
        p = self.packet(m,c)
        loaded, bytes_, sha = accept.read_packet(p)
        self.assertEqual((loaded,bytes_), (m,c))
        base = {'scratch/example.py':b'old','scratch/missing.py':b'old'}
        head = dict(base, **{'scratch/upstream.py':b'upstream'})
        result = accept.merge(base,head,loaded['changes'],bytes_)
        self.assertEqual(result['scratch/upstream.py'], b'upstream')
        self.assertEqual(accept.merge(base,result,loaded['changes'],bytes_),result)
        self.assertEqual(result['scratch/example.py'], b'new')

    def test_conflict_and_false_base(self):
        m,c = submit.collect(self.root,self.state)
        base = {'scratch/example.py':b'old'}
        with self.assertRaisesRegex(RuntimeError,'conflicts'):
            accept.merge(base,{'scratch/example.py':b'upstream'},m['changes'],c)
        with self.assertRaisesRegex(RuntimeError,'Incorrect base'):
            accept.merge({}, {},m['changes'],c)

    def test_tampering_and_private_paths(self):
        m,c = submit.collect(self.root,self.state)
        c['scratch/example.py'] = b'tampered'
        with self.assertRaisesRegex(RuntimeError,'Content hash mismatch'):
            accept.read_packet(self.packet(m,c))
        for name in ['apex-ignore/x.py', 'apps/flowtext/frontend/.env', 'src/models/x.py', 'src/x.key', '../foo.py']:
            with self.subTest(name=name):
                try: permitted=submit.allowed(name,extra={name},settings=True)
                except RuntimeError: permitted=False
                self.assertFalse(permitted)

    def test_case_collision(self):
        changes = [{'path':'scratch/A.py','before':None,'after':sync.digest(b'x')}]
        with self.assertRaisesRegex(RuntimeError,'Case collision'):
            accept.merge({}, {'scratch/a.py':b'y'},changes,{'scratch/A.py':b'x'})

    def test_stage_actual_archives(self):
        def build(number, files):
            path=self.root / f'build-{number:04d}.zip'
            with zipfile.ZipFile(path,'w') as z:
                for name,data in dict(files, **{'pyproject.toml':b'[project]\nname="forbanTearny"', 'BUILD_MANIFEST.json':json.dumps({'build':number}).encode()}).items():
                    z.writestr('forbanTearny/'+name,data)
            return path
        base=build(21,{'scratch/example.py':b'old'})
        head=build(22,{'scratch/example.py':b'old','scratch/other.py':b'upstream'})
        state=dict(self.state,sha256=sync.digest(base.read_bytes()))
        m,c=submit.collect(self.root,state)
        packet=self.packet(m,c)
        dest=self.root/'stage'
        accept.stage(base,head,packet,dest)
        self.assertEqual((dest/'scratch/example.py').read_bytes(),b'new')
        self.assertEqual((dest/'scratch/other.py').read_bytes(),b'upstream')
        self.assertEqual((dest/'assets/audio/you_dont_need_to_think.wav').read_bytes(),b'test')

if __name__=='__main__': unittest.main()
