# Browser API coverage

[Issue #276](https://github.com/tomasoliveira21/LABDSOF/issues/276). The contracts and controllers on `main` at `bd82915` provide 35 implemented product operations plus six public diagnostics. The inventory also includes field-task resolution, added to `main` by [#265](https://github.com/tomasoliveira21/LABDSOF/pull/265) on 2 December 2026. Paths below use `/api/v1` unless they start with `/status/`. The functional app uses the configured gateway and the current Keycloak account. The dark interface opens at the root path. The Keycloak sign-in page uses the Farol design. Older `/demo` links redirect to the root and retain their view parameters. Its welcome page, sidebar, mobile navigation, help dialog, control-room queue and field-team sheet use the original design. The venue plan comes from the event's uploaded map. The 3D miniature is illustrative; event notices await their product API.

| Browser flow | Implemented operations |
| --- | --- |
| Sign in and event navigation | `GET /me`, `GET /me/memberships`, `GET /events/{eventId}` |
| Event invitation | `POST /events/{eventId}/members/me` |
| Platform administration | `GET /events`, `POST /events`, `GET /accounts?email=…`, `POST /events/{eventId}/members` |
| Event setup | `POST /events/{eventId}/publish`, `POST /events/{eventId}/map-versions`, `POST /events/{eventId}/transport-options` (external bus) |
| Venue map and request pins | `GET /events/{eventId}/map-versions/current`, `GET /events/{eventId}/map-versions/{version}/image` |
| Teams and members | `GET /events/{eventId}/teams`, `POST /events/{eventId}/teams`, `PATCH /events/{eventId}/teams/{teamId}`, `DELETE /events/{eventId}/teams/{teamId}`, `PUT /events/{eventId}/teams/{teamId}/permissions`, `GET /events/{eventId}/members`, `PUT /events/{eventId}/members/{userId}/teams/{teamId}`, `DELETE /events/{eventId}/members/{userId}/teams/{teamId}` |
| Participant help requests | `POST /events/{eventId}/help-requests`, `GET /events/{eventId}/help-requests?mine=true`, `GET /events/{eventId}/help-requests/{requestId}` |
| Control room | `GET /events/{eventId}/help-requests`, `GET /events/{eventId}/help-requests/{requestId}`, `GET …/{requestId}/history`, `PATCH …/{requestId}`, `POST …/{requestId}/acknowledge`, `POST …/{requestId}/accept-suggestion`, `POST …/{requestId}/route`, `POST …/{requestId}/close`, `GET /events/{eventId}/triage-status` |
| Field team | `GET /events/{eventId}/field-tasks`, `POST /events/{eventId}/field-tasks/{taskId}/accept`, `POST /events/{eventId}/field-tasks/{taskId}/resolve` |
| Public buses | `GET /events/{eventId}/bus-observations` |
| Badges | `GET /me/badges` |
| System status | `GET /api/v1/status` (gateway), and `GET /status/{auth-users,events,reports,transports,badges}` |

## Backend limits

- Historical map metadata, point-of-interest writes, transport-source status, shuttle creation and badge preferences are declared but return 501 at the base revision. See [Events](../../../backend/events/contracts/openapi.yaml), [Reports](../../../backend/reports/contracts/openapi.yaml), [Transports](../../../backend/transports/contracts/openapi.yaml) and [Badges](../../../backend/badges/contracts/openapi.yaml). Older map PNGs are read through the implemented versioned image endpoint.
- Event invitations use the link returned by Events, including its code in the URL or QR. Sign-in preserves that query. The membership endpoint currently accepts the event ID without checking the code. See [Auth & Users](../../../backend/auth-users/contracts/openapi.yaml).
- Private management ports, broker/simulator administration, and service-local contracts and health probes are infrastructure interfaces. The status screen calls their public diagnostic aliases where the gateway has one.

## Verification on 2 December 2026

Chrome exercised the production frontend build against an isolated Compose stack on loopback. Six synthetic Keycloak accounts covered platform administration, event administration, a participant, control room, field team and a non-member. The browser received successful responses for **all 41 method/path pairs**, with 42 successful variants when the participant and control-room forms of the help-request list are counted separately.

- Created an event and appointed its administrator, uploaded its map, published it and rendered the QR and join link. Joined through the invitation after signing in, configured an external bus route, and used the participant map, request detail and badge screens.
- Created, renamed, configured and deleted teams. Added two members with different operating permissions and removed a member. Each change went through the gateway.
- Submitted a help request in the participant browser, opened it with a different operator account, read its map and history, accepted a suggestion, acknowledged it, set manual priority and routed it. The field account accepted it. The participant saw the stored *On the way* state and then *Closed*. The non-member saw no event or request.
- A deterministic local WireMock response exercised the model response contract and the accept-suggestion UI. Restarted Reports with the AI URL unset and confirmed that fresh requests still arrived in the operator queue while the unavailable banner was visible.
- The system status view returned the gateway and five service aliases. Gateway tests verified the configured-origin GET CORS policy and rejected an untrusted origin and a write preflight.

The Docker frontend build ran all 17 existing JavaScript tests and TypeScript checking. The gateway Maven suite passed all 40 tests.

## Dark interface verification on 2 December 2026

Repeated the Compose and Chrome rehearsal against the dark `/demo` entry point. Desktop and 430 px mobile browser sessions used real Keycloak accounts and synthetic event data. Chrome received a successful response for every method/path pair in the inventory, including both help-request list variants. The rehearsal exercised the Keycloak return to the application, the venue image and zoom controls, the help dialog and notification, the control-room queue and map, acceptance from the mobile field-team sheet, and status updates returning to the participant. It also checked the administration, QR invitation, transport, badge and diagnostic screens in the same shell.

A deterministic local WireMock response exercised acceptance of an AI suggestion. Restarting Reports with the AI URL unset exercised the live unavailability banner and showed that the next request still arrived. The frontend image passed 17 JavaScript tests and TypeScript validation.

## Sign-in and home route verification

Chrome checked the Farol sign-in at desktop and 360 px widths. An incorrect password displayed a Portuguese error, a valid sign-in at the root opened the event, and a valid sign-in from an event link returned to that event. Sign-out returned to the root, and the legacy link retained its view parameters. The Compose identity and logout smoke tests passed, including the rendered theme, PKCE and immediate refusal of the previous token after logout.

## PR review follow-up on 2 December 2026

The Node suite now has 28 tests. The 11 new tests cover permitted callback paths and foreign URL rejection, same-origin invitation links, event view selection, the retry limit for 404 and immediate cancellation while waiting. The US-33 field action is shown to the signed-in member who accepted the task.

On the local Compose stack, Chrome verified that a Keycloak sign-in from an invitation kept the code. A participant submitted a synthetic request, the control room routed it and a field member accepted and resolved it from the mobile panel. The resolution endpoint returned 200, and the task left the field queue. Both the participant and the control room saw the resolved status before the operator closed the request.
