from pathlib import Path
import re
import sys

project_rule = Path('monitoring/k8s/prometheus-rules.yaml')
packaged_rule = Path(__file__).resolve().parent / 'regle.yaml'
if not project_rule.is_file():
    sys.exit('ERREUR : lancez la commande depuis la racine du projet.')
s = project_rule.read_text(encoding='utf-8')
match = re.search(r'(?ms)^        - alert: HighMlUncertaintyReviewRate\s*\n(.*?)(?=^        - (?:alert|record):|^    #|^    - name:|\Z)', s)
if not match:
    sys.exit('ERREUR : règle HighMlUncertaintyReviewRate introuvable dans le projet.')
raw = match.group(0).rstrip()
expected = 'groups:\n  - name: revue-ml-test\n    interval: 1m\n    rules:\n' + '\n'.join('      '+line[8:] for line in raw.splitlines()) + '\n'
if expected != packaged_rule.read_text(encoding='utf-8'):
    sys.exit('DIFFÉRENCE : la règle du projet ne correspond pas au test fourni. Ne lancez pas le test ; partagez ce message.')
print('OK : le contenu de la règle HighMlUncertaintyReviewRate correspond au fichier du projet.')
