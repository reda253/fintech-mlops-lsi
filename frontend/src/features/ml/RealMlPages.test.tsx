import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
const mock = vi.hoisted(() => ({ request: vi.fn() }));
vi.mock('@/api/client', () => ({ apiRequest: mock.request }));
import { RealMlPerformancePage, RealMlVisualisationsPage } from './RealMlPages';

describe('Raccordement ML sans valeurs de secours fictives', () => {
  beforeEach(() => { mock.request.mockReset(); });
  it('affiche les mesures renvoyées par un modèle réel', async () => {
    mock.request.mockImplementation((path: string) => Promise.resolve(path === '/ml/model' ? { name: 'modèle', mode: 'real' } : { status: 'ready', source: 'mlflow_run', final_test_evaluation: { pr_auc: { value: 0.73 } } }));
    render(<MemoryRouter><RealMlPerformancePage /></MemoryRouter>);
    expect(await screen.findByText('0,73')).toBeInTheDocument();
    expect(mock.request).toHaveBeenCalledWith('/ml/performance');
  });
  it('ne présente pas des métriques de démonstration comme mesurées', async () => {
    mock.request.mockImplementation((path: string) => Promise.resolve(path === '/ml/model' ? { mode: 'mock' } : { status: 'demo', final_test_evaluation: { pr_auc: { value: 0.99 } } }));
    render(<MemoryRouter><RealMlPerformancePage /></MemoryRouter>);
    expect(await screen.findByText(/Aucune métrique illustrative/)).toBeInTheDocument();
    expect(screen.queryByText('0,99')).not.toBeInTheDocument();
  });
  it('affiche les points fournis et ne crée pas de données de secours', async () => {
    mock.request.mockImplementation((path: string) => Promise.resolve(path === '/ml/model' ? {mode:'real'} : {points:[{x:1,y:2,is_fraud:1}], model_version:'v1'}));
    render(<MemoryRouter><RealMlVisualisationsPage /></MemoryRouter>);
    expect(await screen.findByText(/1 points valides/)).toBeInTheDocument();
    expect(screen.getByRole('img', {name: /Projection des points/})).toBeInTheDocument();
  });
  it('ne montre pas de projection quand le service est indisponible', async () => {
    mock.request.mockImplementation(async (path: string) => { if (path === '/ml/model') return {mode:'real'}; throw new Error('offline'); });
    render(<MemoryRouter><RealMlVisualisationsPage /></MemoryRouter>);
    expect(await screen.findByRole('alert')).toHaveTextContent('Projection indisponible');
    expect(screen.queryByRole('img')).not.toBeInTheDocument();
  });
});
