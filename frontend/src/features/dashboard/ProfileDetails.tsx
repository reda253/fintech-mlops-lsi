import { Link } from 'react-router-dom';
import { PATHS } from '@/app/router/paths';
import type { AuthUser } from '@/types/auth';
import styles from './ProfileDetails.module.css';
import luxe from './PagesLuxe.module.css';

type Props = {user:AuthUser | null; authMode:string};
export function ProfileDetails({user,authMode}:Props) {
 const role=user?.role;
 const links = role==='ADMIN' ? [{to:PATHS.users,label:'Utilisateurs'}, {to:PATHS.audit,label:'Audit'}, {to:PATHS.monitoring,label:'Monitoring'}] : role==='ANALYSTE' ? [{to:PATHS.reviews,label:'Smart Review'}, {to:PATHS.investigation,label:'Investigation'}, {to:PATHS.transactions,label:'Transactions'}] : [];
 return <main className={`${styles.page} ${luxe.sharedBackground} ${luxe.profile}`}>
  <header><h1>Profil</h1><p>Informations de votre session et accès à votre espace.</p></header>
  {authMode==='demo' && <div className={styles.notice} role="note">Mode démonstration : cette session utilise un compte de démonstration.</div>}
  <div className={styles.layout}>
   <section className={`${styles.panel} ${styles.identity}`}><div className={styles.avatar} aria-hidden="true">{user?.initials || '—'}</div><h2>{user?.displayName || 'Utilisateur indisponible'}</h2><p className={styles.username}>@{user?.username || 'indisponible'}</p><span className={styles.badge}>{role==='ADMIN'?'Administrateur':role==='ANALYSTE'?'Analyste':'Rôle indisponible'}</span><p className={styles.muted}>Les informations affichées proviennent de la session actuelle.</p></section>
   <section className={styles.panel}><h2>Informations du compte</h2><p className={styles.muted}>Données disponibles dans cette session.</p><dl className={styles.details}><div><dt>Nom affiché</dt><dd>{user?.displayName || 'Indisponible'}</dd></div><div><dt>Nom d’utilisateur</dt><dd>{user?.username || 'Indisponible'}</dd></div><div><dt>Rôle</dt><dd>{role || 'Indisponible'}</dd></div><div><dt>Adresse e-mail</dt><dd>Non fournie par la session</dd></div></dl></section>
  </div>
  <div className={styles.layout}>
   <section className={styles.panel}><h2>Session et sécurité</h2><dl className={styles.details}><div><dt>Mode d’authentification configuré</dt><dd>{authMode==='demo'?'Démonstration':authMode==='jwt'?'JWT': 'Indisponible'}</dd></div><div><dt>Modification du profil</dt><dd>Non disponible</dd></div><div><dt>Modification du mot de passe</dt><dd>Non disponible</dd></div></dl><p className={styles.muted}>La gestion du compte et du mot de passe n’est pas encore connectée depuis cette page.</p></section>
   <section className={styles.panel}><h2>Accès rapides</h2><p className={styles.muted}>Rubriques proposées selon votre rôle dans l’interface.</p><nav aria-label="Accès rapides du profil" className={styles.links}><Link to={PATHS.dashboard}>Tableau de bord <span>→</span></Link>{links.map(l=><Link key={l.to} to={l.to}>{l.label}<span>→</span></Link>)}</nav><p className={styles.muted}>Les autorisations réelles doivent aussi être vérifiées par le backend.</p></section>
  </div>
 </main>
}
