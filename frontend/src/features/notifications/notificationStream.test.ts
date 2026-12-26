import { afterEach, describe, expect, it, vi } from 'vitest';
import type { FetchEventSourceInit } from '@microsoft/fetch-event-source';
const mocks=vi.hoisted(()=>({start:vi.fn()}));
vi.mock('@microsoft/fetch-event-source',()=>({fetchEventSource:mocks.start}));
import { subscribeNotifications } from './notificationStream';

afterEach(()=>{vi.clearAllMocks();});
describe('flux de notifications',()=>{
 it('utilise le flux authentifié, réagit aux notifications et interrompt à la fermeture',async()=>{
  mocks.start.mockImplementation(()=>new Promise(()=>{}));
  const event=vi.fn(),state=vi.fn(); const stop=subscribeNotifications(event,state);
  const [url,options]=mocks.start.mock.calls[0] as [string,FetchEventSourceInit];
  expect(url).toContain('/notifications/stream'); expect(url).not.toContain('token');
  expect(options.fetch).toBeTypeOf('function'); expect(options.signal?.aborted).toBe(false);
  await options.onopen?.(new Response(null,{status:200,headers:{'content-type':'text/event-stream'}}));
  expect(state).toHaveBeenCalledWith('connected');
  options.onmessage?.({id:'1',event:'notification',data:'{}',retry:undefined});
  expect(event).toHaveBeenCalledOnce(); stop(); expect(options.signal?.aborted).toBe(true);
 });
 it('signale une reconnexion sur une interruption',()=>{
  mocks.start.mockImplementation(()=>new Promise(()=>{})); const state=vi.fn(); const stop=subscribeNotifications(vi.fn(),state);
  const options=mocks.start.mock.calls[0]![1] as FetchEventSourceInit;
  expect(options.onerror?.(new Error('offline'))).toBeGreaterThan(0);
  expect(state).toHaveBeenCalledWith('retrying'); stop();
 });
});
