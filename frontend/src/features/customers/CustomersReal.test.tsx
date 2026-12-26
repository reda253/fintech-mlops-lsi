import { render, screen } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
const mocks = vi.hoisted(() => ({ list: vi.fn(), get: vi.fn(), role: 'ADMIN' as 'ADMIN' | 'ANALYSTE' }));
vi.mock('@/lib/config', () => ({ config: { useMocks: false } }));
vi.mock('@/features/auth/AuthContext', () => ({ useAuth: () => ({ user: { role: mocks.role } }) }));
vi.mock('@/api/customers', () => ({ customersApi: { list: mocks.list, get: mocks.get } }));
import { ClientsPage } from './ClientsPage';
import { ClientDetailPage } from './ClientDetailPage';
const customer = { id:'abc', firstName:'Client', lastName:'FictifTest', gender:'F' as const, birthDate:'1990-01-01', profession:'Test', street:'Rue Test', city:'Testville', state:'CA', zipCode:'90001', cityPopulation:100, latitude:10, longitude:20, cardLast4:'9999', createdAt:'2026-01-01', updatedAt:'2026-01-01' };
describe('Clients en mode réel', () => {
  beforeEach(() => { vi.clearAllMocks(); mocks.role = 'ADMIN'; });
  it('affiche le client renvoyé par le service', async () => {
    mocks.list.mockResolvedValue({items:[customer],total:1,page:1,pageSize:10});
    render(<MemoryRouter><ClientsPage /></MemoryRouter>);
    expect(await screen.findByText('Client FictifTest')).toBeInTheDocument();
    expect(screen.getByText('1 clients')).toBeInTheDocument();
  });
  it('affiche une erreur et non la liste fictive si le service échoue', async () => {
    mocks.list.mockRejectedValue(new Error('service unavailable'));
    render(<MemoryRouter><ClientsPage /></MemoryRouter>);
    expect(await screen.findByRole('alert')).toHaveTextContent('Impossible de charger les clients');
    expect(screen.queryByText('Emily Carter')).not.toBeInTheDocument();
    expect(screen.getByText('Nombre de clients indisponible')).toBeInTheDocument();
  });
  it('ne propose pas la création à un Analyste', async () => {
    mocks.role = 'ANALYSTE'; mocks.list.mockResolvedValue({items:[],total:0,page:1,pageSize:10});
    render(<MemoryRouter><ClientsPage /></MemoryRouter>);
    await screen.findByText('Aucun client ne correspond à votre recherche.');
    expect(screen.queryByRole('link', {name:/Nouveau client/})).not.toBeInTheDocument();
  });
  it('affiche la fiche réelle sans historique fictif', async () => {
    mocks.get.mockResolvedValue({customer, stats:{}, transactions:[]});
    render(<MemoryRouter initialEntries={['/clients/abc']}><Routes><Route path="/clients/:id" element={<ClientDetailPage />} /></Routes></MemoryRouter>);
    expect(await screen.findByRole('heading', {name:'Client FictifTest'})).toBeInTheDocument();
    expect(screen.getByText(/indicateurs de cette fiche ne sont pas encore raccordés/)).toBeInTheDocument();
    expect(screen.queryByText('Dernière décision : BLOQUÉE')).not.toBeInTheDocument();
  });
  it('ne remplace pas une fiche introuvable par un client fictif', async () => {
    mocks.get.mockRejectedValue(new Error('not found'));
    render(<MemoryRouter initialEntries={['/clients/absent']}><Routes><Route path="/clients/:id" element={<ClientDetailPage />} /></Routes></MemoryRouter>);
    expect(await screen.findByRole('alert')).toHaveTextContent('Impossible de charger ce client');
    expect(screen.queryByText('Emily Carter')).not.toBeInTheDocument();
  });
});
