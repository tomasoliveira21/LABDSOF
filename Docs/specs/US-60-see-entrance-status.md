# US-60 · See the status of each entrance

> **Issue:** [#119](https://github.com/tomasoliveira21/LABDSOF/issues/119) · **Type:** user story (F17, Should) · **Part:** web app, *Mapa* · **Owner:** Tiago Teixeira · **Spec rules:** [README](README.md)
> **Sources:** issue #119; [`features.md`](../Product/features.md) US-60 and §6.1; specs [US-59](US-59-set-entrance-status.md), [US-22](US-22-filter-the-map.md) and [US-46](US-46-weak-network-mode.md); mockup [US-60](../Product/mockups/US-60-see-entrance-status.svg).
> **Base:** the branch of US-59 (#118), with that of US-22 (#95) merged, because all three change the map page. It is merged after both.

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to see the status of each entrance, so that I choose a gate with a shorter queue.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given the team marked Gate 2 as "long queue", then I see it on the map with the time of the update | `entranceView.test.mjs`, `desktop.spec.mjs` |

**Not in it:** the API, which US-59 delivers: the map every member already reads carries the status, so there is no new permission to check and nothing to log. Also not in it: notices when a status changes, and the entrances ordered by queue.

## 2. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The status is written under the entrance's pin**, with the time: *Fila longa · 23:15*. The list and the details have the whole sentence, and so does the name a screen reader gives the pin | The criterion says *on the map*. A colour alone is not enough for whoever does not tell red from green (NFR-25) |
| D2 | **After 30 minutes a queue says *pode ter mudado*** and loses its colour, but does not disappear. *2 January 2027 (review of #356):* a **closed** entrance does not get old: it keeps its colour and its time until the team changes it | 30 minutes is how long a report of a queue lasts (features §6.1). US-59 D7 keeps the status and leaves this to the page. A gate closed for the night is not a queue that changes in half an hour. *Proposed* |
| D3 | **An entrance with no status shows nothing** | *Sem estado* on every gate would be noise until the team uses it |
| D4 | **The page does not read the map again by itself.** It reads it when it opens, when the participant comes back to *Mapa* from another tab of the event *(2 January 2027, review of #356)*, and with *Atualizar mapa*; the time of the data is above the map | Every open phone asking again adds to a gateway that held 200 requests a second in our test (#282). If the team wants it live, the cheaper way is to send it with the notices the page already asks for every 10 s |
| D5 | **The saved copy for a weak network keeps the status**, with its time | Offline is when people are at the gate. D2 marks it when it gets old |

## 3. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| Porta 2 set to *long queue* by the team | On the participant's map, with the time | `desktop.spec.mjs`, `entranceView.test.mjs` · `US-60 AC-1 …` |
| Exactly 30 minutes, and one second more | As it was; *pode ter mudado* | `entranceView.test.mjs` · `US-60 D2 …` |
| A closed entrance, hours later | As it was | `entranceView.test.mjs` · `US-60 D2 a closed …` |
| The status changes while the participant is in *Avisos* | The new one is there when they come back to *Mapa* | `desktop.spec.mjs` |
| Back on *Mapa* while the full image downloads, or from a staff view | The download goes on and the map is read after it; one read | `desktop.spec.mjs` · `US-60 D4 …` |
| A page left open | Checked again each minute | By reading; no test |
| A status of another day | The tag has the day | `entranceView.test.mjs` · `US-60 D2 …` |
| No status, or a place that is not an entrance | Nothing | `entranceView.test.mjs` · `US-60 AC-1 a place …` |
| An entrance at the edge of the map | The tag turns inwards and is not cut | Looked at in Chrome |
| No network, after the map was read | The status with its time | `weakNetwork.test.mjs` · `US-60 D5 …` |

## 4. Handoff

- **31 December 2026:** the type check, the build and the 160 tests of the web app pass. The page was looked at in Chrome at 390 px with sample statuses: no tag is cut and the page does not scroll sideways. The zoom buttons can cover a tag on the right side, as they already cover pins; the list has the same text.
- The new part of `desktop.spec.mjs` was not run locally; the *Build and check the stack* job of the pull request runs it.
