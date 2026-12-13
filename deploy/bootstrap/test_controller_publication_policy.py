from copy import deepcopy
import unittest

from controller_publication_policy import check, REPOSITORY


class PublicationPolicyTests(unittest.TestCase):
    def setUp(self):
        self.sha = 'a' * 40
        self.environment = {
            'protection_rules': [{'type': 'required_reviewers', 'prevent_self_review': True,
                                  'reviewers': [{'type': 'User', 'reviewer': {'login': 'reda253'}}]}],
            'can_admins_bypass': False,
            'deployment_branch_policy': {'custom_branch_policies': True, 'protected_branches': False}}
        self.branches = [{'name': 'main', 'type': 'branch'}]

    def read(self, repository, path):
        self.assertEqual(repository, REPOSITORY)
        if path.endswith('/deployment-branch-policies'):
            return {'branch_policies': self.branches}
        if path == 'git/ref/heads/main':
            return {'object': {'sha': self.sha}}
        return self.environment

    def verify(self, **kwargs):
        args = dict(repository=REPOSITORY, ref='refs/heads/main', sha='a'*40,
                    enabled='true', confirmed='true', read=self.read)
        check(**dict(args, **kwargs))

    def test_owner_protection_passes(self):
        self.verify()

    def test_disabled_unconfirmed_and_other_refs_are_rejected(self):
        for changes in ({'enabled': ''}, {'confirmed': 'false'}, {'ref': 'refs/heads/p4'},
                        {'repository': 'other/repo'}, {'sha': 'main'}):
            with self.assertRaises(ValueError):
                self.verify(**changes)

    def test_missing_environment_is_not_created(self):
        def missing(*args):
            raise FileNotFoundError('404')
        with self.assertRaises(FileNotFoundError):
            self.verify(read=missing)

    def test_no_bypass_or_self_review(self):
        original = deepcopy(self.environment)
        for name in ('can_admins_bypass', 'prevent_self_review'):
            self.environment = deepcopy(original)
            if name == 'can_admins_bypass':
                self.environment[name] = True
            else:
                self.environment['protection_rules'][0][name] = False
            with self.assertRaises(ValueError):
                self.verify()

    def test_other_reviewers_cannot_substitute_for_reda(self):
        reviewers = self.environment['protection_rules'][0]['reviewers']
        reviewers.append({'type': 'User', 'reviewer': {'login': 'someone'}})
        with self.assertRaises(ValueError):
            self.verify()

    def test_wrong_branch_or_advanced_main(self):
        self.branches.append({'name': '*', 'type': 'tag'})
        with self.assertRaises(ValueError):
            self.verify()
        self.branches.pop()
        self.sha = 'b'*40
        with self.assertRaises(ValueError):
            self.verify()


if __name__ == '__main__':
    unittest.main()
