import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '../app/auth';
export function useResource(path) {
  const { api } = useAuth();
  const [state, setState] = useState({ path, loading: Boolean(path) });
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion(v => v + 1), []);
  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    setState({ path, loading: true });
    api(path, { signal: controller.signal }).then(({ data }) => setState({ path, data }))
      .catch(error => { if (!controller.signal.aborted) setState({ path, error }); });
    return () => controller.abort();
  }, [api, path, version]);
  return { ...(state.path === path ? state : { loading: Boolean(path) }), reload };
}
export function usePoll(callback, active, delay = 2000, attempts = 15) {
  useEffect(() => {
    if (!active) return;
    let cancelled = false, timer, count = 0;
    const controller = new AbortController();
    async function tick() {
      if (cancelled) return;
      let again = false;
      try { again = await callback(controller.signal); } catch { /* callback handles display */ }
      if (!cancelled && again && ++count < attempts) timer = setTimeout(tick, delay);
    }
    timer = setTimeout(tick, delay);
    return () => { cancelled = true; clearTimeout(timer); controller.abort(); };
  }, [callback, active, delay, attempts]);
}

export function useNow() {
  const [now, setNow] = useState(Date.now);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, []);
  return now;
}
