import { config } from '@/lib/config';
/**
 * Compteurs affichés dans la sidebar et la topbar (revues ouvertes, notifications non lues).
 * Lot 1 : valeurs fictives des maquettes. Lot 5 : alimentés par /risk/reviews et le flux SSE.
 */
export interface ShellCounters {
  openReviews: number | undefined;
  unreadNotifications: number | undefined;
}

export function useShellCounters(): ShellCounters {
  return config.useMocks ? { openReviews: 38, unreadNotifications: 5 } : { openReviews: undefined, unreadNotifications: undefined };
}
