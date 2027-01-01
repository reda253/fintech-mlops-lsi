"""Tests des règles copiées avec comparaison préalable. Exécution depuis la racine."""
from pathlib import Path
import argparse
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[3]
HERE = Path(__file__).resolve().parent
TESTS = ('service-unavailable', 'service-blackbox', 'gateway-errors', 'revue-ml',
         'latence-pod', 'cpu-alert', 'hpa', 'circuit', 'outbox', 'rabbitmq',
         'couverture', 'ml-pods', 'latence-ml', 'argocd', 'noeud', 'volume')

def run(command, cwd):
    print('> ' + ' '.join(str(x) for x in command), flush=True)
    return subprocess.run(command, cwd=cwd, check=False).returncode

def main():
    parser = argparse.ArgumentParser(description='Tests promtool hors ligne des règles du projet')
    parser.add_argument('--promtool', help='Chemin vers un binaire promtool 3.5.0 local (sinon Docker)')
    args = parser.parse_args()
    if not (ROOT / 'monitoring/k8s/prometheus-rules.yaml').is_file():
        sys.exit('ERREUR : fichier du projet introuvable.')
    for name in TESTS:
        directory = HERE / name
        verifier = directory / ('verifier_regles.py' if name == 'latence-pod' else 'verifier_regle.py')
        print('\n=== ' + name + ' ===', flush=True)
        try:
            if run([sys.executable, str(verifier)], ROOT):
                sys.exit('ARRET : règle différente ou vérification impossible.')
            testfile = 'test-blackbox.yaml' if name == 'service-blackbox' else 'test.yaml'
            if args.promtool:
                cmd = [str(Path(args.promtool).resolve()), 'test', 'rules', str(directory / testfile)]
            else:
                cmd = ['docker', 'run', '--rm', '--network', 'none', '-v', f'{directory}:/work:ro',
                       '-w', '/work', '--entrypoint', 'promtool', 'prom/prometheus:v3.5.0', 'test', 'rules', testfile]
            if run(cmd, ROOT):
                sys.exit('ECHEC : ' + name)
        except OSError as exc:
            sys.exit('ERREUR de lancement : ' + str(exc))
    print('\nSUCCES : 16 fichiers de scénarios validés. Les séries sont fictives.')

if __name__ == '__main__':
    main()
