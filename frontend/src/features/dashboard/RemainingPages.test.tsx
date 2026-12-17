import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { UsersPage, AuditPage, MonitoringPage, GrafanaPage } from './RemainingPages';

describe('pages P5 en mode démonstration', () => {
  it('filtre les comptes et ajoute un compte uniquement en mémoire', async () => {
    const user = userEvent.setup();
    render(<MemoryRouter><UsersPage /></MemoryRouter>);
    expect(screen.getByText(/changements ne créent pas de compte réel/)).toBeInTheDocument();
    await user.click(screen.getByRole('button', {name:'ADMIN'}));
    expect(screen.getByText('admin')).toBeInTheDocument();
    expect(screen.queryByText('analyste1')).not.toBeInTheDocument();
    await user.click(screen.getByRole('button', {name:'Tous'}));
    await user.click(screen.getByRole('button', {name:/Nouvel utilisateur/}));
    await user.type(screen.getByLabelText('Nom d’utilisateur'), 'analyste-test');
    await user.click(screen.getByRole('button', {name:'Ajouter en démo'}));
    expect(screen.getByText('analyste-test')).toBeInTheDocument();
  });
  it('filtre les événements fictifs', async () => {
    const user = userEvent.setup();
    render(<MemoryRouter><AuditPage /></MemoryRouter>);
    await user.type(screen.getByLabelText('Rechercher'), 'login.failed');
    await user.click(screen.getByRole('button', {name:'Appliquer'}));
    expect(screen.getByRole('button', {name:'auth.login.failed'})).toBeInTheDocument();
    expect(screen.queryByRole('button', {name:'review.completed'})).not.toBeInTheDocument();
  });
  it('identifie le monitoring simulé', () => {
    render(<MemoryRouter><MonitoringPage /></MemoryRouter>);
    expect(screen.getByText(/Aucune métrique de cette page/)).toBeInTheDocument();
  });
  it('présente les neuf tableaux Grafana', () => {
    render(<MemoryRouter><GrafanaPage /></MemoryRouter>);
    expect(screen.getByRole('heading', {name:'Santé du système'})).toBeInTheDocument();
    expect(screen.getByRole('heading', {name:'Erreurs et alertes'})).toBeInTheDocument();
  });
});
