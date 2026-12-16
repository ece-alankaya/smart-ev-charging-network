import { setupWorker } from 'msw/browser';
import { createHandlers } from './handlers';

const scenario = import.meta.env.VITE_MOCK_SCENARIO;
const fault = scenario === 'station-503' ? 503 : scenario === 'station-timeout' ? 'timeout' : undefined;
export const worker = setupWorker(...createHandlers({ faults: { 'GET /api/stations': fault } }));
