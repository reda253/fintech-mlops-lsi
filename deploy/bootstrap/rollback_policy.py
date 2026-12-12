"""Fail closed before scheduling a protected rollback job or accepting its PR."""
import argparse
import json
import os
import re
from urllib.request import Request, urlopen

CONTEXT = 'Rollback PR revision guard'


def api(repository, path):
    request = Request('https://api.github.com/repos/' + repository + '/' + path,
                      headers={'Authorization': 'Bearer ' + os.environ['GH_TOKEN'],
                               'Accept': 'application/vnd.github+json',
                               'X-GitHub-Api-Version': '2022-11-28'})
    with urlopen(request, timeout=30) as response:
        return json.load(response)


def activation(repository, actor, enabled, allowed, read=api):
    if enabled != 'true' or actor not in [x.strip() for x in allowed.split(',') if x.strip()]:
        raise ValueError('Rollback is disabled or dispatch actor is not explicitly allowed')
    env = read(repository, 'environments/team-rollback')  # 404 is fatal, never create it here.
    rules = env.get('protection_rules', [])
    reviews = [r for r in rules if r.get('type') == 'required_reviewers']
    policy = env.get('deployment_branch_policy') or {}
    if (not reviews or not reviews[0].get('reviewers') or not reviews[0].get('prevent_self_review')
            or env.get('can_admins_bypass') is not False
            or policy.get('custom_branch_policies') is not True
            or policy.get('protected_branches') is not False):
        raise ValueError('Protected environment is incomplete')
    branches = read(repository, 'environments/team-rollback/deployment-branch-policies')['branch_policies']
    if [(b['name'], b.get('type')) for b in branches] != [('main', 'branch')]:
        raise ValueError('Environment must allow only the main workflow branch')
    protected = read(repository, 'rules/branches/main')
    checks = [r for r in protected if r.get('type') == 'required_status_checks']
    if not any(r.get('parameters', {}).get('strict_required_status_checks_policy') is True
               and CONTEXT in [c['context'] for c in r['parameters'].get('required_status_checks', [])]
               for r in checks):
        raise ValueError('Strict required rollback revision guard is not configured on main')
    prs = [r for r in protected if r.get('type') == 'pull_request']
    if not any(r.get('parameters', {}).get('required_approving_review_count', 0) >= 1
               and r['parameters'].get('require_code_owner_review') is True for r in prs):
        raise ValueError('Reviewed CODEOWNER PR protection is required')


def revision(repository, number, read=api):
    pr = read(repository, 'pulls/' + str(number))
    ref = pr['head']['ref']
    if not re.fullmatch(r'rollback/deployment-[0-9a-f]{40}', ref):
        raise ValueError('Invalid rollback branch')
    failed = ref.rsplit('-', 1)[1]
    if (pr['base']['ref'] != 'main' or pr['base']['sha'] != failed
            or pr['head']['repo']['full_name'] != repository
            or read(repository, 'git/ref/heads/main')['object']['sha'] != failed):
        raise ValueError('Stale rollback PR; main advanced or source repository differs')
    commit = read(repository, 'commits/' + pr['head']['sha'])
    original = read(repository, 'commits/' + failed)
    target = 'deploy/overlays/team-release/kustomization.yaml'
    if (len(commit['parents']) != 1 or commit['parents'][0]['sha'] != failed
            or [f['filename'] for f in commit['files']] != [target]
            or commit['commit']['message'].splitlines()[0] != 'revert: failed deployment ' + failed
            or len(original['parents']) != 1 or [f['filename'] for f in original['files']] != [target]
            or not original['commit']['message'].startswith('deploy: promote ')
            or 'Rollback-Compatibility: approved' not in original['commit']['message'].splitlines()):
        raise ValueError('Rollback must revert only the approved single-parent promotion')
    # Compare blob identity, not a truncated API patch or human title.
    previous = read(repository, 'contents/' + target + '?ref=' + original['parents'][0]['sha'])
    reverted = read(repository, 'contents/' + target + '?ref=' + pr['head']['sha'])
    if previous['sha'] != reverted['sha']:
        raise ValueError('Rollback manifest is not identical to the pre-promotion blob')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=['activation', 'revision'])
    parser.add_argument('--repository', required=True)
    parser.add_argument('--pr', type=int)
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', args.repository):
        raise ValueError('Invalid repository')
    if args.mode == 'activation':
        activation(args.repository, os.environ.get('DISPATCH_ACTOR', ''),
                   os.environ.get('ROLLBACK_ENABLED', ''), os.environ.get('ALLOWED_ACTORS', ''))
    elif args.pr and args.pr > 0:
        revision(args.repository, args.pr)
    else:
        raise ValueError('PR number required')
    print('Rollback policy verified: ' + args.mode)


if __name__ == '__main__':
    main()
