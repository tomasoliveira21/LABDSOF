# Browser checks for Sprint C

[Task #281](https://github.com/tomasoliveira21/LABDSOF/issues/281) implements the browser part of the [NFR test strategy](../Product/non-functional-requirements.md#8-test-strategy-3-december-2026-176). The [Playwright suite](../../frontend/e2e/) runs in the existing Compose job, after the smoke checks. One worker runs each scenario once. A missed threshold or an axe violation fails the job.

## Reproduce the checks

Use a fresh, disposable local Compose project on the example ports. The suite creates events and requests, and temporarily makes the local Porto Digital stub unavailable. Keep shared or demo stacks off these ports. From the repository root with Node 22 and Docker running, run

```sh
docker compose -p farol-nfr -f infra/compose.yaml --env-file infra/.env.example up --build -d --wait
cd frontend
npm ci
npx playwright install --with-deps chromium webkit
npm run test:nfr
cd ..
docker compose -p farol-nfr -f infra/compose.yaml --env-file infra/.env.example down
```

CI runs the same command in the Playwright image instead of installing the browsers ([#338](338-ci-browser-install.md)). The last command retains volumes. Use a fresh project or allow ten minutes between help runs. Each run uses the full allowance of five submissions per account. To isolate one measurement, use e.g. `npm run test:nfr -- --grep NFR-01`.

The browser signs in through Keycloak with the local demo accounts. The fixture uses the signed-in member's bearer in memory through the gateway to prepare an event, map, point of interest, memberships and transport options. It retries projection delays during setup only. Nothing writes directly to a service database. The suite leaves tracing, video and screenshots off to keep credentials and venue codes out of artifacts.

## What the checks measure

| Requirement | Start and observable result | Acceptance |
| --- | --- | --- |
| NFR-01 | Chromium navigates to the venue QR URL supplied by Events. The timer stops when a decoded map and a pin are visible. Navigate away and scan again in the same tab. Verify attendance after both scans, full detail on zoom and the same detail after a refresh and an offline reload. | Cold ≤ 5 s, cached ≤ 1 s. One image response until zoom. |
| NFR-02 | Four participants submit five distinct requests each through the help form. Measure each click until its text appears on the already open control queue. Check that the document time origin stays the same. | Nearest-rank p95, the 19th of 20 sorted times, ≤ 5 s. |
| NFR-04 | Publish two distinct announcements through the editor. Measure each click until the matching banner appears on the open participant map. Check the same document remains open. | Each ≤ 15 s. |
| NFR-24 | Check map time, sent request cards, every queue item, both announcement banners and list entries, shuttle updates and bus observations. | The default stack without an AI service shows D1 with a check time. After a successful import, a temporary WireMock 503 on `/v2/entities` triggers D2 on both views with the last valid time. The fixture removes its own mapping in `finally`. |
| NFR-25 | Run axe with the WCAG 2.0 and 2.1 A and AA tags on the map, the open help form with a location and the populated control queue. | No automated violations. `keyboard.spec.mjs` uses the same pages with the keyboard only; the other manual checks are in the [evidence of #284](../Technical/evidence/284-usability-and-accessibility.md). |
| NFR-32 | WebKit with the iPhone 13 profile opens the map, zooms, taps a help location and visits notices, transport and requests. | The views fit the viewport and touch controls work. The [real-device spike](https://github.com/tomasoliveira21/LABDSOF/issues/196) remains separate. |

The timings include the UI and service calls in a single stack. Load testing belongs to [#282](https://github.com/tomasoliveira21/LABDSOF/issues/282).

## Venue map on a weak connection

The signed-in participant already has the static app shell. The first scan clears the HTTP cache and opens an unseen event. CDP applies 400 ms latency and 400 kbit/s in each direction during both scans. The timer includes silent session restoration on the first scan. It excludes camera recognition and interactive sign-in. The fixture rasterises the repository's [venue illustration](../../frontend/public/assets/recinto.svg) at 800 × 470 and uploads it through Events.

The full image initially took about 7.3 s to reach the screen. Following [ADR-007](../Technical/adr/0007-venue-map-representation.md), Events now produces a second PNG with a maximum side of 400 px from the same sanitised image before opening the write transaction. The original remains available at the same URL. The optional `?preview=true` uses the same member check and no-store policy and falls back to the full image for small or older maps. Progressive halving before the final resize keeps narrow lines visible on large plans. A failed version write cleans up both files. When a small replacement reuses the same version, Events removes any leftover preview before publishing it and fails the upload if removal fails.

All participant reads request the preview first, including login redirects, refreshes and reconnections. Zoom in the map or the help form loads the full image into the same version. The live page and offline copy then keep that detail across view changes and refreshes. If the full image exceeds tab storage, the existing preview for the same owner, event and version remains available on reload.

On a first scan the app starts the authenticated map read alongside the profile request. The participant page waits for membership and event access before using the result. It retries an unsuccessful preload once after access is confirmed and cancels superseded downloads. The offline browser test covers a temporary membership 404 and a partially downloaded preview interrupted by opening the help form. A repeat scan can display the [US-46](https://github.com/tomasoliveira21/LABDSOF/issues/117) read-only map for this event in the same tab while the session is checked. The saved map has a visible timestamp. It grants no staff access or ability to submit requests. Owner changes and access refusals clear the saved copy.

This is a regression check for the specified illustration and network profile. PNG size depends on image content. Larger, high-entropy images and older uploads without previews still need measurement with real venue material.
