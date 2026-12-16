import { afterEach, expect, test, vi } from 'vitest';
import { act, cleanup, renderHook } from '@testing-library/react';
import { imageForStation } from '../src/assets/stations';
import { pollDelay, usePoll, useResource } from '../src/hooks/data';
import { AuthProvider } from '../src/app/auth';
import levent from '../src/assets/stations/levent-hotel.jpg';
import moda from '../src/assets/stations/moda-coast.webp';
import mall from '../src/assets/stations/atasehir-mall.jpg';
import fallback from '../src/assets/stations/default-station.webp';

afterEach(() => { cleanup(); vi.useRealTimers(); vi.unstubAllGlobals(); });

test('station art uses API image keys, then seed IDs, never display names', () => {
  expect(imageForStation({id:1,name:'Renamed',imageKey:'levent-hotel'}).src).toBe(levent);
  expect(imageForStation({id:99,imageKey:'moda-coast'}).src).toBe(moda);
  expect(imageForStation({id:3,name:'Renamed'}).src).toBe(mall);
  expect(imageForStation({id:1,imageKey:'unknown'}).src).toBe(fallback);
  expect(imageForStation({id:99,name:'Levent Hotel Charging Station'}).src).toBe(fallback);
});

test('poll delay accepts seconds and HTTP dates with the normal delay as a floor', () => {
  const now=Date.parse('2030-01-01T10:00:00Z');
  expect(pollDelay(null,2000,now)).toBe(2000);
  expect(pollDelay('0',2000,now)).toBe(2000);
  expect(pollDelay('5',2000,now)).toBe(5000);
  expect(pollDelay(new Date(now+8000).toUTCString(),2000,now)).toBe(8000);
  for(const value of ['bad','-4','0.5',new Date(now-1000).toUTCString()])
    expect(pollDelay(value,2000,now)).toBe(2000);
});

test('polling respects Retry-After and pauses after the bounded number of reads', async () => {
  vi.useFakeTimers();
  const callback=vi.fn(async()=>({again:true,retryAfter:'3'}));
  const {result,rerender}=renderHook(({active})=>usePoll(callback,active,{attempts:2,initialRetryAfter:'4'}),{initialProps:{active:true}});
  expect(result.current).toBe('polling');
  await act(async()=>{await vi.advanceTimersByTimeAsync(3999);});
  expect(callback).not.toHaveBeenCalled();
  await act(async()=>{await vi.advanceTimersByTimeAsync(1);});
  expect(callback).toHaveBeenCalledTimes(1);
  await act(async()=>{await vi.advanceTimersByTimeAsync(2999);});
  expect(callback).toHaveBeenCalledTimes(1);
  await act(async()=>{await vi.advanceTimersByTimeAsync(1);});
  expect(callback).toHaveBeenCalledTimes(2);
  expect(result.current).toBe('paused');
  await act(async()=>{await vi.advanceTimersByTimeAsync(30000);});
  expect(callback).toHaveBeenCalledTimes(2);
  rerender({active:false});
  expect(result.current).toBe('idle');
  rerender({active:true});
  await act(async()=>{await vi.advanceTimersByTimeAsync(4000);});
  expect(callback).toHaveBeenCalledTimes(3);
});

test('polling cancels an outstanding read on unmount and never schedules another', async () => {
  vi.useFakeTimers();
  let signal,finish;
  const callback=vi.fn(s=>{signal=s;return new Promise(resolve=>{finish=resolve;});});
  const {unmount}=renderHook(()=>usePoll(callback,true));
  await act(async()=>{await vi.advanceTimersByTimeAsync(2000);});
  expect(callback).toHaveBeenCalledTimes(1);
  unmount();
  expect(signal.aborted).toBe(true);
  finish({again:true});
  await act(async()=>{await vi.advanceTimersByTimeAsync(30000);});
  expect(callback).toHaveBeenCalledTimes(1);
});

test('polling ends on a terminal result without another read', async () => {
  vi.useFakeTimers();
  const callback=vi.fn(async()=>({again:false}));
  const {result}=renderHook(()=>usePoll(callback,true));
  await act(async()=>{await vi.advanceTimersByTimeAsync(2000);});
  expect(result.current).toBe('paused');
  await act(async()=>{await vi.advanceTimersByTimeAsync(30000);});
  expect(callback).toHaveBeenCalledTimes(1);
});

test('newly accepted session waits before its first read; manual refresh is immediate', async () => {
  vi.useFakeTimers();
  const fetch=vi.fn(async()=>new Response(JSON.stringify({id:301,status:'STARTING'}),{status:200}));
  vi.stubGlobal('fetch',fetch);
  const {result}=renderHook(()=>useResource('/api/charging-sessions/301','5'),{wrapper:AuthProvider});
  expect(result.current.loading).toBe(true);
  await act(async()=>{await vi.advanceTimersByTimeAsync(4999);});
  expect(fetch).not.toHaveBeenCalled();
  await act(async()=>{await vi.advanceTimersByTimeAsync(1);});
  expect(fetch).toHaveBeenCalledTimes(1);
  expect(result.current.data.status).toBe('STARTING');
  await act(async()=>{result.current.reload();});
  expect(fetch).toHaveBeenCalledTimes(2);
});
