import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { apiRequest } from '@/api/client';
import { PATHS } from '@/app/router/paths';
import styles from './InvestigationPage.module.css';
import luxe from '@/features/dashboard/PagesLuxe.module.css';

type Transaction = { id:string; transNum?:string; customerId?:string; cardLast4?:string; transDateTime?:string; amount?:number; category?:string; merchant?:string; status?:string; risk?: {decision?:string;reason?:string} | null };
type Assessment = { transactionId:string; decision?:string; reason?:string; fraudProbability?:number|null; predictionSet?:number[]|null; uncertainty?:number|null; modelVersion?:string|null; assessedAt?:string; reviewId?:string|null };
const display=(v:unknown)=>typeof v==='string' || (typeof v==='number' && Number.isFinite(v)) ? String(v) : 'Indisponible';
export function RealInvestigationPage() {
  const {transactionId} = useParams();
  const [transaction,setTransaction]=useState<Transaction|null>(null);
  const [assessment,setAssessment]=useState<Assessment|null>(null);
  const [loading,setLoading]=useState(false);
  const [failed,setFailed]=useState(false);
  const [riskFailed,setRiskFailed]=useState(false);
  useEffect(()=>{
    let active=true;
    setTransaction(null); setAssessment(null); setFailed(false); setRiskFailed(false);
    if (!transactionId) { setLoading(false); return ()=>{active=false;}; }
    setLoading(true);
    const encoded=encodeURIComponent(transactionId);
    apiRequest<unknown>(`/transactions/${encoded}`).then(raw=>{
      if (!raw || typeof raw!=='object' || (raw as Transaction).id!==transactionId) throw new Error('Invalid transaction');
      if (active) setTransaction(raw as Transaction);
    }).catch(()=>{if(active)setFailed(true);}).finally(()=>{if(active)setLoading(false);});
    apiRequest<unknown>(`/risk/assessments/${encoded}`).then(raw=>{
      if (!raw || typeof raw!=='object' || (raw as Assessment).transactionId!==transactionId) throw new Error('Invalid assessment');
      if(active)setAssessment(raw as Assessment);
    }).catch(()=>{if(active)setRiskFailed(true);});
    return ()=>{active=false;};
  },[transactionId]);
  return <main className={`${styles.page} ${luxe.page}`}><div className={luxe.heading}><div><span className={luxe.eyebrow}>ANALYSE / TRANSACTION</span><h1>Investigation</h1><p>Données fournies par les services Transaction et Risk.</p></div><Link to={PATHS.transactions}>Retour aux transactions</Link></div>
    {!transactionId && <section className={luxe.panel}><p>Sélectionnez une transaction depuis la liste pour consulter son analyse.</p><Link to={PATHS.transactions}>Voir les transactions</Link></section>}
    {loading && <p role="status">Chargement de la transaction…</p>}
    {failed && <p role="alert">Impossible de charger cette transaction.</p>}
    {transaction && <section className={luxe.panel}><h2>Transaction</h2><dl>
      <dt>Référence</dt><dd>{display(transaction.transNum)}</dd><dt>Statut</dt><dd>{display(transaction.status)}</dd>
      <dt>Date</dt><dd>{display(transaction.transDateTime)}</dd><dt>Montant</dt><dd>{display(transaction.amount)}</dd>
      <dt>Commerçant</dt><dd>{display(transaction.merchant)}</dd><dt>Catégorie</dt><dd>{display(transaction.category)}</dd>
      <dt>Carte</dt><dd>{transaction.cardLast4 ? `•••• ${transaction.cardLast4}` : 'Indisponible'}</dd>
      <dt>Client</dt><dd>{transaction.customerId ? <Link to={PATHS.client(encodeURIComponent(transaction.customerId))}>{transaction.customerId}</Link> : 'Indisponible'}</dd>
    </dl></section>}
    {transactionId && <section className={luxe.panel}><h2>Évaluation Risk</h2>
      {riskFailed && <p role="status">Évaluation indisponible ou non encore produite.</p>}
      {!assessment && !riskFailed && <p role="status">Chargement de l’évaluation…</p>}
      {assessment && <dl><dt>Décision automatique</dt><dd>{display(assessment.decision)}</dd><dt>Motif</dt><dd>{display(assessment.reason)}</dd><dt>Probabilité de fraude</dt><dd>{display(assessment.fraudProbability)}</dd><dt>Ensemble de prédiction</dt><dd>{Array.isArray(assessment.predictionSet) ? `[${assessment.predictionSet.join(', ')}]` : 'Indisponible'}</dd><dt>Incertitude</dt><dd>{display(assessment.uncertainty)}</dd><dt>Version du modèle</dt><dd>{display(assessment.modelVersion)}</dd><dt>Évaluée le</dt><dd>{display(assessment.assessedAt)}</dd></dl>}
      {assessment?.reviewId && <p>Revue associée : {assessment.reviewId}. Les décisions sont réservées à l’analyste dans l’espace Revues.</p>}
    </section>}
  </main>;
}
