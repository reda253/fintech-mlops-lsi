import { useEffect, useRef, useState, type FormEvent } from 'react';
import { config } from '@/lib/config';
import { Badge } from '@/components/ui/Badge';
import { IconButton } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useAuth } from '@/features/auth/AuthContext';
import styles from './AssistantPanel.module.css';
import { CopilotResponse, type CopilotSource } from './CopilotResponse';

const SUGGESTIONS = ['Résume la semaine', 'Quelles catégories sont à risque ?', 'Compare avec la semaine précédente'];

function isGreeting(value: string) {
  return /^(bonjour|bonsoir|salut|coucou|hello|hi)[\s!?.,]*$/iu.test(value.trim());
}

function isRoleQuestion(value: string) {
  const normalized = value.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase()
    .replace(/[’'-]/g, ' ').replace(/[?!.,;:]+/g, ' ').replace(/\s+/g, ' ').trim();
  return /^(que (?:fais|fait) tu|qu est ce que tu (?:fais|fait)|que tu (?:fais|fait)|tu (?:fais|fait) quoi|qui es tu|c est quoi ton role|quel est ton role|a quoi (?:sers|sert) tu|a quoi tu (?:sers|sert))$/.test(normalized);
}

/**
 * Panneau « Assistant IA » — interface SIMULÉE (maquette 02/03).
 * Point d'extension : remplacer `SIMULATED_REPLY` par un appel à un backend IA sécurisé
 * (contexte = route + entité consultée). L'assistant explique des données ; il ne décide jamais
 * d'approuver ou de bloquer une transaction.
 */
function DemoAssistantPanel({ onClose }: { onClose: () => void }) {
  const { user } = useAuth();
  const isAdmin = user?.role === 'ADMIN';

  return (
    <aside className={styles.panel} aria-label="Assistant IA">
      <header className={styles.head}>
        <Icon name="sparkle" size={18} className={styles.spark} />
        <h2 className={styles.title}>Assistant IA</h2>
        <Badge>Facultatif</Badge>
        <IconButton icon="close" label="Fermer l’assistant" className={styles.close} onClick={onClose} />
      </header>

      <p className={styles.context}>
        Contexte : <strong>{isAdmin ? 'Dashboard global' : 'Dashboard risques'}</strong>
      </p>

      <div className={styles.thread}>
        <p className={styles.user}>
          {isAdmin ? 'Pourquoi le taux de blocage a-t-il varié ?' : 'Quelles revues traiter en premier ?'}
        </p>
        <div className={styles.bot}>
          <p>
            {isAdmin
              ? 'Le taux de blocage reste autour de 1,8 % sur 7 jours, avec un maximum de 2,3 % mercredi. Les catégories shopping_net et misc_net concentrent la part à risque la nuit.'
              : 'Réponse illustrative : le service IA réel n’est pas encore connecté. Il s’appuiera sur les données de la file de revue.'}
          </p>
          <p className={styles.note}>Réponse simulée · questions prédéfinies</p>
        </div>
      </div>

      <p className={styles.sugTitle}>Questions suggérées</p>
      <ul className={styles.chips}>
        {SUGGESTIONS.map((s) => (
          <li key={s}>
            <button type="button" className={styles.chip}>
              {s}
            </button>
          </li>
        ))}
      </ul>

      <p className={styles.disclaimer}>L’assistant explique les données ; il ne modifie rien.</p>

      <div className={styles.footer}>
        <div className={styles.ask}>
          <input className={styles.askInput} placeholder="Posez une question…" aria-label="Poser une question" />
          <button type="button" className={styles.send} aria-label="Envoyer" disabled>
            <Icon name="send" size={16} />
          </button>
        </div>
        <p className={styles.zone}>Zone d’intégration · service IA à connecter</p>
      </div>
    </aside>
  );
}


type ConversationEntry =
  | { kind: 'user'; text: string }
  | { kind: 'greeting'; text: string }
  | { kind: 'local'; text: string }
  | { kind: 'answer'; text: string; sources: CopilotSource[] };

function RealAssistantPanel({ onClose }: { onClose: () => void }) {
  const [message, setMessage] = useState('');
  const [entries, setEntries] = useState<ConversationEntry[]>([]);
  const [error, setError] = useState('');
  const [pending, setPending] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const bottom = useRef<HTMLDivElement | null>(null);
  useEffect(() => () => { const request = controller.current; controller.current = null; request?.abort(); }, []);
  useEffect(() => { bottom.current?.scrollIntoView?.({ block: 'nearest' }); }, [entries, pending, error]);
  async function send(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const question = message.trim();
    if (!question || pending) return;
    setMessage(''); setError('');
    setEntries(previous => [...previous, { kind: 'user', text: question }]);
    if (isGreeting(question)) {
      setEntries(previous => [...previous, { kind: 'greeting', text: 'Bonjour ! Comment puis-je vous aider à comprendre les documents du projet FinTech ?' }]);
      return;
    }
    if (isRoleQuestion(question)) {
      setEntries(previous => [...previous, { kind: 'local', text: 'Je suis le Copilot FinTech. Je peux vous aider à comprendre les documents du projet, ses services et le fonctionnement de la gestion du risque. Je ne consulte pas automatiquement les transactions en direct et mes réponses doivent être vérifiées.' }]);
      return;
    }
    setPending(true);
    const request = new AbortController(); controller.current = request;
    const timeout = window.setTimeout(() => request.abort(), 120000);
    try {
      const response = await fetch('/copilot/chat/rag', {
        method: 'POST', headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
        body: JSON.stringify({ message: question }), credentials: 'omit', signal: request.signal,
      });
      if (!response.ok || !response.headers.get('content-type')?.toLowerCase().includes('application/json')) throw new Error('Unavailable');
      const result: unknown = await response.json();
      if (!result || typeof result !== 'object' || typeof (result as {answer?:unknown}).answer !== 'string') throw new Error('Invalid response');
      const data = result as {answer:string;sources?:unknown};
      const sources = Array.isArray(data.sources) ? data.sources.filter((source):source is CopilotSource => !!source && typeof source === 'object').slice(0,10) : [];
      if (controller.current === request) setEntries(previous => [...previous, { kind: 'answer', text: data.answer, sources }]);
    } catch {
      if (controller.current === request) setError(request.signal.aborted ? 'La demande a expiré ou a été interrompue. Vous pouvez renvoyer votre question.' : 'Copilot est indisponible ou sa réponse est invalide. Vérifiez le service local, puis renvoyez votre question.');
    } finally { window.clearTimeout(timeout); if (controller.current === request) { controller.current = null; setPending(false); } }
  }
  return <aside className={styles.panel} aria-label="Assistant IA">
    <header className={styles.head}><Icon name="sparkle" size={18} className={styles.spark}/><h2 className={styles.title}>Copilot FinTech</h2>
      <IconButton icon="close" label="Fermer l’assistant" className={styles.close} onClick={onClose}/></header>
    <p className={styles.context}>Questions sur les documents accessibles au Copilot local.</p>
    <p className={styles.disclaimer}>Ne saisis pas de données confidentielles. Les réponses peuvent être inexactes et ne prennent aucune décision bancaire.</p>
    <div className={`${styles.thread} ${styles.conversation}`} aria-live="polite" aria-label="Conversation">
      {entries.map((entry,index) => entry.kind === 'user'
        ? <p className={styles.user} key={index}>{entry.text}</p>
        : entry.kind === 'greeting' || entry.kind === 'local'
          ? <div className={styles.bot} key={index}><p>{entry.text}</p><p className={styles.note}>{entry.kind === 'greeting' ? 'Message d’accueil local' : 'Présentation locale'} · aucune recherche documentaire</p></div>
          : <CopilotResponse key={index} answer={entry.text} sources={entry.sources} />)}
      {pending && <p role="status">Copilot prépare sa réponse…</p>}
      {error && <p role="alert">{error}</p>}
      <div ref={bottom} />
    </div>
    <form className={styles.footer} onSubmit={event=>void send(event)}><div className={styles.ask}>
      <input className={styles.askInput} placeholder="Posez une question…" aria-label="Poser une question" value={message} onChange={event=>setMessage(event.target.value)} maxLength={2000} disabled={pending}/>
      <button type="submit" className={styles.send} aria-label="Envoyer" disabled={pending || !message.trim()}><Icon name="send" size={16}/></button></div>
      <p className={styles.zone}>Historique affiché dans ce panneau seulement · chaque question est envoyée séparément.</p></form>
  </aside>;
}
export function AssistantPanel({ onClose }: { onClose: () => void }) {
  if (!config.useMocks) return <RealAssistantPanel onClose={onClose} />;
  return <DemoAssistantPanel onClose={onClose} />;
}
