import { useCallback, useEffect, useState } from 'react';
import { apiRequest } from '@/api/client';
import { ApiError } from '@/api/errors';
import styles from './SmartReviewPage.module.css';

type Review = {
  id: string; transactionId: string; status: 'OUVERTE' | 'TRAITEE'; version: number; openedAt: string;
  assessment: { reason: string; fraudProbability: number | null; predictionSet: number[] | null; uncertainty: number | null };
  transaction: { transNum: string; amount: number; category: string } | null;
  finalDecision: string | null;
};
type ReviewPage = { content: Review[]; page: { totalElements: number; totalPages: number } };
function isPage(value: unknown): value is ReviewPage {
  if (!value || typeof value !== 'object') return false;
  const page = value as ReviewPage;
  return Array.isArray(page.content) && typeof page.page?.totalElements === 'number' &&
    typeof page.page?.totalPages === 'number' && page.content.every((row) =>
      typeof row.id === 'string' && typeof row.transactionId === 'string' &&
      typeof row.version === 'number' && typeof row.openedAt === 'string' &&
      (row.status === 'OUVERTE' || row.status === 'TRAITEE') && !!row.assessment);
}
export function RealSmartReviewPage() {
  const [status, setStatus] = useState<'OUVERTE' | 'TRAITEE'>('OUVERTE');
  const [page, setPage] = useState(0);
  const [data, setData] = useState<ReviewPage | null>(null);
  const [selected, setSelected] = useState<Review | null>(null);
  const [comment, setComment] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [revision, setRevision] = useState(0);
  const reload = useCallback(() => setRevision((n) => n + 1), []);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(''); setData(null); setSelected(null);
    apiRequest<unknown>('/risk/reviews', { query: { status, page, size: 20, sort: 'openedAt,asc' } })
      .then((result) => { if (!isPage(result)) throw new Error('Réponse invalide'); if (active) setData(result); })
      .catch(() => { if (active) setError('Impossible de charger les revues. Aucune donnée simulée n’est affichée.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [status, page, revision]);
  const decide = async (decision: 'APPROUVER' | 'BLOQUER') => {
    if (!selected || selected.status !== 'OUVERTE' || busy) return;
    if (!window.confirm(`Confirmer la décision ${decision} pour cette revue ?`)) return;
    setBusy(true); setError(''); setNotice('');
    try {
      await apiRequest(`/risk/reviews/${encodeURIComponent(selected.id)}/decision`, {
        method: 'POST', body: { decision, comment, version: selected.version },
      });
      setSelected(null); setComment(''); setNotice('Décision enregistrée par le service Risk.'); reload();
    } catch (err) {
      setSelected(null); setComment('');
      setError(err instanceof ApiError && err.status === 409
        ? 'Cette revue a changé ou a déjà été traitée. Actualisez la liste avant de continuer.'
        : 'Décision non confirmée. Actualisez la liste et vérifiez son état avant toute nouvelle tentative.');
    } finally { setBusy(false); }
  };
  return <main className={styles.page}>
    <header className={styles.header}><div><h1 className={styles.title}>Smart Review</h1>
      <p className={styles.subtitle}>Revues du service Risk · plus anciennes d’abord</p></div><span className={styles.roleBadge}>ANALYSTE</span></header>
    <section className={styles.tableCard}>
      <div className={styles.toolbar}><div className={styles.segmented}>
        {(['OUVERTE','TRAITEE'] as const).map((item) => <button key={item} type="button"
          className={`${styles.segBtn} ${status === item ? styles.segBtnActive : ''}`} aria-pressed={status === item}
          onClick={() => { setStatus(item); setPage(0); setNotice(''); }}>{item === 'OUVERTE' ? 'Ouvertes' : 'Traitées'}</button>)}
      </div><button type="button" className={styles.sortChip} onClick={reload} disabled={busy}>Actualiser</button></div>
      {loading && <p role="status">Chargement des revues…</p>}
      {error && <p role="alert">{error}</p>}{notice && <p role="status">{notice}</p>}
      {data && <><p>{data.page.totalElements} revue(s) · données Risk</p>
        {data.content.length === 0 ? <p>Aucune revue pour ce statut.</p> : <div className={styles.tableWrap}><table className={styles.table}>
          <thead><tr>{['Revue','Transaction','Ouverte le','Montant','Catégorie','Probabilité','Ensemble','Raison','Statut','Action'].map((h)=><th className={styles.th} key={h}>{h}</th>)}</tr></thead>
          <tbody>{data.content.map((row) => <tr className={styles.row} key={row.id}>
            <td className={styles.tdReviewId}>{row.id.slice(0,8)}</td><td className={styles.tdMutedMono}>{row.transaction?.transNum ?? row.transactionId}</td>
            <td className={styles.tdDate}>{new Date(row.openedAt).toLocaleString('fr-FR')}</td>
            <td className={styles.tdAmount}>{typeof row.transaction?.amount === 'number' ? row.transaction.amount.toLocaleString('fr-FR', {style:'currency', currency:'USD'}) : '—'}</td>
            <td className={styles.tdCategory}>{row.transaction?.category ?? '—'}</td>
            <td className={styles.td}>{typeof row.assessment.fraudProbability === 'number' ? row.assessment.fraudProbability.toFixed(2) : '—'}</td>
            <td className={styles.td}>{Array.isArray(row.assessment.predictionSet) ? `[${row.assessment.predictionSet.join(', ')}]` : '—'}</td>
            <td className={styles.td}>{row.assessment.reason ?? '—'}</td><td className={styles.td}>{row.status}</td>
            <td className={styles.tdAction}><button type="button" className={styles.openBtn} onClick={() => { setSelected(row); setComment(''); setError(''); }} disabled={busy}>Consulter</button></td>
          </tr>)}</tbody></table></div>}
        <nav aria-label="Pagination des revues" className={styles.footer}><button type="button" className={styles.pageBtn} disabled={page === 0 || busy} onClick={() => setPage(page - 1)}>Précédent</button>
          <span>Page {page + 1}</span><button type="button" className={styles.pageBtn} disabled={page + 1 >= data.page.totalPages || busy} onClick={() => setPage(page + 1)}>Suivant</button></nav>
      </>}
    </section>
    {selected && <section className={styles.tableCard} aria-label="Détail de la revue sélectionnée">
      <h2>Revue {selected.id}</h2><p>Transaction : {selected.transactionId}</p><p>Statut : {selected.status} · Version : {selected.version}</p>
      {selected.status === 'OUVERTE' ? <><label>Commentaire <textarea value={comment} maxLength={1000} onChange={(event)=>setComment(event.target.value)} /></label>
        <p>La décision est envoyée au service Risk après confirmation.</p>
        <button type="button" className={styles.openBtn} disabled={busy} onClick={() => void decide('APPROUVER')}>Approuver</button>{' '}
        <button type="button" className={styles.openBtn} disabled={busy} onClick={() => void decide('BLOQUER')}>Bloquer</button></> : <p>Décision finale : {selected.finalDecision ?? 'Indisponible'}</p>}
    </section>}
  </main>;
}
