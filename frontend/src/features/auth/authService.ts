import { ApiError } from '@/api/errors';
import { apiRequest, setAuthRefreshHandler, setAuthTokenProvider } from '@/api/client';
import { findDemoAccount, toPublicUser } from '@/mocks/data/demoUsers';
import type { AuthUser, Credentials } from '@/types/auth';

/**
 * Abstraction d'authentification. Le reste de l'application ne dépend que de cette interface.
 *
 * - `demo` (Lot 1) : comptes fictifs en mémoire, AUCUN jeton.
 * - `jwt` (futur) : POST /api/v1/auth/login, /refresh, GET /auth/me. La stratégie de stockage
 *   (access token en mémoire, refresh token en cookie HttpOnly ?) reste à valider avec P1.
 */
export interface AuthService {
  login(credentials: Credentials): Promise<AuthUser>;
  logout(): Promise<void>;
  /** Restaure une session existante au chargement de la page. */
  restore(): Promise<AuthUser | null>;
  onExpire?(listener: () => void): () => void;
}

const DEMO_SESSION_KEY = 'frl.demo.session';

/** Latence simulée pour exercer les états de chargement. */
const delay = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

export function createDemoAuthService(latencyMs = 450): AuthService {
  return {
    async login({ username, password }) {
      await delay(latencyMs);
      const account = findDemoAccount(username);
      if (!account || account.password !== password) throw new ApiError(401, 'Identifiants invalides');
      // Seul l'identifiant public est conservé pour survivre à un rechargement (pas de secret).
      window.sessionStorage.setItem(DEMO_SESSION_KEY, account.username);
      return toPublicUser(account);
    },
    async logout() {
      window.sessionStorage.removeItem(DEMO_SESSION_KEY);
    },
    async restore() {
      const username = window.sessionStorage.getItem(DEMO_SESSION_KEY);
      const account = username ? findDemoAccount(username) : undefined;
      return account ? toPublicUser(account) : null;
    },
  };
}

/** Compromis de démonstration : access token en mémoire, refresh token en sessionStorage. */
export function createJwtAuthService(): AuthService {
  const refreshKey = 'frl.auth.refresh';
  let token: string | null = null;
  let currentUser: AuthUser | null = null;
  let epoch = 0;
  let inFlight: Promise<boolean> | null = null;
  const listeners = new Set<() => void>();
  setAuthTokenProvider(() => token);
  const clearSession = () => {
    epoch += 1;
    token = null;
    currentUser = null;
    window.sessionStorage.removeItem(refreshKey);
  };
  const notifyExpired = () => { clearSession(); listeners.forEach((listener) => listener()); };
  type TokenPair = { accessToken: string; refreshToken: string; expiresIn: number };
  const acceptPair = (pair: TokenPair) => {
    if (typeof pair.accessToken !== 'string' || !pair.accessToken ||
        typeof pair.refreshToken !== 'string' || !pair.refreshToken ||
        !Number.isFinite(pair.expiresIn) || pair.expiresIn <= 0) throw new ApiError(502);
    window.sessionStorage.setItem(refreshKey, pair.refreshToken);
    token = pair.accessToken;
  };
  const refresh = async (failedToken?: string): Promise<boolean> => {
    if (failedToken && token && token !== failedToken) return true;
    if (inFlight) return inFlight;
    const refreshToken = window.sessionStorage.getItem(refreshKey);
    if (!refreshToken) return false;
    const startEpoch = epoch;
    const operation = (async () => {
      try {
        const pair = await apiRequest<TokenPair>('/auth/refresh', { method: 'POST', body: { refreshToken } });
        if (epoch !== startEpoch) return false;
        acceptPair(pair);
        return true;
      } catch (error) {
        if (epoch === startEpoch && error instanceof ApiError && (error.status === 401 || error.status === 403)) notifyExpired();
        throw error;
      }
    })();
    inFlight = operation;
    try { return await operation; } finally { if (inFlight === operation) inFlight = null; }
  };
  setAuthRefreshHandler((failedToken) => refresh(failedToken));
  const profile = async (): Promise<AuthUser> => {
    const user = await apiRequest<{ username: string; roles: string[]; enabled: boolean }>('/auth/me');
    if (!user.enabled || typeof user.username !== 'string' || !user.username || !Array.isArray(user.roles)) throw new ApiError(403);
    const role = user.roles.includes('ADMIN') ? 'ADMIN' : user.roles.includes('ANALYSTE') ? 'ANALYSTE' : null;
    if (!role) throw new ApiError(403);
    return { username: user.username, displayName: user.username, initials: user.username.slice(0, 2).toUpperCase(), role };
  };
  return {
    async login(credentials) {
      clearSession();
      const startEpoch = epoch;
      try {
        const pair = await apiRequest<TokenPair>('/auth/login', { method: 'POST', body: credentials });
        if (epoch !== startEpoch) throw new ApiError(401);
        acceptPair(pair);
        const user = await profile();
        if (epoch !== startEpoch) throw new ApiError(401);
        currentUser = user;
        return user;
      } catch (error) { if (epoch === startEpoch) clearSession(); throw error; }
    },
    async logout() { clearSession(); },
    async restore() {
      if (currentUser && token) return currentUser;
      if (!window.sessionStorage.getItem(refreshKey)) return null;
      const startEpoch = epoch;
      try {
        if (!await refresh()) return null;
        const user = await profile();
        if (epoch !== startEpoch) return null;
        currentUser = user;
        return user;
      } catch (error) {
        if (epoch === startEpoch && error instanceof ApiError && (error.status === 401 || error.status === 403)) clearSession();
        throw error;
      }
    },
    onExpire(listener) { listeners.add(listener); return () => { listeners.delete(listener); }; },
  };
}
