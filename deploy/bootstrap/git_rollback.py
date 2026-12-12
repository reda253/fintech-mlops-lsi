"""Prepare a reviewed rollback PR; never push to main or merge automatically."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import tempfile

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
    parser.add_argument('--repository', help='owner/repository for the protected GitHub PR')
    parser.add_argument('--sandbox', action='store_true', help='local bare remote only; no GitHub calls')
    args = parser.parse_args()
    if args.execute:
        print(prepare(args.commit, args.repository, args.sandbox))
    else:
        validate(args.commit)
        print('Eligible promotion; no changes made')


def current(commit):
    if git('ls-remote', 'origin', 'refs/heads/main').split()[0] != commit:
        raise ValueError('Concurrent update: main changed; manual reassessment required')


def gh(*args):
    return subprocess.check_output(['gh', *args], text=True).strip()


def prepare(commit, repository=None, sandbox=False):
    validate(commit)
    branch = 'rollback/deployment-' + commit
    if sandbox:
        remote = Path(git('remote', 'get-url', 'origin'))
        if not remote.is_absolute() or not remote.is_dir():
            raise ValueError('Sandbox requires an absolute local bare remote')
        if git('--git-dir', str(remote), 'rev-parse', '--is-bare-repository') != 'true':
            raise ValueError('Sandbox requires a bare remote')
    elif not repository or not re.fullmatch(r'[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+', repository):
        raise ValueError('Explicit GitHub repository required')
    current(commit)
    prs = [] if sandbox else json.loads(gh('pr', 'list', '--repo', repository, '--head', branch,
                                          '--base', 'main', '--state', 'all', '--json', 'state,url'))
    if prs:
        if len(prs) != 1 or prs[0]['state'] != 'OPEN':
            raise ValueError('Rollback already handled; do not reopen or loop')
    existing = git('ls-remote', 'origin', 'refs/heads/' + branch)
    if existing:
        git('fetch', 'origin', 'refs/heads/' + branch)
        ref = git('rev-parse', 'FETCH_HEAD')
        if (git('rev-list', '--parents', '-n', '1', ref).split() != [ref, commit]
                or git('diff-tree', '--no-commit-id', '--name-only', '-r', ref).splitlines() != [TARGET]
                or git('rev-parse', ref + ':' + TARGET) != git('rev-parse', commit + '^:' + TARGET)
                or git('log', '-1', '--format=%s', ref) != 'revert: failed deployment ' + commit):
            raise ValueError('Existing rollback branch is not the exact eligible revert')
    else:
        if prs:
            raise ValueError('Open rollback PR has no verified remote branch')
        git('switch', '-c', branch)
        subprocess.run(['git', 'revert', '--no-commit', commit], check=True)
        subprocess.run(['git', 'commit', '-m', 'revert: failed deployment ' + commit], check=True)
        current(commit)
        # New branch only: an ordinary push rejects conflicting concurrent writes.
        subprocess.run(['git', 'push', 'origin', 'HEAD:refs/heads/' + branch], check=True)
    current(commit)
    if prs:
        return prs[0]['url']
    if sandbox:
        return branch
    body = ('Reverts only failed deployment `' + commit + '`. Main has not been changed.\n\n'
            'Required environment approval, CODEOWNER review, CI and the strict rollback revision guard '
            'must pass before a maintainer marks this draft ready and merges it. '
            'Argo CD reconciles only after that reviewed merge. No automatic merge or bypass.\n')
    with tempfile.TemporaryDirectory() as directory:
        file = Path(directory) / 'body.md'
        file.write_text(body, encoding='utf-8')
        url = gh('pr', 'create', '--repo', repository, '--base', 'main', '--head', branch, '--draft',
                 '--title', 'revert: failed deployment ' + commit, '--body-file', str(file))
    current(commit)
    return url


if __name__ == '__main__':
    main()
