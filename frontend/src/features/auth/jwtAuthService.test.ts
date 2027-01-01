import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { apiRequest, setAuthRefreshHandler, setAuthTokenProvider } from '@/api/client';
import { createJwtAuthService } from './authService';
const json = (body: unknown, status = 200) => ({ ok: status >= 200 && status < 300, status, json: async () => body });
const pair = (accessToken: string, refreshToken: string) => ({ accessToken, refreshToken, expiresIn: 900 });
const user = { username: 'analyste', enabled: true, roles: ['ANALYSTE'] };
const calls = (fn: ReturnType<typeof vi.fn>) => fn.mock.calls as unknown as [URL, { headers: Record<string, string>; body?: string }][];
describe('session JWT et renouvellement', () => {
  beforeEach(() => { window.sessionStorage.clear(); window.localStorage.clear(); });
  afterEach(() => { vi.unstubAllGlobals(); setAuthRefreshHandler(null); setAuthTokenProvider(() => null); });
  it('connecte, conserve le refresh en session et efface les jetons à la déconnexion', async () => {
    const fetcher = vi.fn().mockResolvedValueOnce(json(pair('access1','refresh1'))).mockResolvedValueOnce(json(user))
      .mockResolvedValueOnce(json({ok:true})).mockResolvedValueOnce(json({ok:true}));
    vi.stubGlobal('fetch', fetcher);
    const service = createJwtAuthService();
    expect((await service.login({ username:'analyste', password:'test' })).role).toBe('ANALYSTE');
    expect(calls(fetcher)[1]![1].headers.Authorization).toBe('Bearer access1');
    expect(window.sessionStorage.getItem('frl.auth.refresh')).toBe('refresh1');
    expect(window.localStorage.length).toBe(0);
    await apiRequest('/customers');
    expect(calls(fetcher)[2]![1].headers.Authorization).toBe('Bearer access1');
    await service.logout();
    expect(window.sessionStorage.getItem('frl.auth.refresh')).toBeNull();
    expect(await service.restore()).toBeNull();
    await apiRequest('/customers');
    expect(calls(fetcher)[3]![1].headers.Authorization).toBeUndefined();
  });
  it('restaure après actualisation en échangeant le refresh et vérifie le profil', async () => {
    window.sessionStorage.setItem('frl.auth.refresh', 'refresh1');
    const fetcher = vi.fn().mockResolvedValueOnce(json(pair('access2','refresh2'))).mockResolvedValueOnce(json(user));
    vi.stubGlobal('fetch', fetcher);
    const service = createJwtAuthService();
    expect((await service.restore())?.role).toBe('ANALYSTE');
    expect(calls(fetcher)[0]![0].pathname).toContain('/auth/refresh');
    expect(JSON.parse(calls(fetcher)[0]![1].body!)).toEqual({refreshToken:'refresh1'});
    expect(window.sessionStorage.getItem('frl.auth.refresh')).toBe('refresh2');
    expect(calls(fetcher)[1]![1].headers.Authorization).toBe('Bearer access2');
  });
  it('renouvelle une fois après 401 et retente avec le nouveau jeton', async () => {
    const fetcher = vi.fn().mockResolvedValueOnce(json(pair('access1','refresh1'))).mockResolvedValueOnce(json(user))
      .mockResolvedValueOnce(json({},401)).mockResolvedValueOnce(json(pair('access2','refresh2'))).mockResolvedValueOnce(json({id:42}));
    vi.stubGlobal('fetch', fetcher);
    const service=createJwtAuthService(); await service.login({username:'analyste',password:'test'});
    expect(await apiRequest('/customers')).toEqual({id:42});
    expect(calls(fetcher)[3]![0].pathname).toContain('/auth/refresh');
    expect(calls(fetcher)[3]![1].headers.Authorization).toBeUndefined();
    expect(calls(fetcher)[4]![1].headers.Authorization).toBe('Bearer access2');
    expect(window.sessionStorage.getItem('frl.auth.refresh')).toBe('refresh2');
  });
  it('partage un seul renouvellement pour des réponses 401 simultanées', async () => {
    let protectedCalls=0; let refreshCalls=0;
    const fetcher=vi.fn(async (url: URL) => {
      if (url.pathname.endsWith('/auth/login')) return json(pair('access1','refresh1'));
      if (url.pathname.endsWith('/auth/me')) return json(user);
      if (url.pathname.endsWith('/auth/refresh')) { refreshCalls++; await Promise.resolve(); return json(pair('access2','refresh2')); }
      protectedCalls++; return protectedCalls <= 2 ? json({},401) : json({ok:true});
    });
    vi.stubGlobal('fetch',fetcher);
    const service=createJwtAuthService(); await service.login({username:'analyste',password:'test'});
    const results=await Promise.all([apiRequest('/customers'),apiRequest('/transactions')]);
    expect(results).toEqual([{ok:true},{ok:true}]); expect(refreshCalls).toBe(1);
  });
  it('invalide la session si le jeton de renouvellement est refusé', async () => {
    const fetcher=vi.fn().mockResolvedValueOnce(json(pair('access1','refresh1'))).mockResolvedValueOnce(json(user))
      .mockResolvedValueOnce(json({},401)).mockResolvedValueOnce(json({},401));
    vi.stubGlobal('fetch',fetcher);
    const service=createJwtAuthService(); const expired=vi.fn(); service.onExpire?.(expired);
    await service.login({username:'analyste',password:'test'});
    await expect(apiRequest('/customers')).rejects.toMatchObject({status:401});
    expect(expired).toHaveBeenCalledOnce(); expect(window.sessionStorage.length).toBe(0);
    expect(await service.restore()).toBeNull();
  });
  it('ne reconnecte pas après une déconnexion pendant le renouvellement', async () => {
    let finish!: (value: unknown) => void;
    const pending=new Promise(resolve => { finish=resolve; });
    const fetcher=vi.fn().mockResolvedValueOnce(json(pair('access1','refresh1'))).mockResolvedValueOnce(json(user))
      .mockResolvedValueOnce(json({},401)).mockReturnValueOnce(pending);
    vi.stubGlobal('fetch',fetcher);
    const service=createJwtAuthService(); await service.login({username:'analyste',password:'test'});
    const request=apiRequest('/customers'); await vi.waitFor(() => expect(fetcher).toHaveBeenCalledTimes(4));
    await service.logout(); finish(json(pair('access2','refresh2')));
    await expect(request).rejects.toMatchObject({status:401});
    expect(window.sessionStorage.length).toBe(0); expect(await service.restore()).toBeNull();
  });
  it('refuse les comptes sans rôle humain', async () => {
    vi.stubGlobal('fetch',vi.fn().mockResolvedValueOnce(json(pair('a','r'))).mockResolvedValueOnce(json({username:'robot',enabled:true,roles:['SIMULATEUR']})));
    const service=createJwtAuthService();
    await expect(service.login({username:'robot',password:'test'})).rejects.toMatchObject({status:403});
    expect(window.sessionStorage.length).toBe(0);
  });
});
