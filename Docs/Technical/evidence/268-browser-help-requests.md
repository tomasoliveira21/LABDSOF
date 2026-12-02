# Browser help-request rehearsal

[Issue #268](https://github.com/tomasoliveira21/LABDSOF/issues/268). Tested on 2 December 2026 in headless Chrome at 430 px width, with a local Compose project using the Events and frontend images from this branch. The other services came from `b6b4207`. The accounts, event, map and descriptions were synthetic.

1. Signed in as Rita through Keycloak and opened her published event from the memberships list. The event metadata and the PNG were read with an authenticated request. The PNG returned HTTP 200 and `image/png`. Her previously saved request appeared in the list.
2. Placed a point on the map and submitted a new request. The test let Reports return HTTP 201 and then dropped the response before the browser received it. The browser displayed that the request was unconfirmed. Retrying sent the same client request ID; Reports returned HTTP 200 with the same stored request ID, and the browser displayed one confirmation.
3. Reloaded the page and found one copy of the request. The EventAdmin marked it seen through the API. The participant view changed to *Visto* in 3.8 s as observed in the test. The browser showed the last-change time.
4. Signed in as a non-member in a separate browser context. Opening the event URL displayed that the event was unavailable and showed no request description. The authenticated API isolation check is also covered by [#64](https://github.com/tomasoliveira21/LABDSOF/issues/64).
5. Matched request `bb782c72-4901-4da3-b98e-67df67e5a5ec` and correlation ID `591c734f-0d2a-4e7e-b602-ce499e2f2291` from the HTTP response to a single Reports outbox row with type `HelpRequestSubmitted` and a populated `published_at`.

For a manual repeat, use a published event with an uploaded map, a participant membership and an EventAdmin. Use *Pedir ajuda* and then reload the event page. Acknowledge the request through the operator API and leave the participant section visible while it polls. The authenticated Reports smoke and the #147 recovery rehearsal cover the base gateway, Keycloak and RabbitMQ checks. [Base CI](https://github.com/tomasoliveira21/LABDSOF/actions/runs/46463539418) · [Local delivery rehearsal](https://github.com/tomasoliveira21/LABDSOF/issues/147).

This flow adds the authenticated map reads needed for the participant form. The broader venue-map UI and POI editing remain with #69/#70.
