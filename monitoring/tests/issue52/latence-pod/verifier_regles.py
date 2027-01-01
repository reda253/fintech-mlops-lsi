from pathlib import Path
import re
import sys
source = Path('monitoring/k8s/prometheus-rules.yaml')
if not source.is_file():
    sys.exit('ERREUR : lancez cette commande depuis la racine du projet.')
s = source.read_text(encoding='utf-8')
pieces = []
for name in ('HighGatewayResponseLatency', 'KubernetesPodCrashOrNotReady'):
    match = re.search(r'(?ms)^        - alert: ' + name + r'\s*\n(.*?)(?=^        - (?:alert|record):|^    #|^    - name:|\Z)', s)
    if not match:
        sys.exit('ERREUR : règle introuvable : ' + name)
    pieces.append('\n'.join('      ' + line[8:] for line in match.group(0).rstrip().splitlines()))
expected = 'groups:\n  - name: latence-pod-test\n    interval: 1m\n    rules:\n' + '\n'.join(pieces) + '\n'
if expected != (Path(__file__).resolve().parent / 'regles.yaml').read_text(encoding='utf-8'):
    sys.exit('DIFFÉRENCE : les règles du projet diffèrent. Ne lancez pas encore le test.')
print('OK : les deux règles correspondent au fichier du projet.')
