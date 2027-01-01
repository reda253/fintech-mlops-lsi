#!/usr/bin/env bash
set -euo pipefail
export KUBECONFIG="$RUNNER_TEMP/controller-ui-kubeconfig"
kind create cluster --name controller-ui-ci --kubeconfig "$KUBECONFIG" --image kindest/node:v1.37.0@sha256:a1ed56cfb0e7b93589bdf97c8cd566405a265939e3620fc4f5de89adff580ae5 --wait 120s
kind load docker-image argocd-validation:local --name controller-ui-ci
curl -fsSL https://raw.githubusercontent.com/argoproj/argo-cd/3d73af9026d331c8f939192cf76d7114dd39d8b7/manifests/install.yaml -o "$RUNNER_TEMP/argocd-install.yaml"
echo "5c6cc5d6f5ceb096106c593680ef0b99c49e70a0186bc8cd6f8c8ea868025d5e  $RUNNER_TEMP/argocd-install.yaml" | sha256sum -c -
kubectl --context kind-controller-ui-ci create namespace argocd
kubectl --context kind-controller-ui-ci -n argocd apply --server-side -f "$RUNNER_TEMP/argocd-install.yaml" > controller-evidence/ui-install.log
kubectl --context kind-controller-ui-ci -n argocd patch deployment argocd-server --type strategic -p '{"spec":{"template":{"spec":{"containers":[{"name":"argocd-server","image":"argocd-validation:local","imagePullPolicy":"IfNotPresent"}]}}}}'
kubectl --context kind-controller-ui-ci -n argocd rollout status deployment/argocd-server --timeout=300s
kubectl --context kind-controller-ui-ci -n argocd port-forward service/argocd-server 18080:443 > controller-evidence/ui-portforward.log 2>&1 &
forward_pid=$!
trap 'kill "$forward_pid" 2>/dev/null || true' EXIT
for attempt in $(seq 1 30); do
  if curl -ksSf https://127.0.0.1:18080/ -o "$RUNNER_TEMP/ui-index.html"; then break; fi
  sleep 2
done
python3 - "$RUNNER_TEMP/ui-index.html" <<'PY'
from html.parser import HTMLParser
from pathlib import Path
import ssl,sys,urllib.parse,urllib.request
class Assets(HTMLParser):
    def __init__(self):
        super().__init__()
        self.urls=[]
    def handle_starttag(self,tag,attrs):
        attrs=dict(attrs)
        if tag == 'script' and attrs.get('src'): self.urls.append(attrs['src'])
        if tag == 'link' and attrs.get('rel') == 'stylesheet' and attrs.get('href'): self.urls.append(attrs['href'])
html=Path(sys.argv[1]).read_text()
assert '<html' in html.lower(), 'UI HTML missing'
parser=Assets();parser.feed(html)
urls=[x for x in parser.urls if x.endswith(('.js','.css'))]
assert urls, 'UI references no JS/CSS assets'
context=ssl._create_unverified_context()
for url in urls:
    target=urllib.parse.urljoin('https://127.0.0.1:18080/',url)
    with urllib.request.urlopen(target,context=context,timeout=20) as response:
        data=response.read()
        path=urllib.parse.urlsplit(target).path
        assert response.status==200, f'{path}: HTTP {response.status}'
        if any(Path(path).name.startswith(prefix) for prefix in ('main.', 'runtime.', 'vendors.')):
            assert data, f'{path}: required asset is empty'
        print('UI asset OK',path,len(data))
PY
echo 'Argo UI HTML and referenced local JS/CSS assets returned HTTP 200.' | tee controller-evidence/ui-result.txt
