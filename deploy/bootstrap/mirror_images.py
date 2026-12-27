"""Main-only owner-triggered mirror guards; registry checks never push or mutate."""
import argparse
import base64
import json
import os
from pathlib import Path
import re
from urllib.error import HTTPError
from urllib.parse import quote, urlencode
from urllib.request import HTTPRedirectHandler, Request, build_opener

REPOSITORY = 'reda253/fintech-mlops-lsi'
COMPONENTS = ('argocd', 'redis', 'dex', 'sealed-secrets')
ACCEPT = 'application/vnd.oci.image.index.v1+json, application/vnd.docker.distribution.manifest.v2+json'

class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        raise ValueError('Unexpected authenticated redirect')

def identity(env):
    if (env.get('GITHUB_EVENT_NAME') != 'workflow_dispatch' or env.get('GITHUB_REPOSITORY') != REPOSITORY
            or env.get('GITHUB_REF') != 'refs/heads/main' or env.get('GITHUB_ACTOR') != 'reda253'
            or env.get('GITHUB_TRIGGERING_ACTOR', env.get('GITHUB_ACTOR')) != 'reda253'
            or env.get('CONFIRM_PUBLISH') != 'true'
            or not re.fullmatch('[a-f0-9]{40}', env.get('GITHUB_SHA', ''))):
        raise ValueError('Confirmed manual publication by Reda from this repository main only')
    return 'mirror-'+env['GITHUB_SHA']

def read(request, opener):
    with opener.open(request, timeout=30) as response:
        return json.load(response)

def main_current(env, opener):
    identity(env)
    request = Request('https://api.github.com/repos/'+REPOSITORY+'/git/ref/heads/main',
                      headers={'Authorization':'Bearer '+env['GH_TOKEN'], 'Accept':'application/vnd.github+json'})
    if read(request, opener)['object']['sha'] != env['GITHUB_SHA']:
        raise ValueError('Main advanced: owner must review a new run')

def public(component, credential, opener):
    if component not in COMPONENTS:
        raise ValueError('Unreviewed controller')
    name = quote(REPOSITORY.split('/',1)[1]+'/controllers/'+component,safe='')
    request = Request('https://api.github.com/users/reda253/packages/container/'+name,
                      headers={'Authorization':'Bearer '+credential,'Accept':'application/vnd.github+json'})
    try:
        if read(request, opener).get('visibility') != 'public':
            raise ValueError('Approved package must already be public; no automatic visibility change')
    except HTTPError as error:
        raise ValueError('Public package must be bootstrapped/reviewed before push, HTTP'+str(error.code)) from None

def absent(component, tag, actor, credential, opener):
    repository=REPOSITORY+'/controllers/'+component
    basic=base64.b64encode((actor+':'+credential).encode()).decode()
    scope=urlencode({'service':'ghcr.io','scope':'repository:'+repository+':pull,push'})
    request=Request('https://ghcr.io/token?'+scope,headers={'Authorization':'Basic '+basic})
    token=read(request,opener)['token']
    request=Request('https://ghcr.io/v2/'+repository+'/manifests/'+tag,
                    headers={'Authorization':'Bearer '+token,'Accept':ACCEPT})
    try:
        with opener.open(request,timeout=30):
            raise ValueError('Controller tag exists; duplicate/overwrite refused')
    except HTTPError as error:
        if error.code != 404:
            raise ValueError('Tag preflight failed, HTTP'+str(error.code)) from None

def redistribution_ready():
    policy = json.loads((Path(__file__).resolve().parents[2] /
                         'deploy/images/gitops-controllers/redistribution.json').read_text())
    expected = {'validation/postsync', *("controllers/" + c for c in COMPONENTS)}
    if (set(policy.get('packages', [])) != expected
            or policy.get('status') != 'reviewed-ready'
            or not re.fullmatch('[a-f0-9]{40}', policy.get('reviewed_commit') or '')
            or not policy.get('corresponding_source_url', '').startswith('https://')
            or not re.fullmatch('[a-f0-9]{64}', policy.get('corresponding_source_sha256', ''))):
        raise ValueError('Redistribution blocked: reviewed notices/corresponding-source receipt required')


def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('mode',choices=['guard','preflight','public'])
    p.add_argument('--component',choices=COMPONENTS)
    a=p.parse_args();env=os.environ;tag=identity(env);opener=build_opener(NoRedirect())
    redistribution_ready()
    main_current(env,opener)
    if a.mode=='preflight':
        for component in COMPONENTS:
            public(component,env['GH_TOKEN'],opener)
            absent(component,tag,env['GITHUB_ACTOR'],env['GH_TOKEN'],opener)
    elif a.mode=='public':
        if not a.component:p.error('component required')
        public(a.component,env['GH_TOKEN'],opener)
    print('Mirror '+a.mode+' verified; no registry write by this guard')

if __name__=='__main__':main()
