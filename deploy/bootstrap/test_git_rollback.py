import importlib.util
import json
import os
from pathlib import Path
import unittest
from unittest.mock import patch
import shutil
import subprocess
import sys
import tempfile

spec = importlib.util.spec_from_file_location('rollback', Path(__file__).with_name('git_rollback.py'))
rollback = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rollback)


class RollbackTests(unittest.TestCase):
    def test_requires_approved_database_artifact_compatibility(self):
        sha = 'a' * 40
        with patch.object(rollback, 'git', side_effect=[sha, sha, '', sha + ' ' + 'b'*40,
                                                       rollback.TARGET, 'deploy: promote test', 'no compatibility approval']):
            with self.assertRaisesRegex(ValueError, 'compatibility'):
                rollback.validate(sha)

    def test_rejects_injected_commit(self):
        with self.assertRaises(ValueError):
            rollback.validate('HEAD; arbitrary command')

    def test_rejects_failure_from_superseded_promotion(self):
        with patch.object(rollback, 'git', return_value='b' * 40):
            with self.assertRaisesRegex(ValueError, 'Stale'):
                rollback.validate('a' * 40)

    def test_rejects_rollback_loop(self):
        sha = 'a' * 40
        with patch.object(rollback, 'git', side_effect=[sha, sha, '', sha + ' ' + 'b'*40,
                                                       rollback.TARGET, 'revert: failed deployment']):
            with self.assertRaisesRegex(ValueError, 'recurse'):
                rollback.validate(sha)


