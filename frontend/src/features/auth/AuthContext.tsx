import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import type { AuthUser, Credentials } from '@/types/auth';
import type { AuthService } from './authService';

export type AuthStatus = 'loading' | 'authenticated' | 'anonymous';

interface AuthContextValue {
  status: AuthStatus;
  user: AuthUser | null;
  login: (credentials: Credentials) => Promise<AuthUser>;
  logout: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

interface AuthProviderProps {
  service: AuthService;
  children: ReactNode;
  clearData?: () => void;
}

export function AuthProvider({ service, children, clearData }: AuthProviderProps) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [status, setStatus] = useState<AuthStatus>('loading');

  useEffect(() => {
    let cancelled = false;
    service
      .restore()
      .then((restored) => {
        if (cancelled) return;
        setUser(restored);
        setStatus(restored ? 'authenticated' : 'anonymous');
      })
      .catch(() => {
        if (!cancelled) setStatus('anonymous');
      });
    return () => {
      cancelled = true;
    };
  }, [service]);

  useEffect(() => service.onExpire?.(() => {
    clearData?.();
    setUser(null);
    setStatus('anonymous');
  }), [service, clearData]);

  const login = useCallback(
    async (credentials: Credentials) => {
      clearData?.();
      const next = await service.login(credentials);
      setUser(next);
      setStatus('authenticated');
      return next;
    },
    [service, clearData],
  );

  const logout = useCallback(async () => {
    await service.logout();
    clearData?.();
    setUser(null);
    setStatus('anonymous');
  }, [service, clearData]);

  const value = useMemo(() => ({ status, user, login, logout }), [status, user, login, logout]);
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth doit être utilisé dans <AuthProvider>.');
  return ctx;
}
