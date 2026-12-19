import { useState } from 'react';
import { Link } from 'react-router-dom';
import { PATHS } from '@/app/router/paths';
import styles from './AdminDashboard.module.css';

type Day = {day:string; total:number; review:number; blocked:number};
const fmt = (n:number) => new Intl.NumberFormat('fr-FR').format(n);
const pct = (n:number, total:number) => (100*n/total).toLocaleString('fr-FR', {minimumFractionDigits:1, maximumFractionDigits:1}) + ' %';
function FlowIcon({kind}:{kind:'source'|'ok'|'wait'|'stop'|'info'|'flow'}){
 return <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">
 {kind==='source'&&<><rect x="3" y="5" width="18" height="14" rx="3"/><path d="M3 10h18M7 15h4"/></>}
 {kind==='ok'&&<><path d="M12 3 20 6v5c0 5-3.2 8.2-8 10-4.8-1.8-8-5-8-10V6z"/><path d="m8.5 12 2.2 2.2 4.8-5"/></>}
 {kind==='wait'&&<><circle cx="12" cy="12" r="8.5"/><path d="M12 7.5v5l3.3 2"/></>}
 {kind==='stop'&&<><path d="M12 3 20 6v5c0 5-3.2 8.2-8 10-4.8-1.8-8-5-8-10V6z"/><path d="m9.5 9.5 5 5m0-5-5 5"/></>}
 {kind==='info'&&<><circle cx="12" cy="12" r="9"/><path d="M12 11v5m0-8h.01"/></>}
 {kind==='flow'&&<><circle cx="5" cy="12" r="2"/><circle cx="19" cy="5" r="2"/><circle cx="19" cy="12" r="2"/><circle cx="19" cy="19" r="2"/><path d="M7 12h10M7 12c5 0 5-7 10-7M7 12c5 0 5 7 10 7"/></>}
 </svg>
}
function VolumeChart({daily}:{daily:Day[]}) {
 const top=Math.max(5000, Math.ceil(Math.max(...daily.map(d=>d.total))/5000)*5000);
 const x=(i:number)=>62+i*(610/Math.max(1,daily.length-1));
 const y=(n:number)=>185-n/top*150;
 const points=daily.map((d,i)=>`${x(i)},${y(d.total)}`).join(' ');
 const area=`M ${x(0)} 185 L ${daily.map((d,i)=>`${x(i)} ${y(d.total)}`).join(' L ')} L ${x(daily.length-1)} 185 Z`;
 return <svg className={styles.chart} viewBox="0 0 700 220" role="img" aria-label="Volume quotidien des transactions, échelle de zéro au maximum indiqué. Les valeurs exactes se trouvent dans le tableau détaillé.">
  <defs><linearGradient id="admin-volume-fill" x1="0" y1="0" x2="0" y2="1"><stop offset="0%" stopColor="#f56640" stopOpacity=".3"/><stop offset="100%" stopColor="#f56640" stopOpacity="0"/></linearGradient></defs>
  {[0,.25,.5,.75,1].map(v=><g key={v}><line x1="62" x2="672" y1={y(top*v)} y2={y(top*v)} stroke="#ffffff12"/><text x="48" y={y(top*v)+4} textAnchor="end">{fmt(top*v)}</text></g>)}
  <path d={area} fill="url(#admin-volume-fill)"/><polyline points={points} fill="none" stroke="#ff7350" strokeWidth="3" strokeLinejoin="round"/>
  {daily.map((d,i)=><g key={d.day}><circle cx={x(i)} cy={y(d.total)} r="4.5" fill="#ff8e68" stroke="#211916" strokeWidth="2"><title>{d.day} : {fmt(d.total)} transactions</title></circle><text x={x(i)} y="210" textAnchor="middle">{d.day}</text></g>)}
 </svg>;
}
function WorkloadChart({daily}:{daily:Day[]}) {
 const max=Math.max(100, Math.ceil(Math.max(...daily.map(d=>d.review+d.blocked))/100)*100);
 const x=(i:number)=>78+i*(580/Math.max(1,daily.length-1));
 const y=(n:number)=>180-n/max*145;
 return <svg className={styles.workChart} viewBox="0 0 700 215" role="img" aria-label="Nombre quotidien de transactions en revue et bloquées. Les deux catégories sont empilées, avec une échelle commençant à zéro ; les valeurs exactes figurent dans le détail quotidien.">
 {[0,.25,.5,.75,1].map(v=><g key={v}><line x1="54" x2="675" y1={y(max*v)} y2={y(max*v)} stroke="#ffffff12"/><text x="44" y={y(max*v)+4} textAnchor="end">{Math.round(max*v)}</text></g>)}
 {daily.map((d,i)=><g key={d.day}><rect x={x(i)-17} y={y(d.review)} width="34" height={180-y(d.review)} fill="#e6a544" rx="3"><title>{d.day} : {fmt(d.review)} en revue</title></rect><rect x={x(i)-17} y={y(d.review+d.blocked)} width="34" height={y(d.review)-y(d.review+d.blocked)} fill="#e85f70" rx="3"><title>{d.day} : {fmt(d.blocked)} bloquées</title></rect><text x={x(i)} y="204" textAnchor="middle">{d.day}</text></g>)}
 </svg>;
}
function RateChart({daily}:{daily:Day[]}) {
 const ceiling=Math.max(5,Math.ceil(Math.max(...daily.map(d=>Math.max(d.review,d.blocked)/d.total*100))));
 const x=(i:number)=>58+i*610/Math.max(1,daily.length-1);
 const y=(v:number)=>155-v/ceiling*125;
 return <svg className={styles.rateChart} viewBox="0 0 700 190" role="img" aria-label="Taux quotidiens de revue et de blocage, pourcentage des transactions du jour ; les valeurs exactes figurent dans le détail quotidien.">
 {[0,.25,.5,.75,1].map(v=><g key={v}><line x1="58" x2="668" y1={y(ceiling*v)} y2={y(ceiling*v)} stroke="#ffffff18"/><text x="47" y={y(ceiling*v)+4} textAnchor="end">{(ceiling*v).toLocaleString('fr-FR',{maximumFractionDigits:2})} %</text></g>)}
 {(['review','blocked'] as const).map(key=><g key={key}><polyline points={daily.map((d,i)=>`${x(i)},${y(d[key]/d.total*100)}`).join(' ')} fill="none" stroke={key==='review'?'#efb65a':'#f46b79'} strokeWidth="2.5" strokeLinejoin="round"/>{daily.map((d,i)=><circle key={d.day} cx={x(i)} cy={y(d[key]/d.total*100)} r="4" fill={key==='review'?'#efb65a':'#f46b79'}><title>{d.day} · {key==='review'?'Revue':'Blocage'} : {pct(d[key],d.total)}</title></circle>)}</g>)}
 {daily.map((d,i)=><text key={d.day} x={x(i)} y="181" textAnchor="middle">{d.day}</text>)}
 </svg>;
}
function FraudAnalysis(){
 const bands=[{label:'0–20',count:420},{label:'20–40',count:280},{label:'40–60',count:170},{label:'60–80',count:90},{label:'80–100',count:40}];
 const rows=[{amount:'Moins de 100',values:[18,8,2,1]},{amount:'100 à 500',values:[14,10,5,2]},{amount:'500 à 2 000',values:[7,7,6,4]},{amount:'Plus de 2 000',values:[2,4,5,5]}];
 const level=(n:number)=>n>=14?'high':n>=8?'medium':n>=4?'mid':'low';
 return <section className={styles.fraudResearch} aria-labelledby="fraud-analysis-title"><div className={styles.researchHeader}><div><div className={styles.researchKicker}>EXPLORATION DES RISQUES · SCÉNARIOS FICTIFS</div><h2 id="fraud-analysis-title">Analyse des signaux de fraude</h2><p>Deux jeux d’exemples indépendants, sans lien avec les indicateurs et le filtre de période ci-dessus.</p></div><span className={styles.researchBadge}>ÉCHANTILLONS FICTIFS</span></div>
 <div className={styles.researchGrid}><article className={styles.researchCard}><div className={styles.researchCardHead}><div><span className={styles.researchIcon}>▥</span><h3>Distribution des scores de risque</h3></div><span className={styles.researchChip}>1 000 exemples</span></div><p>Combien d’exemples se trouvent dans chaque tranche de score ? Un score élevé indique ici un risque estimé plus élevé, pas une fraude confirmée.</p><div className={styles.distChart} role="img" aria-label="Distribution : 420 exemples de 0 à 20, 280 de 20 à 40, 170 de 40 à 60, 90 de 60 à 80, 40 de 80 à 100.">{bands.map((b,i)=><div key={b.label} className={styles.distCol}><strong>{b.count}</strong><div className={styles.distTrack}><div className={styles.distBar} style={{height:`${b.count/500*100}%`,background:['#5fbc9a','#b6b95d','#e0a847','#e77a50','#e55c68'][i]}}/></div><span>{b.label}</span></div>)}</div><div className={styles.researchFoot}><span>Score indicatif sur 100</span><span>Échelle des effectifs : 0 à 500</span></div><div className={styles.researchNote}>Cet exemple ne permet pas de déduire la qualité, la calibration ou les seuils du modèle réel.</div></article>
 <article className={styles.researchCard}><div className={styles.researchCardHead}><div><span className={styles.researchIcon}>▦</span><h3>Matrice score × montant</h3></div><span className={styles.researchChip}>100 exemples</span></div><p>Où se concentrent les exemples selon leur montant et leur score ? Chaque case indique un <b>nombre</b>, pas un taux de fraude.</p><div className={styles.heatScroll}><table className={styles.heatTable}><caption>Nombre d’exemples fictifs par montant indicatif et score</caption><thead><tr><th>Montant indicatif</th><th>0–25</th><th>25–50</th><th>50–75</th><th>75–100</th></tr></thead><tbody>{rows.map(row=><tr key={row.amount}><th scope="row">{row.amount}</th>{row.values.map((n,i)=><td className={styles[level(n)]} key={i}>{n}</td>)}</tr>)}</tbody></table></div><div className={styles.heatLegend}><span>Moins d’exemples</span><i className={styles.low}/><i className={styles.mid}/><i className={styles.medium}/><i className={styles.high}/><span>Plus d’exemples</span></div><div className={styles.researchNote}>Montants sans devise fournie · cases fictives, non reliées aux transactions du projet.</div></article></div></section>
}
export function AdminDashboard({daily:allDays}:{daily:Day[]}) {
 const [period,setPeriod]=useState<3|7>(7);
 const daily=allDays.slice(-period);
 const total=daily.reduce((n,d)=>n+d.total,0), review=daily.reduce((n,d)=>n+d.review,0), blocked=daily.reduce((n,d)=>n+d.blocked,0), approved=total-review-blocked;
 const reviewPeak=daily.reduce((a,b)=>b.review/b.total>a.review/a.total?b:a,daily[0] ?? {day:'—',total:1,review:0,blocked:0});
 const previous=period===3 ? allDays.slice(-6,-3) : [];
 const previousTotal=previous.reduce((n,d)=>n+d.total,0);
 const change=previousTotal ? (total-previousTotal)/previousTotal*100 : null;
 const exportCsv=()=>{const rows=[['Jour','Évaluées','Approuvées','En revue','Bloquées','Taux de revue (%)','Taux de blocage (%)'],...daily.map(d=>[d.day,d.total,d.total-d.review-d.blocked,d.review,d.blocked,(100*d.review/d.total).toFixed(2).replace('.',','),(100*d.blocked/d.total).toFixed(2).replace('.',',')])];const csv='\uFEFF'+rows.map(row=>row.join(';')).join('\r\n');const url=URL.createObjectURL(new Blob([csv],{type:'text/csv;charset=utf-8'}));const a=document.createElement('a');a.href=url;a.download='decisions-demonstration.csv';a.click();setTimeout(()=>URL.revokeObjectURL(url),1000);};
 const peak=daily.reduce((a,b)=>b.total>a.total?b:a,{day:'—',total:0,review:0,blocked:0});
 const cards=[{name:'Transactions analysées',value:fmt(total),note:`Sur ${daily.length} jours simulés`,icon:'▱',tone:'orange'},{name:'En revue',value:fmt(review),note:`${pct(review,total)} du total`,icon:'◷',tone:'amber'},{name:'Bloquées',value:fmt(blocked),note:`${pct(blocked,total)} du total`,icon:'◇',tone:'red'},{name:'Taux de revue',value:pct(review,total),note:'Part des transactions analysées',icon:'◎',tone:'green'}];
 const outcomes=[{name:'Approuvées',n:approved,tone:'ok' as const},{name:'En revue',n:review,tone:'wait' as const},{name:'Bloquées',n:blocked,tone:'stop' as const}];
 return <main className={styles.page}>
 <header className={styles.hero}><div><div className={styles.heroTitle}><h1 aria-label="Vue d’ensemble">Centre de pilotage anti-fraude</h1><span className={styles.demoBadge}>DONNÉES DE DÉMONSTRATION</span></div><p>Analyse du risque transactionnel et suivi des décisions <span>·</span> Période illustrative : {daily.length} derniers jours simulés</p></div><div className={styles.heroControls}><div className={styles.periodGroup} aria-label="Période de démonstration"><span>Période</span><button type="button" aria-pressed={period===3} onClick={()=>setPeriod(3)}>3 jours</button><button type="button" aria-pressed={period===7} onClick={()=>setPeriod(7)}>7 jours</button></div><button type="button" className={styles.export} onClick={exportCsv}>↓ Export CSV</button></div></header>
 <section className={styles.cards} aria-label={`Indicateurs sur ${daily.length} jours`}>{cards.map(c=><article className={`${styles.card} ${styles[c.tone]}`} key={c.name}><span className={styles.cardIcon} aria-hidden="true">{c.icon}</span><div><span className={styles.cardLabel}>{c.name}</span><strong>{c.value}</strong><small>{c.note}</small></div></article>)}</section>

 <div className={styles.topGrid}>
 <section className={styles.panel}><div className={styles.panelHead}><h2 className={styles.flowTitle}><span><FlowIcon kind="flow"/></span> Flux des décisions</h2><span className={styles.chip}>{daily.length} jours</span></div><div className={styles.flow}><div className={styles.flowSource}><span className={styles.flowSourceIcon}><FlowIcon kind="source"/></span><small>Transactions<br/>analysées</small><strong>{fmt(total)}</strong><em>Période sélectionnée</em></div><div className={styles.flowConnect} aria-hidden="true"><svg viewBox="0 0 110 250" preserveAspectRatio="none"><path d="M0 125 C55 125 45 42 110 42"/><path d="M0 125 C55 125 55 125 110 125"/><path d="M0 125 C55 125 45 208 110 208"/></svg></div><div className={styles.outcomes}>{outcomes.map(o=><div key={o.name} className={`${styles.outcome} ${styles[o.tone]}`}><span className={styles.outcomeIcon}><FlowIcon kind={o.tone}/></span><div><small>{o.name}</small><strong>{fmt(o.n)}</strong><em>{pct(o.n,total)} du total</em></div></div>)}</div><div className={styles.flowHelp}><strong className={styles.flowHelpTitle}><FlowIcon kind="info"/> Lecture du flux</strong><p>Les transactions analysées sont réparties entre trois décisions : approuvée, en revue ou bloquée.</p><p>Une revue demande une vérification complémentaire ; elle ne confirme pas une fraude.</p></div></div><p className={styles.hint}>Schéma explicatif : l’épaisseur des traits ne représente pas les volumes.</p></section>
 <section className={styles.panel}><div className={styles.panelHead}><h2><span>⌁</span> Volume de transactions</h2><span className={styles.chip}>Par jour</span></div><p className={styles.intro}>Transactions évaluées, toutes décisions confondues.</p><div className={styles.chartStats}><strong>{fmt(total)}</strong><span>sur la période</span></div><VolumeChart daily={daily}/><div className={styles.chartFoot}><span><i/> Transactions analysées</span><span>Échelle depuis 0</span></div></section>
 </div>
 <div className={styles.bottomGrid}>
 <section className={styles.panel}><div className={styles.panelHead}><h2><span>▥</span> Revues et blocages par jour</h2><span className={styles.chip}>Nombre</span></div><p className={styles.intro}>Nombre de transactions par décision, chaque jour.</p><WorkloadChart daily={daily}/><div className={styles.chartFoot}><span><i className={styles.reviewDot}/> En revue &nbsp;&nbsp; <i className={styles.blockDot}/> Bloquées</span><span>Barres empilées · valeurs dans le détail</span></div></section>
 <section className={styles.panel}><div className={styles.panelHead}><h2><span>◈</span> Principales observations</h2><span className={styles.chip}>{daily.length} jours</span></div><div className={styles.observation}><b>◷</b><div><span>Journée la plus active</span><strong>{peak.day} · {fmt(peak.total)} transactions</strong><small>Volume quotidien le plus élevé</small></div></div><div className={styles.observation}><b>▱</b><div><span>Volume quotidien moyen</span><strong>{fmt(Math.round(total/daily.length))} transactions</strong><small>Moyenne sur la période sélectionnée</small></div></div><div className={styles.observation}><b>◎</b><div><span>Décisions à surveiller</span><strong>{fmt(review)} en revue · {fmt(blocked)} bloquées</strong><small>Deux catégories de décision distinctes</small></div></div><Link className={styles.action} to={PATHS.transactions}>Voir les transactions <span>→</span></Link></section>
 </div>

 <FraudAnalysis/>
 <section className={styles.analysisPanel}><div className={styles.analysisTitle}><div><div className={styles.analysisEyebrow}>TENDANCES DU RISQUE</div><h2>Évolution et points clés</h2></div><span className={styles.chip}>{daily.length} jours · démo</span></div><div className={styles.analysisGrid}><article><span className={styles.analysisIcon}>◎</span><div><span>Jour au taux de revue le plus élevé</span><strong>{reviewPeak.day} · {pct(reviewPeak.review,reviewPeak.total)}</strong><small>{fmt(reviewPeak.review)} revues sur {fmt(reviewPeak.total)} transactions</small></div></article><article><span className={styles.analysisIcon}>↗</span><div><span>Évolution du volume</span><strong>{change===null?'Comparaison indisponible':`${change>=0?'+':''}${change.toLocaleString('fr-FR',{maximumFractionDigits:1})} %`}</strong><small>{change===null?'Aucune période précédente de 7 jours dans le jeu simulé.':'Par rapport aux 3 jours simulés précédents.'}</small></div></article><article><span className={styles.analysisIcon}>≋</span><div><span>Taux de blocage global</span><strong>{pct(blocked,total)}</strong><small>Blocages / transactions analysées sur la période.</small></div></article></div><div className={styles.rateSection}><div className={styles.rateHead}><div><h3>Évolution des taux de revue et de blocage</h3><p>Part des transactions du jour, en pourcentage.</p></div><span className={styles.chip}>Échelle commune · 0 %</span></div><RateChart daily={daily}/><div className={styles.chartFoot}><span><i className={styles.reviewDot}/> En revue &nbsp;&nbsp; <i className={styles.blockDot}/> Bloquées</span><span>Valeurs exactes dans le détail quotidien</span></div></div></section>
 <details className={styles.details}><summary>Détail quotidien des décisions <span>Afficher les données ↓</span></summary><div className={styles.detailsBody}><p>Les taux représentent le nombre de transactions de chaque catégorie divisé par le total du jour.</p><div className={styles.scroll}><table><thead><tr><th>Jour</th><th>Évaluées</th><th>Approuvées</th><th>En revue</th><th>Bloquées</th><th>Taux de revue</th><th>Taux de blocage</th></tr></thead><tbody>{daily.map(d=><tr key={d.day}><th scope="row">{d.day}</th><td>{fmt(d.total)}</td><td>{fmt(d.total-d.review-d.blocked)}</td><td>{fmt(d.review)}</td><td>{fmt(d.blocked)}</td><td>{pct(d.review,d.total)}</td><td>{pct(d.blocked,d.total)}</td></tr>)}</tbody></table></div></div></details>
 <div className={styles.notice} role="note"><b>ⓘ &nbsp; Données de démonstration :</b> tous les chiffres sont fictifs et ne reflètent pas l’activité réelle. Une transaction en revue ne constitue pas une preuve de fraude.</div>
 </main>
}
