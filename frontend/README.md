# Demo frontend

Small static UI (HTML + vanilla JS, no build step) for demoing the BusBooking API.
Not a product frontend: the team's scope is backend system design.

## Run

```bash
docker compose up -d --build
```

Open http://localhost:5173. Nginx serves these files and proxies `/api` to the backend, so no CORS setup is needed.
Edits to `frontend/*` show up on browser refresh (files are mounted, not copied).

Catalog data for a fresh DB:

```bash
docker exec -i busbooking-db psql -U busbooking_user -d busbooking_dev_fresh < load-tests/phase1-baseline/datasets/busbooking_seed.sql
```

## Screens

| Screen | API |
|---|---|
| Tìm chuyến, đặt vé | `GET /api/locations`, `GET /api/trips`, `POST /api/bookings` |
| Vé của tôi, huỷ vé | `GET /api/users/me/bookings`, `DELETE /api/bookings/{id}` |
| Đăng ký → OTP (Mailpit http://localhost:8026) → đăng nhập | `POST /api/auth/register`, `/verify-email`, `/login`, `GET /api/auth/me` |
| Thử tải đồng thời | fires N `POST /api/bookings` at once on one trip, then checks seats before − successes = seats after |

## Tests

Run `node --test frontend/app.test.cjs` from the repository root (Node.js 22 or newer).
These tests exercise booking retries, hold expiry, replayed booking states and confirmation errors without a backend or extra packages; CI runs them too.
The countdown reads `holdExpiresAt` as Vietnam time and uses HTTP `Date` to avoid client clock skew. If that header is unavailable, it falls back to the client clock. The backend always decides whether a hold can still be confirmed.

The X button and Escape dismiss the booking dialog without cancellation. Active holds remain in the banner and can be reopened from there or from "Vé của tôi". Login/F5 restores them using `GET /users/me/bookings?status=HELD`; reopening uses `GET /bookings/{id}`. Polling and returning to the tab reconcile terminal states with the server; only the existing backend expiry job releases expired seats. Numbered pagers read `X-Page`, `X-Page-Size`, `X-Total-Count`, and `X-Total-Pages`, with the same array response bodies as before. Deploy the backend changes together with this UI.

Registration, password change and password reset share a live checklist (8–128 characters, an ASCII uppercase letter and a punctuation/symbol character). Login still accepts existing passwords. Password fields use native browser selection; no keydown/keyup handlers intercept standard shortcuts.

Optional real-browser tests use Playwright with isolated API fixtures, never the development database. Install the tool outside the repository, then run:

```bash
npm install --prefix /tmp/busbooking-browser-tools playwright
npx --prefix /tmp/busbooking-browser-tools playwright install chromium
PLAYWRIGHT_MODULE=/tmp/busbooking-browser-tools/node_modules/playwright node --test frontend/browser.test.cjs
```

Alternatively set `CHROME_PATH` to an installed Chrome executable (on macOS, `/Applications/Google Chrome.app/Contents/MacOS/Google Chrome`) instead of installing Chromium. The tests exercise hold dismissal/reopening/F5/expiry, confirmation, numbered pagination, native select-all/partial deletion/reveal, console errors and layouts at 320/390/768/1280px. The shortcut test uses Cmd+A on macOS and Ctrl+A on other hosts. Set `BROWSER_SCREENSHOT_DIR` to an existing directory to save responsive screenshots.

Backend unit/HTTP/integration tests run with `./mvnw test` using the separate PostgreSQL test database described in the running guide. `postman collection run postman/collections/ui-regression --no-report-events` verifies the running Nginx/API pagination contract and rejects invalid registration passwords (no accounts are created). Those requests consume three registration rate-limit attempts; wait for the quota window before repeating them.

## Notes

- JWT is kept in `sessionStorage`; fine for a demo, not for production.
- All browser traffic reaches the backend from the Nginx container IP, so the auth rate limit (5 registers / 10 logins per minute) is shared by every user of the UI. WS4 fixes this with trusted proxy headers.
- If WS1 adds an `Idempotency-Key` header, also add it to the CORS allowed headers in `SecurityConfig` for clients on other origins (not needed for this UI, which is same-origin).
