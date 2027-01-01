import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiRequest } from '@/api/client';
import { PATHS } from '@/app/router/paths';
import styles from './DashboardPage.module.css';

type Stats = { total: number; approved: number; blocked: number; review: number; openReviews?: number };
function valid(value: unknown): value is Stats {
  if (!value || typeof value !== 'object') return false;
  const row = value as Record<string, unknown>;
  return ['total', 'approved', 'blocked', 'review'].every((key) => typeof row[key] === 'number' && Number.isFinite(row[key]));
}
export function RealDashboard() {
  const [stats, setStats] = useState<Stats | null>(null);
  const [error, setError] = useState(false);
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    let active = true;
    apiRequest<unknown>('/risk/stats').then((data) => {
      if (!valid(data)) throw new Error('Invalid response');
      if (active) setStats(data);
    }).catch(() => { if (active) setError(true); }).finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, []);
  return <main className={styles.page}>
    <header className={styles.mockHeading}><p>Indicateurs fournis par le service Risk</p><h1>Vue d’ensemble</h1>
      <nav className={styles.actions}><Link to={PATHS.transactions}>Transactions</Link></nav></header>
    {loading && <p role="status">Chargement des indicateurs…</p>}
    {error && <div className={styles.banner} role="alert">Les indicateurs Risk sont indisponibles. Aucune donnée simulée n’est affichée.</div>}
    {stats && <><section className={styles.kpis}>
      {([['Transactions évaluées',stats.total], ['Approuvées',stats.approved], ['Bloquées',stats.blocked], ['En revue',stats.review]] as const).map(([name,value]) =>
        <article className={styles.kpi} key={name}><div className={styles.kpiTop}><span>{name}</span></div><strong>{value.toLocaleString('fr-FR')}</strong><p>Source : service Risk · période non filtrée</p></article>)}
    </section><section className={styles.panel}><h2>Répartition des décisions</h2>
      {stats.total > 0 ? <><p>Approuvées / total : {(stats.approved / stats.total * 100).toLocaleString('fr-FR', { maximumFractionDigits: 2 })} %</p>
      <p>Bloquées / total : {(stats.blocked / stats.total * 100).toLocaleString('fr-FR', { maximumFractionDigits: 2 })} %</p>
      <p>En revue / total : {(stats.review / stats.total * 100).toLocaleString('fr-FR', { maximumFractionDigits: 2 })} %</p>
      <p>Pourcentages calculés à partir des comptes et du total renvoyés par Risk.</p></> : <p>Pourcentages indisponibles : total nul.</p>}
      {typeof stats.openReviews === 'number' && <p>Revues ouvertes : {stats.openReviews.toLocaleString('fr-FR')}</p>}
      <p>Les graphiques historiques ne sont pas encore raccordés.</p></section></>}
  </main>;
}
