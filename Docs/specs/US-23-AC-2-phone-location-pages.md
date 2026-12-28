# US-23 AC-2 (part 2) · The phone's location: the pages

[Issue #251](https://github.com/tomasoliveira21/LABDSOF/issues/251) · [Part 1](US-23-AC-2-phone-location.md) (Events and Reports, #318) · [ADR-007](../Technical/adr/0007-venue-map-representation.md) decision 6 · [Record of 18 December 2026](../Meetings/2026-12-18-phone-location-decisions.md) · [Mockup](../Product/mockups/US-23-AC-2-phone-location.svg) · [US-25](US-25-help-request-not-sent.md)

Part 1 lets a help request carry the phone's location and lets a member set the three reference points of a map version. This part is the web app: it asks for the permission, converts the position in the browser, falls back to the map and shows the accuracy to the people who help. It closes #251.

## Behaviour and tests

Run `npm test` and `npm run build` in `frontend/`. [phoneLocation.test.mjs](../../frontend/tests/phoneLocation.test.mjs) tests the conversion, the limits, the fallback and the circle's scale; [helpSubmission.test.mjs](../../frontend/tests/helpSubmission.test.mjs) tests when a place is kept (D2). The browser check below covers the pages.

| Case | What the person sees |
|---|---|
| AC-1 · The form opens on a map with reference points | *Para a equipa te encontrar, o Farol usa a localização do telemóvel só neste pedido*, and the browser's own prompt. *Assinalar na planta em vez disso* skips it, and so does a tap on the map. |
| AC-1 · Allowed | *Estás aqui · precisão ± 12 m*, the point and its circle. *Corrigir* removes the phone's point, and the participant marks one by hand. |
| AC-1 · Refused, no answer in 10 s after the permission, no location API, or a map without reference points | *Sem localização do telemóvel. Assinala onde estás na planta.* A map without reference points never asks for the permission. |
| AC-2 · The control room opens the request | *Telemóvel · ± 12 m* or *Marcado no mapa*, and, on the current map version (D4), a circle for each request that came from a phone. The field team sees the same on its task. |
| AC-3 · Accuracy above 50 m | *A localização tem ± 140 m. Assinala o sítio na planta.* |
| AC-3 · Outside the map image | *Pareces estar fora do mapa do recinto. Assinala o sítio na planta.* |
| Backoffice, *Configuração* | Under the upload, the three points of the current map version: coordinates as map sites copy them (`41.1479, -8.6110`) and a place on the image. The member chooses which point the map places, with the keyboard too. *Guardar pontos* names the coordinates it cannot read and the point without a place. The refusals of part 1 D3 share one message in Portuguese. |

## Decisions

*Proposed* marks what no document settles: it is built as written here and waits for the team's review.

| # | Decision | Why |
|---|---|---|
| D1 | **The accuracy is rounded up before the 50 m limit**, and `x` and `y` to 4 decimals | Part 1 §6: 50.2 m falls back instead of being refused by Reports |
| D2 | **Opening the form asks for a new position** *(Proposed)*, even when the draft kept one, from the phone or marked by hand | The participant may have walked since. The exception is the place of a request whose reply was lost: it stays, whether the form was closed or not and whatever is typed in the description, until the participant changes it. Otherwise one letter typed and undone would send the same incident twice (US-25). The form says that it is that request's place, not *Estás aqui*. The rule is `isUnconfirmedPlace` |
| D3 | ***Corrigir* clears the point** *(Proposed)* | Kept as it was, a phone's point would reach the control room as *Marcado no mapa* without anyone marking it |
| D4 | **The circle is drawn on the current map version only**, from the reference points it has now. A request on an older version keeps its point and its *Telemóvel · ± 12 m*, without the circle | `GET …/map-versions/{version}` still answers `501`; the owner of Events builds it ([2 December 2026](../Meetings/2026-12-02-review-decisions-and-open-points.md), decision 15). If the points are set again, the circles change size, but the requests do not move |
| D5 | **The circle is an ellipse when the map is stretched** | It is the ground's circle through the same transform as the point. On a large map a small circle can be hidden by the marker; the accuracy is always written too, and the map can be zoomed |
| D6 | **One position, not a stream** *(Proposed)*: `getCurrentPosition`, precise, never a cached one | A phone whose first position is poor goes to the map, as AC-3 says. `watchPosition` could wait for a better one, at the cost of a slower form |
| D7 | **The sign-up terms name the phone's location**, in version `2026-12-29` | Assessment §8.4: the terms say what is collected. Accounts that accepted an earlier version are not asked again, as in US-61 and US-58; the notice in the form reaches them |

The phone's latitude and longitude stay in the browser and are not logged (M-1, M-10). The only coordinates sent are those of the reference points, which a member types and which are not personal data.

## Browser check

On `localhost`, with a position set by the browser (DevTools *Sensors* or Playwright `setGeolocation`):

1. As an EventAdmin, upload a map. Open *Pedir ajuda* as a participant: the page falls back to the map without asking for the permission.
2. Set the three points with the coordinates of two swapped: the message names the mistake. Correct them and save.
3. Ask for help from inside the map. Check the point, the circle and the body of the POST: `mapVersion`, `x`, `y`, `source` and `accuracyMetres`, and no latitude or longitude.
4. Close and reopen the form after moving: the new position is used. Lose the reply of a request, move, reopen and send again: both bodies are the same. The form reads *Localização do pedido que não foi confirmado*. Lose another reply and change the description, with the form still open and after reopening it: the place is the same in both. Type one letter and delete it: the `clientRequestId` is the same too.
5. Repeat with 140 m of accuracy, from outside the map, with the permission refused and with the prompt left open.
6. Open the requests in the control room and route one to a field team: the source, the accuracy and the circle are on both pages.
