import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
const mocks = vi.hoisted(() => ({ list: vi.fn() }));
vi.mock('@/lib/config', () => ({ config: { useMocks: false } }));
vi.mock('@/api/transactions', () => ({ transactionsApi: { list: mocks.list } }));
import { TransactionsPage } from './TransactionsPage';
describe('Transactions en mode réel', () => {
  beforeEach(() => vi.clearAllMocks());
  it('affiche les données retournées par le service', async () => {
    mocks.list.mockResolvedValue({items:[{id:'test-1',transNum:'reference-test',transDateTime:'2026-01-01T12:00:00Z',amount:45,category:'home',merchant:'Commerce fictif',cardLast4:'1234',status:'EN_ATTENTE'}],total:1,page:1,pageSize:10});
    render(<MemoryRouter><TransactionsPage /></MemoryRouter>);
    expect(await screen.findByText('reference-test')).toBeInTheDocument();
    expect(screen.getByText('Commerce fictif')).toBeInTheDocument();
  });
  it('affiche un état vide sans transaction simulée', async () => {
    mocks.list.mockResolvedValue({items:[],total:0,page:1,pageSize:10});
    render(<MemoryRouter><TransactionsPage /></MemoryRouter>);
    expect(await screen.findByText('Aucune transaction disponible.')).toBeInTheDocument();
    expect(screen.queryByText('125 840 transactions')).not.toBeInTheDocument();
  });
  it('signale une erreur sans utiliser de données de démonstration', async () => {
    mocks.list.mockRejectedValue(new Error('unavailable'));
    render(<MemoryRouter><TransactionsPage /></MemoryRouter>);
    expect(await screen.findByRole('alert')).toHaveTextContent('Impossible de charger les transactions');
    expect(screen.getByText('Nombre indisponible')).toBeInTheDocument();
  });
});
