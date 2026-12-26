import { fetchEventSource } from '@microsoft/fetch-event-source';
import { fetchAuthenticatedEventStream } from '@/api/client';
import { config } from '@/lib/config';

export type StreamState = 'connecting' | 'connected' | 'retrying' | 'unavailable';
class PermanentStreamError extends Error {}

/** Connecte le flux sans exposer les jetons dans l'URL. Aucun événement n'est conservé localement. */
export function subscribeNotifications(onNotification: () => void, onState: (state: StreamState) => void): () => void {
  const controller = new AbortController();
  let attempts = 0;
  onState('connecting');
  void fetchEventSource(`${config.apiBaseUrl}/notifications/stream`, {
    signal: controller.signal,
    openWhenHidden: true,
    fetch: fetchAuthenticatedEventStream,
    headers: { Accept: 'text/event-stream' },
    async onopen(response) {
      if (response.ok && response.headers.get('content-type')?.toLowerCase().startsWith('text/event-stream')) {
        attempts = 0; onState('connected'); return;
      }
      if ([400, 401, 403, 404].includes(response.status) || (response.ok && !response.headers.get('content-type')?.toLowerCase().startsWith('text/event-stream'))) throw new PermanentStreamError();
      throw new Error('Flux indisponible');
    },
    onmessage(event) { if (event.event === 'notification' && event.data) onNotification(); },
    onclose() { throw new Error('Flux interrompu'); },
    onerror(error) {
      if (controller.signal.aborted) throw error;
      if (error instanceof PermanentStreamError) { onState('unavailable'); throw error; }
      onState('retrying'); attempts += 1;
      return Math.min(30000, 1000 * 2 ** Math.min(attempts, 5));
    },
  }).catch(() => { if (!controller.signal.aborted) onState('unavailable'); });
  return () => controller.abort();
}
