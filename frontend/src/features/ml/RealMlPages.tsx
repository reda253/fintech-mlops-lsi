import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { apiRequest } from '@/api/client';
import { PATHS } from '@/app/router/paths';
import styles from './MlPerformancePage.module.css';

type Model = { name?: string; version?: string; algorithm?: string; mode?: string; alpha?: number };
type Performance = { status?: string; source?: string; detail?: string; final_test_evaluation?: Record<string, unknown> | null };
type Projection = { method?: string; view?: string; model_version?: string; warning?: string; points?: Array<{x?: number; y?: number; label?: string; is_fraud?: number}> };
const show = (v: unknown) => typeof v === 'string' || typeof v === 'number' ? String(v) : 'Indisponible';
function metric(value: unknown): string {
  if (typeof value === 'number' && Number.isFinite(value)) return value.toLocaleString('fr-FR', { maximumFractionDigits: 4 });
  if (value && typeof value === 'object' && 'value' in value) return metric((value as {value: unknown}).value);
  return 'Indisponible';
}
export function RealMlPerformancePage() {
  const [model, setModel] = useState<Model | null>(null);
  const [perf, setPerf] = useState<Performance | null>(null);
  const [loaded, setLoaded] = useState(false);
  useEffect(() => {
    let active = true;
    Promise.allSettled([apiRequest<Model>('/ml/model'), apiRequest<Performance>('/ml/performance')]).then(([m,p]) => {
      if (!active) return;
      if (m.status === 'fulfilled' && m.value && typeof m.value === 'object') setModel(m.value);
      if (p.status === 'fulfilled' && p.value && typeof p.value === 'object') setPerf(p.value);
      setLoaded(true);
    });
    return () => { active = false; };
  }, []);
  const real = model?.mode === 'real' && perf?.status === 'ready';
  const evaluation = real ? perf?.final_test_evaluation : null;
  return <main className={styles.page}><header><h1>Intelligence ML</h1><p>Informations transmises par le service ML via la Gateway.</p><Link to={PATHS.mlViz}>Visualisations ML</Link></header>
    {!loaded && <p role="status">Chargement des informations ML…</p>}
    {loaded && !model && <p role="alert">Informations du modèle indisponibles.</p>}
    {model && <section><h2>Modèle servi</h2><dl><dt>Nom</dt><dd>{show(model.name)}</dd><dt>Version</dt><dd>{show(model.version)}</dd><dt>Algorithme</dt><dd>{show(model.algorithm)}</dd><dt>Mode déclaré</dt><dd>{show(model.mode)}</dd><dt>Alpha</dt><dd>{show(model.alpha)}</dd></dl></section>}
    {loaded && <section><h2>Évaluation</h2>{!perf ? <p role="alert">Rapport de performance indisponible.</p> : !real ? <p role="status">Métriques mesurées indisponibles ou modèle en mode démonstration. Aucune métrique illustrative n’est affichée.</p> : <><p>Source : {show(perf.source)} · mesures hors ligne</p><dl>{([['PR-AUC','pr_auc'],['ROC-AUC','roc_auc'],['Score de Brier','brier_score']] as const).map(([label,key])=><div key={key}><dt>{label}</dt><dd>{metric(evaluation?.[key])}</dd></div>)}</dl></>}</section>}
  </main>;
}
export function RealMlVisualisationsPage() {
  const [method, setMethod] = useState('pca');
  const [view, setView] = useState('class');
  const [projection, setProjection] = useState<Projection | null>(null);
  const [state, setState] = useState<'loading'|'error'|'mock'|'ready'>('loading');
  useEffect(() => {
    let active = true; setState('loading'); setProjection(null);
    Promise.all([apiRequest<Model>('/ml/model'), apiRequest<Projection>(`/ml/viz/${method}`, {query:{view}})]).then(([m,p]) => {
      if (!active) return;
      if (m.mode !== 'real') { setState('mock'); return; }
      if (!p || !Array.isArray(p.points)) throw new Error('Invalid projection');
      setProjection(p); setState('ready');
    }).catch(() => { if (active) setState('error'); });
    return () => { active = false; };
  }, [method, view]);
  const points = (projection?.points ?? []).filter((p): p is typeof p & {x:number;y:number} => typeof p.x === 'number' && Number.isFinite(p.x) && typeof p.y === 'number' && Number.isFinite(p.y));
  const bounds = points.reduce((b,p)=>({minX:Math.min(b.minX,p.x),maxX:Math.max(b.maxX,p.x),minY:Math.min(b.minY,p.y),maxY:Math.max(b.maxY,p.y)}), {minX:Infinity,maxX:-Infinity,minY:Infinity,maxY:-Infinity});
  const {minX,maxX,minY,maxY} = bounds;
  return <main className={styles.page}><h1>Visualisations ML</h1><Link to={PATHS.ml}>Retour à Intelligence ML</Link>
    <p><label>Méthode <select value={method} onChange={e=>setMethod(e.target.value)}><option value="pca">PCA</option><option value="tsne">t-SNE</option><option value="umap">UMAP</option></select></label>{' '}
    <label>Vue <select value={view} onChange={e=>setView(e.target.value)}><option value="class">Classe</option><option value="cluster">Groupe</option><option value="outlier">Anomalie</option><option value="error">Erreur</option><option value="uncertainty">Incertitude</option></select></label></p>
    {state === 'loading' && <p role="status">Chargement de la projection…</p>}
    {state === 'error' && <p role="alert">Projection indisponible ou réponse invalide.</p>}
    {state === 'mock' && <p role="status">Le service indique un modèle simulé : aucune projection n’est présentée comme réelle.</p>}
    {state === 'ready' && <section><h2>Projection {method.toUpperCase()}</h2><p>Version : {show(projection?.model_version)} · {points.length} points valides</p>{projection?.warning && <p>{projection.warning}</p>}
      {points.length === 0 ? <p>Aucun point disponible.</p> : <><p>Rouge : fraude signalée · gris : autres points ou statut inconnu</p><svg viewBox="0 0 600 340" role="img" aria-label="Projection des points du modèle" style={{width:'100%',maxWidth:900,background:'#111',borderRadius:12}}>{points.map((p,i)=><circle key={i} cx={20+(p.x-minX)/(maxX-minX || 1)*560} cy={320-(p.y-minY)/(maxY-minY || 1)*300} r="3" fill={p.is_fraud===1?'#ef4444':'#a3a3a3'}><title>{`${p.label ?? 'Sans étiquette'} · ${p.x}, ${p.y}`}</title></circle>)}</svg></>}
    </section>}
  </main>;
}
