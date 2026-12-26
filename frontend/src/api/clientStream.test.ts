import { afterEach, describe, expect, it, vi } from 'vitest';
import { fetchAuthenticatedEventStream, setAuthRefreshHandler, setAuthTokenProvider } from './client';
afterEach(()=>{setAuthTokenProvider(()=>null);setAuthRefreshHandler(null);vi.unstubAllGlobals();});
describe('authentification du flux SSE',()=>{
 it('envoie Bearer dans l’en-tête et renouvelle après 401',async()=>{
  let token='ancien-jeton-test'; setAuthTokenProvider(()=>token);
  setAuthRefreshHandler(async(failed)=>{expect(failed).toBe('ancien-jeton-test');token='nouveau-jeton-test';return true;});
  const fetchMock=vi.fn().mockResolvedValueOnce(new Response(null,{status:401})).mockResolvedValueOnce(new Response(null,{status:200}));
  vi.stubGlobal('fetch',fetchMock); await fetchAuthenticatedEventStream('/api/v1/notifications/stream');
  expect(new Headers(fetchMock.mock.calls[0]![1].headers).get('Authorization')).toBe('Bearer ancien-jeton-test');
  expect(new Headers(fetchMock.mock.calls[1]![1].headers).get('Authorization')).toBe('Bearer nouveau-jeton-test');
  expect(fetchMock.mock.calls[0]![0]).not.toContain('jeton');
 });
});
