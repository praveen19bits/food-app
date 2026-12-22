# Lunch Roulette — static mockup

Static, framework-free preview of the Lunch Roulette web app, built from `docs/prd.md` (release R0 scope plus the photo feed from J4). Tailwind CSS via CDN, sample data and Unsplash images only — no backend, no build step. Open `index.html` in a browser to click through.

## Pages

| File | Screen | Covers |
| --- | --- | --- |
| `index.html` | Log in / sign up | FR-AUTH-01 |
| `groups.html` | My groups | FR-GRP-03, FR-GRP-05 |
| `vote.html` | Restaurant list & voting (member view) | FR-RST-01..03, FR-VOT-01, 04, 07, FR-RES-01, 04 |
| `manage.html` | Owner tools: round timing, invite link, restaurant list | FR-RND-01, 02, 06, FR-GRP-02, FR-RST-01 |
| `results.html` | Round closed, tie-break spin, winner | FR-RND-03, 07, BR-09 |
| `photos.html` | Lunch photo feed | FR-PHO-01..04 |

## Structure

- `css/style.css` — shared styles (fonts, card shadows, spin/pulse animations)
- `js/app.js` — shared sample data (`LR.restaurants`, `LR.groups`) and small helpers (toast, countdown, nav highlighting)
- Each page is self-contained HTML with its own Tailwind config (maroon/white/black palette) and inline page-specific script

## Notes for the React build

- `LR.restaurants` / `LR.groups` in `js/app.js` shows the shape of the data each screen expects — a reasonable starting point for component props / API response shapes.
- Vote changes, the rapid-tap case (BR-15), the tie-break spin (BR-09) and the 10 MB photo limit (FR-PHO-04) are all simulated client-side here; in the real app these move to the backend.
