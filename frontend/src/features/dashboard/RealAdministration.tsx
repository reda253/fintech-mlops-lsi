import { useEffect, useState, type FormEvent } from 'react';
import { apiRequest } from '@/api/client';
import styles from './RemainingPages.module.css';
import luxe from './PagesLuxe.module.css';

type Page<T> = { content: T[]; page: { totalElements: number; totalPages: number } };
type User = { id: string; username: string; roles: string[]; enabled: boolean; createdAt: string };
type AuditEvent = { id: number; type: string; producer: string; actor: string | null; entityType: string | null; occurredAt: string };
function validPage<T>(value: unknown): value is Page<T> {
  if (!value || typeof value !== 'object') return false;
  const data = value as { content?: unknown; page?: { totalElements?: unknown; totalPages?: unknown } };
  return Array.isArray(data.content) && typeof data.page?.totalElements === 'number' && typeof data.page?.totalPages === 'number';
}
function useRealPage<T>(endpoint: string, page: number, revision = 0) {
  const [data, setData] = useState<Page<T> | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    let active = true;
    setLoading(true); setFailed(false); setData(null);
    apiRequest<unknown>(endpoint, {query:{ page, size:20 }}).then((result) => {
      if (!validPage<T>(result)) throw new Error('Invalid response');
      if (active) setData(result);
    }).catch(() => { if (active) setFailed(true); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [endpoint, page, revision]);
  return {data, loading, failed};
}
function Paging({page,totalPages,setPage}:{page:number;totalPages:number;setPage:(page:number)=>void}) {
  return <nav aria-label="Pagination"><button disabled={page===0} onClick={()=>setPage(page-1)}>Précédent</button> <span>Page {page+1}</span> <button disabled={page+1>=totalPages} onClick={()=>setPage(page+1)}>Suivant</button></nav>;
}
export function RealUsersPage() {
  const [page,setPage]=useState(0);
  const [revision,setRevision]=useState(0);
  const {data,loading,failed}=useRealPage<User>('/auth/users',page,revision);
  const [editing,setEditing]=useState<User | null>(null);
  const [formOpen,setFormOpen]=useState(false);
  const [username,setUsername]=useState('');
  const [password,setPassword]=useState('');
  const [roles,setRoles]=useState<string[]>(['ANALYSTE']);
  const [enabled,setEnabled]=useState(true);
  const [busy,setBusy]=useState(false);
  const [message,setMessage]=useState('');
  const [error,setError]=useState('');
  function openCreate() { setEditing(null); setUsername(''); setPassword(''); setRoles(['ANALYSTE']); setEnabled(true); setError(''); setMessage(''); setFormOpen(true); }
  function openEdit(user:User) { setEditing(user); setUsername(user.username); setPassword(''); setRoles([...user.roles]); setEnabled(user.enabled); setError(''); setMessage(''); setFormOpen(true); }
  function toggleRole(role:string) { setRoles(current => current.includes(role) ? current.filter(r=>r!==role) : [...current,role]); }
  async function save(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    if (!roles.length) { setError('Sélectionnez au moins un rôle.'); return; }
    setBusy(true); setError(''); setMessage('');
    try {
      if (editing) {
        const body:{roles:string[];enabled:boolean;password?:string}={roles,enabled};
        if (password) body.password=password;
        await apiRequest(`/auth/users/${encodeURIComponent(editing.id)}`,{method:'PUT',body});
      } else {
        await apiRequest('/auth/users',{method:'POST',body:{username:username.trim(),password,roles}});
      }
      setPassword(''); setFormOpen(false); setEditing(null); setMessage('Modification enregistrée par le service Auth.'); setRevision(n=>n+1);
    } catch { setError('Enregistrement impossible. Vérifiez les informations et les droits, puis réessayez.'); }
    finally { setBusy(false); }
  }
  async function disable(user:User) {
    if (busy || !window.confirm(`Désactiver le compte ${user.username} ?`)) return;
    setBusy(true); setError(''); setMessage('');
    try { await apiRequest(`/auth/users/${encodeURIComponent(user.id)}`,{method:'DELETE'}); setMessage('Compte désactivé par le service Auth.'); setRevision(n=>n+1); }
    catch { setError('Désactivation impossible. Vérifiez les droits et réessayez.'); }
    finally { setBusy(false); }
  }
  return <main className={`${styles.page} ${luxe.page}`}><div className={luxe.heading}><div><span className={luxe.eyebrow}>ADMINISTRATION / ACCÈS</span><h1>Gestion des accès</h1><p>Comptes fournis par le service Auth.</p></div><button className={luxe.primary} onClick={openCreate} disabled={busy}>Créer un utilisateur</button></div>
    {message && <p role="status">{message}</p>}{error && <p role="alert">{error}</p>}
    {formOpen && <section className={luxe.panel}><h2>{editing ? 'Modifier le compte' : 'Créer un compte'}</h2><form onSubmit={save} className={luxe.controls}>
      <label>Nom d’utilisateur<input value={username} onChange={e=>setUsername(e.target.value)} minLength={3} maxLength={64} required disabled={!!editing || busy} autoComplete="off" /></label>
      <label>{editing ? 'Nouveau mot de passe (facultatif)' : 'Mot de passe'}<input type="password" value={password} onChange={e=>setPassword(e.target.value)} minLength={8} maxLength={128} required={!editing} disabled={busy} autoComplete="new-password" /></label>
      <fieldset disabled={busy}><legend>Rôles</legend>{['ADMIN','ANALYSTE','SIMULATEUR'].map(role=><label key={role}><input type="checkbox" checked={roles.includes(role)} onChange={()=>toggleRole(role)} />{role}</label>)}</fieldset>
      {editing && <label><input type="checkbox" checked={enabled} onChange={e=>setEnabled(e.target.checked)} disabled={busy} />Compte actif</label>}
      <button className={luxe.primary} type="submit" disabled={busy}>{busy ? 'Enregistrement…' : 'Enregistrer'}</button><button className={luxe.action} type="button" disabled={busy} onClick={()=>{setPassword('');setFormOpen(false);setError('');}}>Annuler</button>
    </form></section>}
    <section className={luxe.panel}><div className={luxe.panelHead}><h2>Utilisateurs</h2><span>{data ? `${data.page.totalElements} comptes` : 'Total indisponible'}</span></div>
      {loading && <p role="status">Chargement des utilisateurs…</p>}
      {failed && <p role="alert">Impossible de charger les utilisateurs.</p>}
      {data && <>{data.content.length===0 ? <p>Aucun utilisateur.</p> : <div className={luxe.scroll}><table><thead><tr><th>UTILISATEUR</th><th>RÔLES</th><th>STATUT</th><th>CRÉÉ LE</th><th>ACTIONS</th></tr></thead><tbody>
        {data.content.map((user)=><tr key={user.id}><td>{user.username}</td><td>{Array.isArray(user.roles) ? user.roles.join(', ') : 'Indisponible'}</td><td>{user.enabled ? 'Actif' : 'Désactivé'}</td><td>{typeof user.createdAt === 'string' ? user.createdAt.slice(0,10) : 'Indisponible'}</td><td><button className={luxe.action} disabled={busy || !Array.isArray(user.roles)} onClick={()=>openEdit(user)} aria-label={`Modifier ${user.username}`}>Modifier</button>{' '}<button className={luxe.action} disabled={busy || !user.enabled} onClick={()=>void disable(user)} aria-label={`Désactiver ${user.username}`}>Désactiver</button></td></tr>)}
      </tbody></table></div>}<Paging page={page} totalPages={data.page.totalPages} setPage={setPage}/></>}
    </section></main>;
}
export function RealAuditPage() {
  const [page,setPage]=useState(0);
  const {data,loading,failed}=useRealPage<AuditEvent>('/audit',page);
  return <main className={`${styles.page} ${luxe.page} ${luxe.audit}`}><div className={luxe.heading}><div><span className={luxe.eyebrow}>ADMINISTRATION / TRAÇABILITÉ</span><h1>Journal d’audit</h1><p>Événements reçus du service Audit · lecture seule.</p></div></div>
    <section className={luxe.panel}>
      {loading && <p role="status">Chargement des événements…</p>}
      {failed && <p role="alert">Impossible de charger le journal d’audit.</p>}
      {data && <>{data.content.length===0 ? <p>Aucun événement disponible.</p> : <div className={luxe.scroll}><table><thead><tr><th>DATE</th><th>TYPE</th><th>SERVICE</th><th>ACTEUR</th><th>ENTITÉ</th></tr></thead><tbody>
        {data.content.map((event)=><tr key={event.id}><td>{event.occurredAt}</td><td>{event.type}</td><td>{event.producer}</td><td>{event.actor ?? 'Indisponible'}</td><td>{event.entityType ?? 'Indisponible'}</td></tr>)}
      </tbody></table></div>}<Paging page={page} totalPages={data.page.totalPages} setPage={setPage}/></>}
    </section></main>;
}
