const BASE = (import.meta.env?.VITE_API_BASE_URL || 'http://localhost:8080').replace(/\/$/, '');
export const isMock = import.meta.env?.DEV && import.meta.env.VITE_API_MODE === 'mock'
  && import.meta.env.VITE_ENABLE_API_MOCKS === 'true';

export class ApiError extends Error {
  constructor(status, code, message, requestId, retryAfter = null) {
    super(message);
    Object.assign(this, { status, code, requestId, retryAfter });
  }
}

export function createClient({ token = () => null, unauthenticated = () => {}, timeout = 10_000 } = {}) {
  return async (path, { method = 'GET', body, key, signal } = {}) => {
    const headers = { Accept: 'application/json', 'X-Request-Id': crypto.randomUUID() };
    const bearer = token();
    if (bearer) headers.Authorization = 'Bearer ' + bearer;
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (key) headers['Idempotency-Key'] = key;
    const deadline = AbortSignal.timeout(timeout);
    try {
      const response = await fetch(BASE + path, {
        method, headers, signal: signal ? AbortSignal.any([signal, deadline]) : deadline,
        body: body === undefined ? undefined : JSON.stringify(body)
      });
      if (response.status === 401 && bearer && bearer === token()) unauthenticated();
      const data = await response.json().catch(() => null);
      if (!response.ok) {
        throw new ApiError(response.status, data?.code,
          response.status === 403 ? 'You do not have access to this resource.' : data?.message || 'Request failed.',
          response.headers.get('X-Request-Id') || headers['X-Request-Id'], response.headers.get('Retry-After'));
      }
      if (data === null) throw new ApiError(502, 'INVALID_RESPONSE', 'The Gateway returned an unexpected response.');
      return { data, status: response.status, location: response.headers.get('Location'),
        retryAfter: response.headers.get('Retry-After') };
    } catch (error) {
      if (error instanceof ApiError || signal?.aborted) throw error;
      throw new ApiError(deadline.aborted ? 0 : 503, deadline.aborted ? 'TIMEOUT' : 'DEPENDENCY_UNAVAILABLE',
        deadline.aborted ? 'The request timed out. You can try again.' : 'The network is unavailable. Try again.',
        headers['X-Request-Id']);
    }
  };
}

export function mutationKeys(makeKey = () => crypto.randomUUID()) {
  let current;
  return {
    for(payload) {
      const signature = JSON.stringify(payload);
      if (current?.signature !== signature) current = { signature, key: makeKey() };
      return current.key;
    },
    clear() { current = undefined; }
  };
}
