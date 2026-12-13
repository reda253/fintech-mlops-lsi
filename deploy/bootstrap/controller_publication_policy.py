"""Fail closed before scheduling controller publication; never configure GitHub."""
import os
import re

from rollback_policy import api

REPOSITORY = 'reda253/fintech-mlops-lsi'
ENVIRONMENT = 'controller-publication'


def check(repository, ref, sha, enabled, confirmed, read=api):
    if (repository != REPOSITORY or ref != 'refs/heads/main'
            or not re.fullmatch(r'[0-9a-f]{40}', sha)
            or enabled != 'true' or confirmed != 'true'):
        raise ValueError('Reviewed main, explicit confirmation and owner activation required')
    environment = read(repository, 'environments/' + ENVIRONMENT)
    reviewers = [r for r in environment.get('protection_rules', [])
                 if r.get('type') == 'required_reviewers']
    policy = environment.get('deployment_branch_policy') or {}
    # GitHub requires only ONE of the configured reviewers. Require Reda alone.
    if (len(reviewers) != 1 or reviewers[0].get('prevent_self_review') is not True
            or [(r.get('type'), r.get('reviewer', {}).get('login'))
                for r in reviewers[0].get('reviewers', [])] != [('User', 'reda253')]
            or environment.get('can_admins_bypass') is not False
            or policy.get('custom_branch_policies') is not True
            or policy.get('protected_branches') is not False):
        raise ValueError('Reda-only approval, no self-review/bypass and main-only policy required')
    branches = read(repository, 'environments/' + ENVIRONMENT + '/deployment-branch-policies')
    if [(r['name'], r.get('type')) for r in branches['branch_policies']] != [('main', 'branch')]:
        raise ValueError('Only the main branch may publish controllers')
    if read(repository, 'git/ref/heads/main')['object']['sha'] != sha:
        raise ValueError('Main advanced: review a new publication run')


if __name__ == '__main__':
    check(os.environ['GITHUB_REPOSITORY'], os.environ['GITHUB_REF'], os.environ['GITHUB_SHA'],
          os.environ.get('PUBLICATION_ENABLED'), os.environ.get('CONFIRM_PUBLISH'))
    print('Owner publication policy verified; no settings or registry modified')
