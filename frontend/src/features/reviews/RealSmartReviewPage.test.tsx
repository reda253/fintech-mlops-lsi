import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { apiRequest } from '@/api/client';
import { ApiError } from '@/api/errors';
import { RealSmartReviewPage } from './RealSmartReviewPage';
vi.mock('@/api/client', () => ({ apiRequest: vi.fn() }));
const row = { id:'review-123',transactionId:'transaction-123',status:'OUVERTE',version:3,openedAt:'2026-01-01T10:00:00Z',assessment:{reason:'MODELE_INCERTAIN',fraudProbability:0.5,predictionSet:[0,1],uncertainty:0.7},transaction:{transNum:'t-123',amount:100,category:'grocery_pos'},finalDecision:null };
const result = {content:[row],page:{totalElements:1,totalPages:1}};
afterEach(() => { vi.resetAllMocks(); vi.restoreAllMocks(); });
describe('Smart Review réelle', () => {
  it('affiche la revue reçue du service et la pagination', async () => {
    vi.mocked(apiRequest).mockResolvedValue(result);
    render(<RealSmartReviewPage/>);
    expect(await screen.findByText('MODELE_INCERTAIN')).toBeTruthy();
    expect(screen.getByText('t-123')).toBeTruthy();
    expect(apiRequest).toHaveBeenCalledWith('/risk/reviews', {query:{status:'OUVERTE',page:0,size:20,sort:'openedAt,asc'}});
  });
  it('envoie la décision confirmée avec la version reçue', async () => {
    vi.spyOn(window,'confirm').mockReturnValue(true);
    vi.mocked(apiRequest).mockResolvedValueOnce(result).mockResolvedValueOnce({...row,status:'TRAITEE'}).mockResolvedValueOnce({content:[],page:{totalElements:0,totalPages:0}});
    render(<RealSmartReviewPage/>);
    fireEvent.click(await screen.findByRole('button',{name:'Consulter'}));
    fireEvent.change(screen.getByLabelText('Commentaire'),{target:{value:'Vérifié'}});
    fireEvent.click(screen.getByRole('button',{name:'Approuver'}));
    await waitFor(()=>expect(apiRequest).toHaveBeenCalledWith('/risk/reviews/review-123/decision',{method:'POST',body:{decision:'APPROUVER',comment:'Vérifié',version:3}}));
    expect(await screen.findByText(/Décision enregistrée/)).toBeTruthy();
  });
  it('ne transmet rien si la confirmation est refusée', async () => {
    vi.spyOn(window,'confirm').mockReturnValue(false); vi.mocked(apiRequest).mockResolvedValue(result);
    render(<RealSmartReviewPage/>); fireEvent.click(await screen.findByRole('button',{name:'Consulter'}));
    fireEvent.click(screen.getByRole('button',{name:'Bloquer'})); expect(apiRequest).toHaveBeenCalledTimes(1);
  });
  it('signale un conflit 409 et retire la décision obsolète', async () => {
    vi.spyOn(window,'confirm').mockReturnValue(true); vi.mocked(apiRequest).mockResolvedValueOnce(result).mockRejectedValueOnce(new ApiError(409));
    render(<RealSmartReviewPage/>); fireEvent.click(await screen.findByRole('button',{name:'Consulter'}));
    fireEvent.click(screen.getByRole('button',{name:'Bloquer'}));
    expect((await screen.findByRole('alert')).textContent).toContain('déjà été traitée');
    expect(screen.queryByRole('button',{name:'Bloquer'})).toBeNull();
  });
  it('ne remplace pas une erreur par des données simulées', async () => {
    vi.mocked(apiRequest).mockRejectedValue(new Error('offline')); render(<RealSmartReviewPage/>);
    expect((await screen.findByRole('alert')).textContent).toContain('Impossible de charger');
    expect(screen.queryByText('t-123')).toBeNull();
  });
});
