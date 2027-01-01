import { afterEach, describe, expect, it, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { RealDashboard } from './RealDashboard';
import { apiRequest } from '@/api/client';
vi.mock('@/api/client', () => ({ apiRequest: vi.fn() }));
afterEach(() => vi.resetAllMocks());
describe('tableau de bord Risk réel', () => {
  it('affiche les comptes fournis par Risk', async () => {
    vi.mocked(apiRequest).mockResolvedValue({total:10,approved:7,blocked:1,review:2,openReviews:2});
    render(<MemoryRouter><RealDashboard /></MemoryRouter>);
    expect(await screen.findByText('Transactions évaluées')).toBeTruthy();
    expect(screen.getByText('70 %', {exact:false})).toBeTruthy();
    expect(apiRequest).toHaveBeenCalledWith('/risk/stats');
  });
  it('ne remplace pas une erreur par des chiffres fictifs', async () => {
    vi.mocked(apiRequest).mockRejectedValue(new Error('unavailable'));
    render(<MemoryRouter><RealDashboard /></MemoryRouter>);
    await waitFor(() => expect(screen.getByRole('alert').textContent).toContain('indisponibles'));
    expect(screen.queryByText('Transactions évaluées')).toBeNull();
  });
});
