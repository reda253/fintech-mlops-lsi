import { useEffect, useState } from 'react';
import { apiRequest } from '@/api/client';
import styles from './NotificationsPage.module.css';
import { subscribeNotifications, type StreamState } from './notificationStream';

type Type = 'BLOCAGE' | 'REVUE';
type Notification = { id: string; type: Type; transactionId: string; message: string; read: boolean; createdAt: string };
type Page = { content: Notification[]; page: { totalElements: number; totalPages: number } };
function validPage(value: unknown): value is Page {
  if (!value || typeof value !== 'object') return false;
  const data = value as Page;
  return Array.isArray(data.content) && Number.isInteger(data.page?.totalElements) && Number.isInteger(data.page?.totalPages)
    && data.content.every((item) => item && typeof item.id === 'string' && typeof item.transactionId === 'string'
      && (item.type === 'BLOCAGE' || item.type === 'REVUE') && typeof item.message === 'string'
      && typeof item.read === 'boolean' && typeof item.createdAt === 'string');
}
export function RealNotificationsPage() {
  const [type, setType] = useState<'Toutes' | Type>('Toutes');
  const [unreadOnly, setUnreadOnly] = useState(false);
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [data, setData] = useState<Page | null>(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [stream, setStream] = useState<StreamState>('connecting');
  useEffect(() => subscribeNotifications(() => setRevision((n) => n + 1), setStream), []);
  useEffect(() => {
    let active = true;
    setLoading(true); setData(null); setError('');
    apiRequest<unknown>('/notifications', { query: { page, size: 20, unreadOnly, type: type === 'Toutes' ? undefined : type } })
      .then((result) => { if (!validPage(result)) throw new Error('Réponse invalide'); if (active) setData(result); })
      .catch(() => { if (active) setError('Impossible de charger les notifications du service.'); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [type, unreadOnly, page, revision]);
  async function markRead(id: string) {
    setBusy(id); setError('');
    try {
      await apiRequest(`/notifications/${encodeURIComponent(id)}/read`, { method: 'PATCH' });
      setRevision((n) => n + 1);
    } catch { setError('Lecture non confirmée : vérifiez la connexion puis actualisez la liste.'); }
    finally { setBusy(null); }
  }
  return <main className={styles.page}>
    <header className={styles.header}><div><h1 className={styles.title}>Notifications</h1><p className={styles.subtitle}>Alertes fournies par le service de notifications</p></div></header>
    <section className={styles.mainCard}>
      <div className={styles.toolbar}><div className={styles.segmented}>
        {(['Toutes','BLOCAGE','REVUE'] as const).map((item) => <button type="button" key={item} className={`${styles.segBtn} ${type===item?styles.segBtnActive:''}`} aria-pressed={type===item} onClick={() => {setType(item);setPage(0);}}>{item}</button>)}
      </div><button type="button" className={styles.unreadToggleWrap} aria-pressed={unreadOnly} onClick={() => {setUnreadOnly(!unreadOnly);setPage(0);}}>Non lues seulement</button>
      <button type="button" className={styles.actionBtn} onClick={() => setRevision((n) => n + 1)}>Actualiser</button></div>
      <p role="status">{stream === 'connected' ? 'Flux temps réel connecté.' : stream === 'connecting' ? 'Connexion au flux temps réel…' : stream === 'retrying' ? 'Flux interrompu : reconnexion en cours.' : 'Flux temps réel indisponible ; utilisez Actualiser.'}</p>
      {loading && <p role="status">Chargement des notifications…</p>}{error && <p role="alert">{error}</p>}
      {data && <><p>{data.page.totalElements} notification(s)</p>{data.content.length === 0 ? <p>Aucune notification pour ces filtres.</p> : <ul className={styles.notifList}>
        {data.content.map((item) => <li className={styles.notifRow} key={item.id}><div className={styles.notifContent}>
          <div className={styles.notifTitleLine}><span className={`${styles.typePill} ${item.type==='REVUE'?styles.pillRevue:styles.pillBlocage}`}>{item.type}</span><span className={styles.notifTitleText}>{item.message}</span></div>
          <p className={styles.notifSubtext}>{Number.isNaN(Date.parse(item.createdAt)) ? item.createdAt : new Date(item.createdAt).toLocaleString('fr-FR')} · Transaction {item.transactionId}</p>
        </div><div className={styles.notifActions}>{item.read ? <span>Lu</span> : <button type="button" className={styles.actionBtn} disabled={busy !== null} onClick={() => void markRead(item.id)}>Marquer comme lu</button>}</div></li>)}
      </ul>}<nav className={styles.footer} aria-label="Pagination des notifications"><button className={styles.pageBtn} disabled={page===0 || loading} onClick={() => setPage(page-1)}>Précédent</button><span>Page {page+1}</span><button className={styles.pageBtn} disabled={page+1>=data.page.totalPages || loading} onClick={() => setPage(page+1)}>Suivant</button></nav></>}
    </section>
  </main>;
}
