"""Revert only the current, single-file promotion commit; never force push."""
import argparse
import re
import subprocess

TARGET = 'deploy/overlays/team-release/kustomization.yaml'


def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()


def validate(commit):
    if not re.fullmatch(r'[0-9a-f]{40}', commit):
        raise ValueError('Full promotion SHA required')
    if git('rev-parse', 'HEAD') != commit or git('rev-parse', 'origin/main') != commit:
        raise ValueError('Stale failure: promotion is no longer main HEAD')
    if git('status', '--porcelain'):
        raise ValueError('Clean checkout required')
    if len(git('rev-list', '--parents', '-n', '1', commit).split()) != 2:
        raise ValueError('Single-parent promotion required')
    if git('diff-tree', '--no-commit-id', '--name-only', '-r', commit).splitlines() != [TARGET]:
        raise ValueError('Promotion must change only the approved manifest')
    if not git('log', '-1', '--format=%s', commit).startswith('deploy: promote '):
        raise ValueError('Not an eligible promotion; rollback commits cannot recurse')
    if 'Rollback-Compatibility: approved' not in git('log', '-1', '--format=%B', commit).splitlines():
        raise ValueError('Database and artifact rollback compatibility must be approved in the promotion')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--commit', required=True)
    parser.add_argument('--execute', action='store_true')
    args = parser.parse_args()
    validate(args.commit)
    if args.execute:
        subprocess.run(['git', 'revert', '--no-commit', args.commit], check=True)
        subprocess.run(['git', 'commit', '-m', 'revert: failed deployment ' + args.commit], check=True)
        # Normal push rejects a concurrent update; no retry against a newer promotion.
        subprocess.run(['git', 'push', 'origin', 'HEAD:main'], check=True)
    else:
        print('Eligible promotion; no changes made')


if __name__ == '__main__':
    main()
