# US-46 · Weak-network mode

[Issue #117](https://github.com/tomasoliveira21/LABDSOF/issues/117) · Sprint C · F11 · Rita, participant · [W6](../Product/user-workflows.md) · [SC10](../Product/product-vision.md) · [NFR-35](../Product/non-functional-requirements.md)

As a participant, I want the map and the last information to work when the network drops, so that I am not left without information.

**AC-1.** Given I opened the event once with a connection, when I lose it, I can still read the map and information with “Data from HH:MM”. The Portuguese page uses **Dados das HH:MM** in Lisbon time and includes the date for a different Lisbon day, as in US-42.

## Contracts and decisions

1. **Last information.** The dependencies are [US-21](US-21-open-the-venue-map.md) and [US-44](US-44-publish-an-announcement.md). Load the current map and active announcements when the participant opens the event, even on the notices tab. Keep the last complete pair of map metadata and decoded PNG until a replacement succeeds. A map read uses the browser time of the successful metadata check. The feed uses its own `serverTime`, including empty deltas. A failed refresh advances neither clock.
2. **Access.** All reads still go through the authenticated gateway, with the existing membership checks, correlation IDs and structured logs. A map 404 also means no map is available. Drop that map. An explicit access refusal or loss of the announcements feed through 401, 403 or 404 clears the participant copy. Leaving the event, signing out, account deletion and normal application startup clear the copy. No new network operation, log payload or API response cache.
3. **Storage.** A global HTTP cache could replay private responses to another account. In-memory state alone disappears on reload. Use memory for the live page and `sessionStorage` for one participant event in the same tab. Save the event ID, name, whether it opened at home, version, points, PNG, notice text, expiries and timestamps. Exclude draft events, credentials, membership grants, QR codes, staff views, help requests and edits. The offline page only matches the same event path or the home page that displayed it. Each saved resource expires after 12 hours from its last read, using the normal idle interval in `infra/keycloak/farol-realm.json` as a bound. A disconnected device cannot observe a server-side revocation until contact resumes.
4. **Reload.** Following ADR-002 and ADR-007, a production service worker serves a read-only page when a navigation to home or an event fails. Its shared cache holds only this build's static JS and CSS. This requires HTTPS or localhost, an installed worker and enough tab storage. With blocked storage or an oversized PNG, the open page still works in memory. A reload without a saved map advises finding staff or first aid. The offline page can erase the copy or retry the normal sign-in flow. It cannot grant access or submit anything.
5. **Recovery and help.** In the live page the browser's online event restarts the map read and a full feed poll. The participant can also retry a failed read. A failed token refresh due to loss of connectivity ends the session and leaves only the read-only copy. A refusal returns to sign-in. US-25 still requires an explicit retry and shows the first-aid pins after failure. The app has no reliable position to rank them by distance. There is no background queue, offline login, staff workflow or offline live transport feed.

## Implementation and verification

Run `npm ci`, `npm test`, `npm run build` and `npm run test:offline` from `frontend` with Chrome installed. The browser test builds the production shell in memory with a local identity fixture and HTTP server. The CI job **Offline participant view** runs it independently of Compose.

| Step and edge case | Expected result | Automated check |
|---|---|---|
| 1. Open a participant event, then disconnect | Map and notices retain independent timestamps at 375 and 1280 px | [US-46 AC-1 browser test](../../frontend/tests/weakNetwork.browser.mjs) |
| 2. A new PNG fails with 503, then connectivity returns | Pins stay with the previous version, then move to the successful replacement | Same browser test |
| 3. Open help while offline and try to send | Explicit failure and first-aid point, zero writes after reconnect | Same browser test and [US-25](../../frontend/tests/helpSubmission.test.mjs) |
| 4. Token refresh fails offline, reload, open another event, then receive 403 or sign out | Read-only view for this event only. No account data or stale pins on access loss | Same browser test |
| 5. Empty feed, missing map, storage quota, clock skew, expiry or midnight | No mismatched map, removed or expired notices, or misleading time | [Weak-network unit tests](../../frontend/tests/weakNetwork.test.mjs) |

For acceptance on the shared stack, open a published event with an active notice and a map. Switch the browser offline, select a point, open **Avisos**, return to **Mapa** and reload. Restore the network and choose **Voltar a ligar**. Confirm that the online session and current event data are checked again. Product Owner acceptance remains a team step.
