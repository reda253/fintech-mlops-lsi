"""Read-only publication guards for the frozen PostSync image; never pushes."""
import argparse
import base64
import json
import os
from pathlib import Path
import re
import subprocess
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import Request, build_opener

from mirror_images import ACCEPT, NoRedirect, REPOSITORY, identity, main_current, read
from postsync_image import identity as source_identity

PACKAGE = REPOSITORY + '/validation/postsync'


def publication_identity(env):
    identity(env)  # Same main-only, explicit Reda confirmation and rerun-actor guard.
    return 'ghcr.io/' + PACKAGE + ':postsync-' + env['GITHUB_SHA']


def private(credential, opener, allow_absent):
    name = quote(PACKAGE.split('/', 1)[1], safe='')
    request = Request('https://api.github.com/users/reda253/packages/container/' + name,
                      headers={'Authorization': 'Bearer ' + credential,
                               'Accept': 'application/vnd.github+json'})
    try:
        if read(request, opener).get('visibility') != 'private':
            raise ValueError('PostSync package must remain private')
    except HTTPError as error:
        if error.code != 404 or not allow_absent:
            raise ValueError('Package visibility unverified, HTTP' + str(error.code)) from None


def absent(tag, actor, credential, opener):
    basic = base64.b64encode((actor + ':' + credential).encode()).decode()
    scope = urlencode({'service': 'ghcr.io', 'scope': 'repository:' + PACKAGE + ':pull,push'})
    token = read(Request('https://ghcr.io/token?' + scope,
                         headers={'Authorization': 'Basic ' + basic}), opener)['token']
    request = Request('https://ghcr.io/v2/' + PACKAGE + '/manifests/' + tag,
                      headers={'Authorization': 'Bearer ' + token, 'Accept': ACCEPT})
    try:
        with opener.open(request, timeout=30):
            raise ValueError('Commit tag exists; overwrite/duplicate refused')
    except HTTPError as error:
        if error.code != 404:
            raise ValueError('Registry preflight failed, HTTP' + str(error.code)) from None


def verify_receipt(receipt, image_id):
    expected = source_identity()
    if any(receipt.get(key) != value for key, value in expected.items()):
        raise ValueError('Scanned artifact source identity does not match checkout')
    if (not re.fullmatch(r'sha256:[a-f0-9]{64}', image_id)
            or receipt.get('local_image_id') != image_id):
        raise ValueError('Loaded/pulled image differs from tested image')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('mode', choices=['guard', 'preflight', 'private', 'artifact'])
    parser.add_argument('--receipt', type=Path)
    parser.add_argument('--image')
    args = parser.parse_args()
    if args.mode == 'artifact':
        if not args.receipt or not args.image:
            parser.error('Receipt and image required')
        image_id = subprocess.check_output(
            ['docker', 'image', 'inspect', args.image, '--format', '{{.Id}}'], text=True).strip()
        verify_receipt(json.loads(args.receipt.read_text()), image_id)
    else:
        env = os.environ
        image = publication_identity(env)
        opener = build_opener(NoRedirect())
        main_current(env, opener)
        if args.mode == 'preflight':
            private(env['GH_TOKEN'], opener, allow_absent=True)
            absent(image.rsplit(':', 1)[1], env['GITHUB_ACTOR'], env['GH_TOKEN'], opener)
        elif args.mode == 'private':
            private(env['GH_TOKEN'], opener, allow_absent=False)
    print('PostSync ' + args.mode + ' verified; no registry writes by this guard')


if __name__ == '__main__':
    main()
