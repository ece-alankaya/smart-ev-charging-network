# Frontend integration guide

## Architecture and versions

React and React DOM 19.2.7, React Router DOM 7.18.7, Vite 7.3.8, MSW 2.12.7, Vitest 4.1.12, React Testing Library 16.3.2, DOM Testing Library 10.4.1 and jsdom 27.4.0. The app uses JSX, CSS and Fetch. No map, payment provider, message broker or backend service was added. The direct dependencies are pinned, and the committed package-lock.json records the resolved dependency tree.

| Area | Ownership |
|---|---|
| `src/features/auth`, `dashboard`, `stations` | Can |
| `src/features/reservations` | Ece |
| `src/features/charging`, `billing` | Sude |
| `src/services`, `app`, `components`, `hooks`, `styles`, `mocks` | Shared |
| `tests` | Feature owners own their tests. Cross-service fixture tests are shared. |

Export page entry points from each feature. Share the API transport, layout, components and time handling through shared modules. Keep fixture and handler changes out of page components. Coordinate changes to the route map, common error handling, auth provider, design tokens and mock response shapes before modifying multiple features.

## Routes and API mapping

| Browser route | Public Gateway API |
|---|---|
| `/login`, `/register` | POST `/api/auth/login`, POST `/api/auth/register`, GET `/api/auth/me` |
| `/` | GET current-user reservations, charging sessions and bills. No dashboard API |
| `/stations`, `/stations/:id` | GET `/api/stations` and GET `/api/stations/{id}`, `/api/stations/{id}/charging-points` |
| `/reservations/new?point=101` | GET `/api/charging-points/{id}`, GET `/api/reservations/availability`, POST `/api/reservations` |
| `/reservations`, `/reservations/:id` | GET `/api/reservations/me`, GET `/api/reservations/{id}`, PATCH `/api/reservations/{id}/cancel` |
| `/charging/new?reservationId=201` | GET `/api/reservations/{id}`, POST `/api/charging-sessions/start` |
| `/charging`, `/charging/:id` | GET `/api/charging-sessions/me`, GET `/api/charging-sessions/{id}`, PATCH `/api/charging-sessions/{id}/stop` |
| `/bills`, `/bills/:id`, `/bills/session/:sessionId` | GET `/api/bills/me`, GET `/api/bills/{id}`, GET `/api/bills/by-session/{sessionId}`, POST `/api/bills/{id}/pay` |

## Shared behavior

- The API client uses the configured Gateway origin in both modes. Development mock mode requires both explicit mock flags and intercepts API requests with MSW. Unhandled API requests are reported as errors in this mode. The production build cannot enable browser mocks through these flags. See the README for the exact commands.
- JWT stays in memory. Refresh or sign-out removes the UI session. A request using the current token that receives 401 clears the session. A 403 preserves the session and shows an access error. The browser sends no internal-service credential and calls no internal service route. For cross-origin access, agree Gateway CORS for the frontend origin and headers, including allowing Authorization, Idempotency-Key and X-Request-Id and exposing Location, Retry-After and X-Request-Id.
- The client uses a 10-second response budget, forwards X-Request-Id where available and never automatically retries writes. A reservation keeps its UUID on transport and 503 failures, clears a deterministic 409 and clears the current key on form edits. Charging start/stop and payment keep the key on ambiguous failures. In-flight guards serialize repeated user clicks.
- Dates display in local time; reservation inputs are converted to UTC ISO 8601. UI checks are advisory and the backend remains authoritative. Technical Station status is separate from time-slot availability. The power filter is client-side because the Station query contract does not define a minimum power parameter.
- Polling is bounded to fifteen automatic follow-up reads per cycle and cancels on navigation. The normal interval is two seconds; a longer Retry-After value (seconds or HTTP date) postpones the next automatic read, including the first detail read following a 202 start. Pending state offers manual refresh and shows when automatic checks have paused. Transient read failures (timeout/503) can be retried within the same budget; mutations are not automatically replayed. Simulated elapsed time is labeled as an estimate. Energy, amount and paid state come from the API.
- Base components cover accessible labeled inputs, selects, date/time input, confirmation dialog, tables, status badges, empty states, skeletons, toasts and an error boundary. CSS tokens in `src/styles/main.css` define the navy/green palette, spacing, typography and surfaces. At mobile widths navigation moves to the top and tables scroll within their container.

## Fixture scenarios

The first two registered demo users receive IDs 10 and 11, station 1 includes point 101, and the first created reservation, session and bill use 201, 301 and 401. Mock State is isolated from real services. Validation failures, duplicate registration and overlapping reservations, missing identity, foreign ownership, missing resources, bill pending 404, empty histories, Station 503 and timeout are available through the fixtures. Billing appears after a time-controlled mock state transition, with no broker attached. The default station fixture now mirrors Can's final V2 seed: all five points are AVAILABLE. Maintenance is still covered by Reservation backend tests; it is no longer a default unavailable point in the mock list.

## Verification

The 16 December 2026 snapshot regression passed five Node tests and ten Vitest tests, including seed consistency, image mapping, polling timing, cancellation and bounded retry. Production build succeeded and npm audit reported zero vulnerabilities. The earlier local mock browser run is recorded in the test report; the updated UI has not been run in a live browser or against real services in this snapshot. Backend source and tests are unchanged.

## Team integration

- **Can** verifies register/login/me, station fields and filtering, JWT/CORS behavior, and public route authorization through Gateway. Compare mock fixtures against station and auth responses and verify dashboard aggregation with partial service failures.
- **Ece** connects Reservation through real Gateway. Verify UTC conversion in multiple time zones, maintenance versus availability, retained keys after network loss, Location, cancel and the transition from reservation to charging. Confirm the handbook’s recommended two-hour and 14-day limits with the team.
- **Sude** compares session/bill fields and verifies 201/202 start, 200/202 stop, lost responses, polling, bill-pending 404, simulated payment retry and final server-measured energy and total against real services.
- **Joint review** approve package/Node versions, generate and review the lockfile, verify deployment SPA fallback and CORS, run the registered-user flow against real services, and review the timeout/polling policy. The team should review the AI-assisted API client, stateful mocks, route/auth protection, mutation key lifecycle, time conversion and tests before submission. The mock models user-observable outcomes. Server recovery, real key validation, final billing and consistency between services remain backend integration work.

## Files added

- `frontend/.env.example`
- `frontend/.gitignore`
- `frontend/frontend-integration-guide.md`
- `frontend/index.html`
- `frontend/package.json`
- `frontend/public/.gitkeep`
- `frontend/README.md`
- `frontend/src/app/auth.jsx`
- `frontend/src/App.jsx`
- `frontend/src/components/Layout.jsx`
- `frontend/src/components/ui.jsx`
- `frontend/src/features/auth/index.jsx`
- `frontend/src/features/billing/index.jsx`
- `frontend/src/features/charging/index.jsx`
- `frontend/src/features/dashboard/index.jsx`
- `frontend/src/features/reservations/index.jsx`
- `frontend/src/features/stations/index.jsx`
- `frontend/src/hooks/data.js`
- `frontend/src/main.jsx`
- `frontend/src/mocks/browser.js`
- `frontend/src/mocks/fixtures.js`
- `frontend/src/mocks/handlers.js`
- `frontend/src/services/client.js`
- `frontend/src/styles/main.css`
- `frontend/src/utils/time.js`
- `frontend/tests/frontend.test.jsx`
- `frontend/tests/transport.node.js`
- `frontend/vite.config.js`
