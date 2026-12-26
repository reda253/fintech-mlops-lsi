import styles from './AssistantPanel.module.css';

export type CopilotSource = { reference?: unknown; document?: unknown; score?: unknown };

// Affichage limité au gras et au code en ligne : React échappe le texte, sans HTML injecté.
function inlineText(text: string) {
  return text.split(/(\*\*[^*\n]+\*\*|`[^`\n]+`)/g).map((part, index) => {
    if (part.startsWith('**') && part.endsWith('**')) return <strong key={index}>{part.slice(2, -2)}</strong>;
    if (part.startsWith('`') && part.endsWith('`')) return <code key={index}>{part.slice(1, -1)}</code>;
    return part;
  });
}

export function CopilotResponse({ answer, sources }: { answer: string; sources: CopilotSource[] }) {
  return <div className={styles.bot}>
    <div className={styles.responseText}>{answer.split('\n').map((line, index) => <div key={index}>{line ? inlineText(line) : '\u00a0'}</div>)}</div>
    <p className={styles.note}>{sources.length ? 'Sources retournées par le service :' : 'Aucune source retournée par le service.'}</p>
    {sources.length > 0 && <ul className={styles.sources}>{sources.map((source, index) => {
      const reference = typeof source.reference === 'string' ? source.reference.trim().slice(0, 240) : '';
      const document = typeof source.document === 'string' ? source.document.trim().slice(0, 240) : '';
      return <li key={index}>{reference || 'Source sans référence'}{document && document !== reference && <span> · {document}</span>}</li>;
    })}</ul>}
  </div>;
}
