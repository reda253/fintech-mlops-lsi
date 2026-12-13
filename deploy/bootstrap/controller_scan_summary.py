"""Export allowlisted scan evidence; never upload raw secret matches or image env."""
import argparse
import json
from pathlib import Path


def summary(report):
    return {'created_at': report.get('CreatedAt'),
            'image_config_id': report.get('Metadata', {}).get('ImageID'),
            'vulnerabilities': [{'id': v.get('VulnerabilityID'), 'severity': v.get('Severity'),
                                 'package': v.get('PkgName'), 'installed': v.get('InstalledVersion'),
                                 'fixed': v.get('FixedVersion')}
                                for result in report.get('Results', [])
                                for v in result.get('Vulnerabilities') or []],
            'secret_findings': sum(len(result.get('Secrets') or []) for result in report.get('Results', []))}


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--input', required=True, type=Path)
    parser.add_argument('--output', required=True, type=Path)
    args = parser.parse_args()
    with args.output.open('x', encoding='utf-8') as stream:
        json.dump(summary(json.loads(args.input.read_text())), stream, indent=2)
