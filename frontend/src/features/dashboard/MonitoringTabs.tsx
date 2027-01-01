import { Link } from 'react-router-dom';
import styles from './RemainingPages.module.css';

type MonitoringTab = 'Microservices' | 'Kubernetes' | 'Infrastructure' | 'Alertes';
const serviceRows = [
  ['api-gateway', 'Prêt', '120 ms', '0,12 %'],
  ['auth-service', 'Prêt', '38 ms', '0,05 %'],
  ['customer-service', 'Prêt', '55 ms', '0,08 %'],
  ['transaction-service', 'Prêt', '64 ms', '0,10 %'],
  ['risk-service', 'Prêt', '98 ms', '0,10 %'],
  ['notification-service', 'Prêt', '31 ms', '0,03 %'],
  ['audit-service', 'Prêt', '27 ms', '0,02 %'],
  ['ml-service', 'Prêt · latence élevée', '280 ms', '0,12 %'],
];
const alerts = [
  ['CPU > 80 % pendant 2 min', 'Active', 'warning'],
  ['Latence p95 gateway > 2 s', 'OK', 'warning'],
  ['Erreurs 5xx gateway > 5 %', 'OK', 'critical'],
  ['Part de revue ML > 5 %', 'OK', 'warning'],
  ['Panne de pod', 'OK', 'warning'],
  ['Service indisponible', 'OK', 'critical'],
];
function Notice(){return <div className={styles.notice} role="note">Scénario fictif : ces valeurs et états ne proviennent ni de Prometheus ni de Kubernetes et ne représentent pas l’état réel.</div>}
function Metric({title,value,detail}:{title:string;value:string;detail:string}) {return <section className={styles.card}><h2>{title}</h2><strong className={styles.number}>{value}</strong><p className={styles.muted}>{detail} · simulation</p></section>}
function ExternalLink(){return <Link className={styles.link} to="/grafana">Consulter les tableaux Grafana →</Link>}
function Services(){return <><Notice/><div className={styles.grid4}><Metric title="Services prêts" value="8 / 8" detail="readiness fictive"/><Metric title="Gateway p95" value="120 ms" detail="durée fictive"/><Metric title="Erreurs 5xx" value="0,12 %" detail="taux fictif"/><Metric title="Latence ML p95" value="280 ms" detail="exemple d’alerte"/></div><section className={styles.card}><h2>État des microservices</h2><p className={styles.muted}>Exemples fictifs de disponibilité et de latence p95. Prêt n’implique pas absence de latence élevée.</p><div className={styles.scroll}><table><thead><tr><th>Service</th><th>État</th><th>Latence p95</th><th>Erreurs 5xx</th></tr></thead><tbody>{serviceRows.map(([name,status,latency,errors])=><tr key={name}><td><b>{name}</b></td><td>{status} · démo</td><td>{latency}</td><td>{errors}</td></tr>)}</tbody></table></div><ExternalLink/></section></>}
function Kubernetes(){return <><Notice/><div className={styles.grid4}><Metric title="Nœuds prêts" value="2 / 2" detail="exemple de cluster"/><Metric title="Pods prêts" value="18 / 19" detail="exemple de cluster"/><Metric title="Redémarrages" value="1" detail="exemple de cluster"/><Metric title="Réplicas ML" value="2 / 2" detail="exemple de déploiement"/></div><div className={styles.grid3}><section className={styles.card}><h2>Déploiements</h2><p className={styles.detail}>api-gateway <b>2 / 2 · démo</b></p><p className={styles.detail}>risk-service <b>2 / 2 · démo</b></p><p className={styles.detail}>ml-service <b>2 / 2 · démo</b></p></section><section className={styles.card}><h2>État des pods</h2><p className={styles.detail}>Prêts <b>18 · démo</b></p><p className={styles.detail}>Non prêts <b>1 · démo</b></p><p className={styles.detail}>Redémarrages <b>1 · démo</b></p></section><section className={styles.card}><h2>Mise à l’échelle</h2><p className={styles.muted}>Le HPA ajuste le nombre de réplicas selon la politique configurée. Les valeurs ci-dessous sont fictives.</p><p className={styles.detail}>Réplicas ML <b>2 · démo</b></p><p className={styles.detail}>Cible CPU <b>70 % · démo</b></p><ExternalLink/></section></div></>}
function Infrastructure(){return <><Notice/><div className={styles.grid4}><Metric title="Utilisation CPU" value="56 %" detail="exemple de nœud"/><Metric title="Utilisation mémoire" value="68 %" detail="exemple de nœud"/><Metric title="Stockage utilisé" value="42 %" detail="exemple de volume"/><Metric title="Sondes externes" value="2 / 2" detail="exemple de sondes"/></div><div className={styles.grid3}><section className={styles.card}><h2>Ressources de calcul</h2><p className={styles.detail}>CPU <b>56 % · démo</b></p><p className={styles.detail}>Mémoire <b>68 % · démo</b></p><p className={styles.muted}>Exemples d’utilisation, pas de mesure de ta machine.</p></section><section className={styles.card}><h2>Stockage</h2><p className={styles.detail}>Volume fictif utilisé <b>42 %</b></p><p className={styles.detail}>État fictif <b>Disponible</b></p><p className={styles.muted}>L’état réel des volumes n’est pas connecté ici.</p></section><section className={styles.card}><h2>Disponibilité externe</h2><p className={styles.detail}>Frontend <b>Accessible · démo</b></p><p className={styles.detail}>API <b>Accessible · démo</b></p><p className={styles.muted}>Exemples de sondes Blackbox.</p><ExternalLink/></section></div></>}
function Alerts(){return <><Notice/><div className={styles.grid3}><Metric title="Alertes actives" value="1" detail="scénario fictif"/><Metric title="Règles OK" value="5" detail="scénario fictif"/><Metric title="Source réelle" value="Non connectée" detail="état de cette page"/></div><section className={styles.card}><h2>Alertes techniques</h2><p className={styles.muted}>Liste illustrative, sans lecture d’Alertmanager. Les seuils sont des exemples à confirmer avec l’équipe.</p><div className={styles.scroll}><table><thead><tr><th>Règle illustrative</th><th>État</th><th>Sévérité</th></tr></thead><tbody>{alerts.map(([name,status,severity])=><tr key={name}><td>{name}</td><td><span className={styles.badge}>{status} · démo</span></td><td>{severity} · démo</td></tr>)}</tbody></table></div><ExternalLink/></section></>}
export function MonitoringTabs({tab}:{tab:MonitoringTab}) {if(tab==='Microservices')return <Services/>;if(tab==='Kubernetes')return <Kubernetes/>;if(tab==='Infrastructure')return <Infrastructure/>;return <Alerts/>}