@unittest.skipUnless(shutil.which('git'), 'git required')
class RollbackRepositoryTests(unittest.TestCase):
    def test_reverts_exact_promotion_only_to_a_local_bare_remote(self):
        self.execute_fixture()

    def test_concurrent_remote_update_is_never_overwritten(self):
        self.execute_fixture(race=True)

    def test_creates_one_draft_pr_and_reuses_it_without_touching_main(self):
        self.execute_fixture(production=True)

    def test_crash_after_branch_push_resumes_without_rewriting_main_or_branch(self):
        self.execute_fixture(production=True, crash=True)

    def test_tampered_remote_rollback_branch_is_rejected(self):
        self.execute_fixture(production=True, tamper=True)

    def execute_fixture(self, race=False, production=False, crash=False, tamper=False):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            remote, work = root / 'remote.git', root / 'work'
            subprocess.run(['git', 'init', '--bare', str(remote)], check=True, capture_output=True)
            subprocess.run(['git', 'init', '-b', 'main', str(work)], check=True, capture_output=True)
            def git(*args):
                return subprocess.check_output(['git', '-C', str(work), *args], text=True).strip()
            git('config', 'user.name', 'Isolated test')
            git('config', 'user.email', 'test@example.invalid')
            git('config', 'core.autocrlf', 'false')
            target = work / rollback.TARGET
            target.parent.mkdir(parents=True)
            target.write_text('resources: []\n')
            git('add', '.')
            git('commit', '-qm', 'initial')
            git('remote', 'add', 'origin', str(remote))
            git('push', '-u', 'origin', 'main')
            target.write_text('resources: []\n# new promotion\n')
            git('add', '.')
            git('commit', '-qm', 'deploy: promote fixture', '-m', 'Rollback-Compatibility: approved')
            git('push', 'origin', 'main')
            git('fetch', 'origin')
            sha = git('rev-parse', 'HEAD')
            if race:
                other = root / 'teammate'
                subprocess.run(['git', 'clone', '--branch', 'main', str(remote), str(other)],
                               check=True, capture_output=True)
                for key, value in [('user.name', 'Teammate fixture'),
                                   ('user.email', 'teammate@example.invalid')]:
                    subprocess.run(['git', '-C', str(other), 'config', key, value], check=True)
                (other / 'teammate.txt').write_text('Preserve concurrent work\n')
                subprocess.run(['git', '-C', str(other), 'add', '.'], check=True)
                subprocess.run(['git', '-C', str(other), 'commit', '-qm', 'unrelated concurrent update'], check=True)
                subprocess.run(['git', '-C', str(other), 'push', 'origin', 'main'], check=True,
                               capture_output=True)
                concurrent = subprocess.check_output(['git', '-C', str(other), 'rev-parse', 'HEAD'], text=True).strip()
            if production:
                previous = os.getcwd()
                try:
                    os.chdir(work)
                    if crash:
                        with patch.object(rollback,'gh',side_effect=['[]',RuntimeError('simulated API outage')]):
                            with self.assertRaisesRegex(RuntimeError,'simulated API outage'):
                                rollback.prepare(sha,'owner/repo')
                        existing = git('ls-remote','origin','refs/heads/rollback/deployment-'+sha).split()[0]
                        self.assertEqual(sha,git('--git-dir',str(remote),'rev-parse','main'))
                        git('switch','main')
                        with patch.object(rollback,'gh',side_effect=['[]','https://example.invalid/pr/7']):
                            self.assertEqual('https://example.invalid/pr/7',rollback.prepare(sha,'owner/repo'))
                        self.assertEqual(existing,git('ls-remote','origin','refs/heads/rollback/deployment-'+sha).split()[0])
                        self.assertEqual(sha,git('--git-dir',str(remote),'rev-parse','main'))
                        return
                    with patch.object(rollback, 'gh', side_effect=['[]', 'https://example.invalid/pr/7']) as client:
                        self.assertEqual('https://example.invalid/pr/7', rollback.prepare(sha, 'owner/repo'))
                        self.assertIn('--draft', client.call_args.args)
                        self.assertIn('--body-file', client.call_args.args)
                    if tamper:
                        (work/'unrelated.txt').write_text('A teammate change must never be reverted\n')
                        git('add','unrelated.txt'); git('commit','-qm','unrelated update on rollback branch')
                        git('push','origin','HEAD:refs/heads/rollback/deployment-'+sha)
                        changed = git('rev-parse','HEAD')
                        git('switch','main')
                        with patch.object(rollback,'gh',return_value=json.dumps([{'state':'OPEN','url':'https://example.invalid/pr/7'}])):
                            with self.assertRaisesRegex(ValueError,'not the exact'):
                                rollback.prepare(sha,'owner/repo')
                        self.assertEqual(changed,git('ls-remote','origin','refs/heads/rollback/deployment-'+sha).split()[0])
                        self.assertEqual(sha,git('--git-dir',str(remote),'rev-parse','main'))
                        return
                    git('switch', 'main')
                    with patch.object(rollback, 'gh', return_value=json.dumps([
                            {'state': 'OPEN', 'url': 'https://example.invalid/pr/7'}])) as client:
                        self.assertEqual('https://example.invalid/pr/7', rollback.prepare(sha, 'owner/repo'))
                        self.assertEqual(1, client.call_count)
                    with patch.object(rollback, 'gh', return_value=json.dumps([
                            {'state': 'CLOSED', 'url': 'https://example.invalid/pr/7'}])):
                        with self.assertRaisesRegex(ValueError, 'loop'):
                            rollback.prepare(sha, 'owner/repo')
                    self.assertEqual(sha, subprocess.check_output(
                        ['git', '--git-dir', str(remote), 'rev-parse', 'main'], text=True).strip())
                finally:
                    os.chdir(previous)
                return
            result = subprocess.run([sys.executable, str(Path(rollback.__file__).resolve()),
                                     '--commit', sha, '--execute', '--sandbox'], cwd=work, capture_output=True, text=True)
            if race:
                self.assertNotEqual(0, result.returncode)
                self.assertEqual(concurrent, subprocess.check_output(
                    ['git', '--git-dir', str(remote), 'rev-parse', 'main'], text=True).strip())
                return
            self.assertEqual(0, result.returncode, result.stderr)
            self.assertEqual('resources: []\n', target.read_text())
            self.assertTrue(git('log', '-1', '--format=%s').startswith('revert: failed deployment'))
            self.assertEqual(sha,
                             subprocess.check_output(['git', '--git-dir', str(remote), 'rev-parse', 'main'], text=True).strip())
            self.assertEqual(git('rev-parse', 'HEAD'), subprocess.check_output(
                ['git', '--git-dir', str(remote), 'rev-parse', 'rollback/deployment-' + sha], text=True).strip())
            repeated = subprocess.run([sys.executable, str(Path(rollback.__file__).resolve()),
                                       '--commit', sha, '--execute', '--sandbox'], cwd=work, capture_output=True)
            self.assertNotEqual(0, repeated.returncode)

    def test_rejects_unrelated_files(self):
        sha = 'a' * 40
        with patch.object(rollback, 'git', side_effect=[sha, sha, '', sha + ' ' + 'b'*40, 'services/pom.xml']):
            with self.assertRaisesRegex(ValueError, 'approved manifest'):
                rollback.validate(sha)
