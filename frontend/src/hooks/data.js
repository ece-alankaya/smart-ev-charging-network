import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '../app/auth';
export function useResource(path, initialRetryAfter = null) {
  const { api } = useAuth();
  const [state, setState] = useState({ path, loading: Boolean(path) });
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion(v => v + 1), []);
  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    setState({ path, loading: true });
    function read() {
      api(path, { signal: controller.signal }).then(({ data, retryAfter }) => { if (!controller.signal.aborted) setState({ path, data, retryAfter }); })
        .catch(error => { if (!controller.signal.aborted) setState({ path, error }); });
    }
    // A newly accepted charging command may ask us to wait before its first read.
    const timer = version === 0 && initialRetryAfter != null
      ? setTimeout(read, pollDelay(initialRetryAfter)) : null;
    if (timer === null) read();
    return () => { clearTimeout(timer); controller.abort(); };
  }, [api, path, version, initialRetryAfter]);
  return { ...(state.path === path ? state : { loading: Boolean(path) }), reload };
}
// Retry-After can be seconds or an HTTP date. Keep the normal two-second
// interval as a floor, and use longer server-provided delays when present.
export function pollDelay(retryAfter, delay = 2000, now = Date.now()) {
  if (retryAfter == null || !String(retryAfter).trim()) return delay;
  const value = String(retryAfter).trim();
  const wait = /^\d+$/.test(value) ? Number(value) * 1000
    : /,.*GMT$/i.test(value) ? Date.parse(value) - now : NaN;
  return Number.isFinite(wait) ? Math.min(2147483647, Math.max(delay, wait)) : delay;
}

export function usePoll(callback, active, { delay = 2000, attempts = 15, initialRetryAfter = null } = {}) {
  const [status, setStatus] = useState('idle');
  useEffect(() => {
    if (!active) { setStatus('idle'); return; }
    let cancelled = false, timer, count = 0;
    const controller = new AbortController();
    setStatus('polling');
    async function tick() {
      if (cancelled) return;
      let result;
      try { result = await callback(controller.signal); } catch { /* callback handles display */ }
      if (cancelled) return;
      count++;
      if (result?.again && count < attempts) {
        timer = setTimeout(tick, pollDelay(result.retryAfter, delay));
      } else {
        setStatus('paused');
      }
    }
    if (attempts > 0) timer = setTimeout(tick, pollDelay(initialRetryAfter, delay));
    else setStatus('paused');
    return () => { cancelled = true; clearTimeout(timer); controller.abort(); };
  }, [callback, active, delay, attempts, initialRetryAfter]);
  return active ? status : 'idle';
}

export function useNow() {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  return now;
}
