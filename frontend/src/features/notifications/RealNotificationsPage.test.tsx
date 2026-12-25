import { afterEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { apiRequest } from '@/api/client';
import { RealNotificationsPage } from './RealNotificationsPage';
vi.mock('@/api/client', () => ({ apiRequest: vi.fn() }));
vi.mock('./notificationStream', () => ({ subscribeNotifications: (_event: () => void, state: (value: string) => void) => { state('unavailable'); return () => {}; } }));
const row = {id:'notification-1',type:'REVUE',transactionId:'transaction-1',message:'Transaction envoyée en revue',read:false,createdAt:'2026-01-01T10:00:00Z'};
const page = {content:[row],page:{totalElements:1,totalPages:1}};
afterEach(() => vi.resetAllMocks());
describe('notifications réelles', () => {
  it('affiche uniquement les notifications renvoyées par le service', async () => {
    vi.mocked(apiRequest).mockResolvedValue(page); render(<RealNotificationsPage/>);
    expect(await screen.findByText('Transaction envoyée en revue')).toBeTruthy();
    expect(apiRequest).toHaveBeenCalledWith('/notifications',{query:{page:0,size:20,unreadOnly:false,type:undefined}});
    expect(screen.getByText(/Flux temps réel indisponible/)).toBeTruthy();
  });
  it('marque une notification lue par PATCH puis actualise', async () => {
    vi.mocked(apiRequest).mockResolvedValueOnce(page).mockResolvedValueOnce(undefined).mockResolvedValueOnce({content:[{...row,read:true}],page:page.page});
    render(<RealNotificationsPage/>); fireEvent.click(await screen.findByRole('button',{name:'Marquer comme lu'}));
    await waitFor(() => expect(apiRequest).toHaveBeenCalledWith('/notifications/notification-1/read',{method:'PATCH'}));
    expect(await screen.findByText('Lu')).toBeTruthy();
  });
  it('signale une erreur sans inventer de données', async () => {
    vi.mocked(apiRequest).mockRejectedValue(new Error('offline')); render(<RealNotificationsPage/>);
    expect((await screen.findByRole('alert')).textContent).toContain('Impossible de charger');
    expect(screen.queryByText('Transaction envoyée en revue')).toBeNull();
  });
});
