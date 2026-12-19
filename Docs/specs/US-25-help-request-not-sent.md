# US-25 · Help request not sent

[Issue #97](https://github.com/tomasoliveira21/LABDSOF/issues/97) · [F6](../Product/features.md#f6--help-request) · [Help form](../Product/mockups/US-23-ask-for-help.svg) · [US-23](US-23-ask-for-help.md) · [Reports contract](../../backend/reports/contracts/openapi.yaml)

A participant needs to know whether the event team received a help request. The form stays open until the participant closes it or Reports confirms the request.

## Behaviour and tests

Run `npm test` and `npm run build` in `frontend/`. [helpSubmission.test.mjs](../../frontend/tests/helpSubmission.test.mjs) tests the POST body, cancellation, timeout, retry decisions and first-aid pin selection. The browser check below covers the form and the rendered map.

| Case | What the participant sees |
|---|---|
| AC-1 · Browser reports no connection before the first submission | *Pedido não enviado*. No POST. The description and selected location stay in the form for *Reenviar*. Reconnecting alone sends nothing. |
| AC-1 · Network error, timeout, server failure or invalid reply | An alert warns that the team may have missed the request. The app adds no entry to the list and shows no confirmation. An AbortController cancels the fetch after 15 seconds, including the response body. Leaving the event cancels it immediately. Neither path requires `AbortSignal.any` or `AbortSignal.timeout`. |
| AC-1 · Retry after a lost reply | An unchanged submission reuses the same `clientRequestId`. Reports returns the existing request with 200 if it already saved it, or creates it with 201. Only a participant response with a request UUID, description, known status and valid update time opens the list. A changed description, location or map version gets a fresh ID. |
| AC-1 · Retry blocked after a lost reply | An offline retry, gateway limit or access refusal cannot rule out a previous save. Keep the ID and direct the participant to *Os meus pedidos* before editing. |
| AC-1 · Invalid input or conflicting ID | A 400 asks the participant to check the description and location. A 409 means the ID belongs to different content. Discard it so the next manual attempt uses a new ID. |
| AC-2 · A map is loaded | The form uses its current map to show crosses and names for every `FirstAid` point. If there are none it says so. The zoom controls have their own column. |
| US-23 refusals | 429 retains the wait time from `Retry-After`. A 422 clears the stale selection and refreshes the map. A 401, 403 or 404 reports that submission is unavailable. |

The draft stays in memory in the current event. Leaving the event or reloading the page discards it. No background queue, persistent location storage or new logging is introduced. Online calls use the existing authenticated event endpoint and its correlation ID. An offline attempt never reaches the gateway.

## Browser check

1. Load a published event with two first-aid points and a stage. Open *Pedir ajuda*, describe the problem and pick a point.
2. Switch the browser offline and submit. Check the alert, both crosses and names, the selected location and the text. No stage pin or success notice should appear.
3. Reconnect and use *Reenviar*. Drop the reply after the server saves the request. Retry unchanged and verify that both POSTs use the same ID and only one saved request appears.
4. Repeat with the retry held open and then refused with 429. The old alert disappears while sending. The refusal retains the earlier uncertainty and the wait time. A 409 on the next attempt must change the ID on the following POST.
5. Repeat offline with no first-aid points. Check the message *Não há postos de primeiros socorros assinalados neste mapa.* and the absence of first-aid pins.
