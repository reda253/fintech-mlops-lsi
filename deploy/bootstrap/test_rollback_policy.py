import copy
import unittest

from rollback_policy import CONTEXT, activation, revision


class ActivationTests(unittest.TestCase):
    def setUp(self):
        self.routes = {
            'environments/team-rollback': {
                'can_admins_bypass': False,
                'protection_rules': [{'type': 'required_reviewers', 'prevent_self_review': True,
                                      'reviewers': [{'reviewer': {'login': 'reviewer'}}]}],
                'deployment_branch_policy': {'custom_branch_policies': True, 'protected_branches': False}},
            'environments/team-rollback/deployment-branch-policies': {
                'branch_policies': [{'name': 'main', 'type': 'branch'}]},
            'rules/branches/main': [
                {'type': 'required_status_checks', 'parameters': {
                    'strict_required_status_checks_policy': True,
                    'required_status_checks': [{'context': CONTEXT}]}},
                {'type': 'pull_request', 'parameters': {
                    'required_approving_review_count': 1, 'require_code_owner_review': True}}]}

    def read(self, repo, path):
        return copy.deepcopy(self.routes[path])

    def run_policy(self, enabled='true', actor='approved-bot'):
        activation('owner/repo', actor, enabled, 'approved-bot', self.read)

    def test_complete_configuration(self):
        self.run_policy()

    def test_disabled_and_unknown_actor(self):
        for enabled, actor in [('false', 'approved-bot'), ('true', 'other'), ('', 'approved-bot')]:
            with self.subTest(enabled=enabled, actor=actor), self.assertRaises(ValueError):
                self.run_policy(enabled, actor)

    def test_missing_environment(self):
        del self.routes['environments/team-rollback']
        with self.assertRaises(KeyError):
            self.run_policy()

    def test_unprotected_environment(self):
        self.routes['environments/team-rollback']['protection_rules'] = []
        with self.assertRaises(ValueError):
            self.run_policy()

    def test_admin_bypass(self):
        self.routes['environments/team-rollback']['can_admins_bypass'] = True
        with self.assertRaises(ValueError):
            self.run_policy()

    def test_wildcard_branch(self):
        self.routes['environments/team-rollback/deployment-branch-policies']['branch_policies'][0]['name'] = '*'
        with self.assertRaises(ValueError):
            self.run_policy()

    def test_missing_or_non_strict_required_guard(self):
        for value in (False, None):
            self.routes['rules/branches/main'][0]['parameters']['strict_required_status_checks_policy'] = value
            with self.assertRaises(ValueError):
                self.run_policy()


class RevisionTests(unittest.TestCase):
    def setUp(self):
        self.failed, self.head, self.parent = 'a'*40, 'b'*40, 'c'*40
        self.target = 'deploy/overlays/team-release/kustomization.yaml'
        self.routes = {
            'pulls/7': {'head': {'sha': self.head, 'ref': 'rollback/deployment-' + self.failed,
                                 'repo': {'full_name': 'owner/repo'}},
                        'base': {'ref': 'main', 'sha': self.failed}},
            'git/ref/heads/main': {'object': {'sha': self.failed}},
            'commits/' + self.head: {'parents': [{'sha': self.failed}], 'files': [{'filename': self.target}],
                                     'commit': {'message': 'revert: failed deployment ' + self.failed}},
            'commits/' + self.failed: {'parents': [{'sha': self.parent}], 'files': [{'filename': self.target}],
                                       'commit': {'message': 'deploy: promote test\n\nRollback-Compatibility: approved'}},
            'contents/' + self.target + '?ref=' + self.parent: {'sha': 'original-blob'},
            'contents/' + self.target + '?ref=' + self.head: {'sha': 'original-blob'}}

    def read(self, repo, path):
        return self.routes[path]

    def test_exact_revert(self):
        revision('owner/repo', 7, self.read)

    def test_concurrent_main_change(self):
        self.routes['git/ref/heads/main']['object']['sha'] = 'd'*40
        with self.assertRaises(ValueError):
            revision('owner/repo', 7, self.read)

    def test_unrelated_file(self):
        self.routes['commits/' + self.head]['files'].append({'filename': 'other'})
        with self.assertRaises(ValueError):
            revision('owner/repo', 7, self.read)

    def test_not_exact_inverse(self):
        self.routes['contents/' + self.target + '?ref=' + self.head]['sha'] = 'changed-blob'
        with self.assertRaises(ValueError):
            revision('owner/repo', 7, self.read)

    def test_fork_source_rejected(self):
        self.routes['pulls/7']['head']['repo']['full_name'] = 'fork/repo'
        with self.assertRaises(ValueError):
            revision('owner/repo', 7, self.read)
