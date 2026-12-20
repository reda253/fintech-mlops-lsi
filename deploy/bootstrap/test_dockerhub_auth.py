"""Execute the actual shell guard; never contact a registry or use real credentials."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile
import textwrap
import unittest

ROOT = Path(__file__).resolve().parents[2]
ACTION = ROOT / '.github/actions/setup-dockerhub/action.yml'
GIT_BASH = Path('C:/Program Files/Git/bin/bash.exe')
BASH = str(GIT_BASH) if sys.platform == 'win32' and GIT_BASH.is_file() else (
    shutil.which('bash') if sys.platform != 'win32' else None)


@unittest.skipUnless(BASH, 'Linux bash or Windows Git Bash required')
class DockerHubGuardTests(unittest.TestCase):
    def guard(self, **changes):
        script = textwrap.dedent(ACTION.read_text().split('      run: |\n', 1)[1].split('\n    - ', 1)[0])
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            env = dict(os.environ, HUB_USERNAME='fixture-user', HUB_TOKEN='synthetic-only',
                       EVENT_NAME='pull_request', HEAD_REPOSITORY='reda253/fintech-mlops-lsi',
                       REPOSITORY='reda253/fintech-mlops-lsi', ACTOR='fixture-author',
                       RUNNER_TEMP=root.as_posix(), GITHUB_ENV=(root/'env').as_posix(),
                       GITHUB_OUTPUT=(root/'output').as_posix(), DOCKER_AUTH_CONFIG='')
            env.update(changes)
            result = subprocess.run([BASH, '--noprofile', '--norc', '-e', '-o', 'pipefail'],
                                    input=script, text=True, capture_output=True, env=env, timeout=15)
            output = (root/'output').read_text() if (root/'output').exists() else ''
            configured = (root/'env').read_text() if (root/'env').exists() else ''
            configs = list(root.glob('dockerhub-config.*/config.json'))
            self.assertNotIn('synthetic-only', result.stdout + result.stderr + configured + output)
            self.assertTrue(all(p.read_text().strip() == '{"auths":{}}' for p in configs))
            return result, output, configured

    def test_trusted_runs_require_both_fields_and_never_fall_back(self):
        for changes in ({'HUB_USERNAME': ''}, {'HUB_TOKEN': ''}, {'HUB_USERNAME': '', 'HUB_TOKEN': ''}):
            result, output, configured = self.guard(**changes)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn('Owner setup required', result.stdout)
            self.assertEqual((output, configured), ('', ''))

    def test_trusted_pr_and_push_use_private_config(self):
        for event in ('pull_request', 'push', 'workflow_dispatch'):
            result, output, configured = self.guard(EVENT_NAME=event)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(output.strip(), 'authenticate=true')
            self.assertIn('DOCKER_CONFIG=', configured)

    def test_fork_and_dependabot_get_no_credentials(self):
        for changes in ({'HEAD_REPOSITORY': 'external/fork'}, {'ACTOR': 'dependabot[bot]'}):
            result, output, configured = self.guard(HUB_TOKEN='', **changes)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(output.strip(), 'authenticate=false')
            self.assertIn('DOCKER_CONFIG=', configured)
            result, output, configured = self.guard(**changes)
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual((output, configured), ('', ''))

    def test_ambient_auth_override_is_rejected_without_disclosure(self):
        result, output, configured = self.guard(DOCKER_AUTH_CONFIG='synthetic-only')
        self.assertNotEqual(result.returncode, 0)
        self.assertIn('Unexpected DOCKER_AUTH_CONFIG', result.stdout)
        self.assertEqual((output, configured), ('', ''))

    def test_unexpected_event_cannot_use_the_token(self):
        result, output, configured = self.guard(EVENT_NAME='pull_request_target')
        self.assertNotEqual(result.returncode, 0)
        self.assertEqual((output, configured), ('', ''))


class WorkflowWiringTests(unittest.TestCase):
    def test_all_affected_jobs_authenticate_before_docker_or_java(self):
        jobs = {
            'ci.yml': ('gateway-image', 'transaction-image', 'frontend-image', 'data-images',
                       'remaining-java-images', 'python-images', 'customer-image'),
            'p4-validation.yml': ('ha-runtime', 'validation-image'),
            'sonarcloud.yml': ('sonar-java',),
        }
        for filename, names in jobs.items():
            source = (ROOT/'.github/workflows'/filename).read_text()
            for name in names:
                job = re.search(r'^  '+re.escape(name)+r':\n(.*?)(?=^  [a-z][a-z0-9-]*:|\Z)',
                                source, re.MULTILINE | re.DOTALL).group(1)
                login = job.index('uses: ./.github/actions/setup-dockerhub')
                operation = job.find('run: docker build')
                if operation < 0:
                    operation = job.find('run: python3 -B deploy/bootstrap/docker_build_retry.py')
                if operation < 0:
                    operation = job.find('python3 -B deploy/bootstrap/postsync_image.py --build')
                if name == 'sonar-java':
                    operation = job.index('sh ./mvnw')
                self.assertGreater(operation, login, (filename, name))
                self.assertIn('token: ${{ secrets.DOCKERHUB_READ_TOKEN }}', job)

    def test_login_pin_logout_and_external_branch_boundary_remain_enforced(self):
        source = ACTION.read_text()
        self.assertIn("if: steps.policy.outputs.authenticate == 'true'", source)
        self.assertIn('docker/login-action@c94ce9fb468520275223c153574b00df6fe4bcc9', source)
        self.assertIn('logout: true', source)
        for filename in ('ci.yml', 'p4-validation.yml', 'sonarcloud.yml'):
            self.assertNotIn('pull_request_target', (ROOT/'.github/workflows'/filename).read_text())


if __name__ == '__main__':
    unittest.main()
