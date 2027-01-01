import { config } from '@/lib/config';
import { ApiError } from './errors';

type TokenProvider = () => string | null;
type RefreshHandler = (failedToken: string) => Promise<boolean>;
let tokenProvider: TokenProvider = () => null;
let refreshHandler: RefreshHandler | null = null;
export function setAuthTokenProvider(provider: TokenProvider): void { tokenProvider = provider; }
export function setAuthRefreshHandler(handler: RefreshHandler | null): void { refreshHandler = handler; }

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  query?: Record<string, string | number | boolean | undefined>;
  signal?: AbortSignal;
}

export async function apiRequest<T>(path: string, opts: RequestOptions = {}): Promise<T> {
  const url = new URL(`${config.apiBaseUrl}${path}`, window.location.origin);
  for (const [key, value] of Object.entries(opts.query ?? {})) {
    if (value !== undefined) url.searchParams.set(key, String(value));
  }
  const request = async (token: string | null): Promise<Response> => {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (token) headers.Authorization = `Bearer ${token}`;
    if (opts.body !== undefined) headers['Content-Type'] = 'application/json';
    try {
      return await fetch(url, { method: opts.method ?? 'GET', headers,
        body: opts.body !== undefined ? JSON.stringify(opts.body) : undefined, signal: opts.signal });
    } catch {
      throw new ApiError(0, 'Erreur réseau');
    }
  };
  // Les endpoints publics ne doivent pas recevoir un Bearer expiré.
  const originalToken = path === '/auth/login' || path === '/auth/refresh' ? null : tokenProvider();
  let response = await request(originalToken);
  if (response.status === 401 && originalToken && refreshHandler &&
      path !== '/auth/login' && path !== '/auth/refresh' && !opts.signal?.aborted) {
    if (await refreshHandler(originalToken)) response = await request(tokenProvider());
  }
  if (!response.ok) throw new ApiError(response.status);
  return (response.status === 204 ? undefined : await response.json()) as T;
}

/** SSE utilise le même jeton Bearer et la même rotation que les requêtes JSON. */
export async function fetchAuthenticatedEventStream(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  const originalToken = tokenProvider();
  const request = (token: string | null) => {
    const headers = new Headers(init?.headers);
    if (token) headers.set('Authorization', `Bearer ${token}`);
    else headers.delete('Authorization');
    return fetch(input, { ...init, headers });
  };
  let response = await request(originalToken);
  if (response.status === 401 && originalToken && refreshHandler && !init?.signal?.aborted) {
    if (await refreshHandler(originalToken) && !init?.signal?.aborted) response = await request(tokenProvider());
  }
  return response;
}
