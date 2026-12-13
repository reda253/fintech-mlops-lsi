"""Read-only GHCR preflight; HTTP404 alone permits a new unique controller tag."""
import base64
import json
import os
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener

from controller_publication_policy import REPOSITORY
from controller_release import COMPONENTS


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('Unexpected registry redirect')


def private_or_absent(component, credential, opener):
    package = quote(REPOSITORY.split('/', 1)[1] + '/controllers/' + component, safe='')
    request = Request('https://api.github.com/users/reda253/packages/container/' + package,
                      headers={'Authorization': 'Bearer ' + credential,
                               'Accept': 'application/vnd.github+json',
                               'X-GitHub-Api-Version': '2022-11-28'})
    try:
        with opener.open(request, timeout=30) as response:
            if json.load(response).get('visibility') != 'private':
                raise ValueError('Existing package must be private; do not change visibility here')
    except HTTPError as error:
        if error.code != 404:
            raise ValueError('Package visibility check failed, HTTP ' + str(error.code)) from None


def absent(repository, tag, actor, credential, opener):
    scope = urlencode({'service': 'ghcr.io', 'scope': 'repository:' + repository + ':pull,push'})
    basic = base64.b64encode((actor + ':' + credential).encode()).decode()
    request = Request('https://ghcr.io/token?' + scope, headers={'Authorization': 'Basic ' + basic})
    with opener.open(request, timeout=30) as response:
        token = json.load(response)['token']
    request = Request('https://ghcr.io/v2/' + repository + '/manifests/' + tag,
                      headers={'Authorization': 'Bearer ' + token,
                               'Accept': 'application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.v2+json'})
    try:
        with opener.open(request, timeout=30):
            raise ValueError('Tag already exists: refuse overwrite')
    except HTTPError as error:
        if error.code != 404:
            raise ValueError('Registry preflight failed, HTTP ' + str(error.code)) from None


if __name__ == '__main__':
    if os.environ['GITHUB_REPOSITORY'] != REPOSITORY:
        raise ValueError('Unexpected repository')
    tag = 'ci-' + '-'.join(os.environ[key] for key in ('GITHUB_SHA', 'GITHUB_RUN_ID', 'GITHUB_RUN_ATTEMPT'))
    for component in sorted(COMPONENTS):
        private_or_absent(component, os.environ['GH_TOKEN'], build_opener(NoRedirect()))
        absent(REPOSITORY + '/controllers/' + component, tag, os.environ['GITHUB_ACTOR'],
               os.environ['GH_TOKEN'], build_opener(NoRedirect()))
        print(component + ': authenticated HTTP404; no registry write performed')
