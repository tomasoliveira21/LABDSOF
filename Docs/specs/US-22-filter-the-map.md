# US-22 · Filter the map by type of place

> **Issue:** [#95](https://github.com/tomasoliveira21/LABDSOF/issues/95) · **Type:** user story (F5, Venue map) · **Part:** web app, *Mapa* · **Owner:** Tiago Teixeira
> **Sources:** issue #95; [`features.md`](../Product/features.md) US-22; [US-21](US-21-open-the-venue-map.md) §6; mockup [US-22](../Product/mockups/US-22-filter-map.svg).
> **Base:** `main` at `7e93350`. Dependency US-21 (#70) is merged.

## 1. Source

**Story:** as a **participant** (P1 · Rita), I want to filter the map by a type of place (WC, first aid, entrance, transport stop), so that I find it quickly.

| # | Acceptance criterion | Tests |
|---|---|---|
| AC-1 | Given the map has first-aid points, when I filter by *first aid*, then only those points are highlighted | `mapFilter.test.mjs`, `phone.spec.mjs` |
| AC-2 | Given the map has no point of the type I filter by, when I filter, then I see a message saying so | the same two |

**What was already there:** the page of #277 had filters. *Apoio* showed first aid **and** information, so AC-1 failed. For AC-2, the message was the same for every type and was in the list below the map, off the screen on a phone. No test covered either.

**Not in it:** the API. The page already has every point with its type, so the filter works in the browser, and offline too, on the saved map. Nothing new is read, so there is no new permission to check and nothing to log.

## 2. Decisions

| # | Decision | Why |
|---|---|---|
| D1 | **The other points leave the map while a filter is on**, instead of being dimmed | It is how the page worked. On a phone, dimmed pins still cover the ones being looked for and still take taps. *Tudo* brings them back |
| D2 | **One filter per type:** *Entradas*, *Palcos*, *WC*, *Primeiros socorros*, *Informações*, *Paragens*. Points of type *Outro* only show in *Tudo* | AC-1 says *only those points*. A filter called *Outro* would not help anyone find a place |
| D3 | **A filter stays available when the map has no point of its type** | Hiding it would leave the participant wondering whether the app forgot the WCs. AC-2 asks for the answer |
| D4 | **The message is above the map, names the type and is a `status`** for screen readers. The empty list is not shown. With no filter and no points, it says that the map has no points yet | It must be seen without scrolling, next to the button just pressed |

## 3. Edge-case matrix

| Case | Expected | Test |
|---|---|---|
| First aid and information on the same map, filter *Primeiros socorros* | Only the first-aid points | `mapFilter.test.mjs` · `US-22 AC-1 …` |
| Each of the other filters | Its type and no other | the same |
| *Tudo* | Every point, *Outro* included | `mapFilter.test.mjs` · `US-22 D2 …` |
| The map has no WC, filter *WC* | No pin, and "Este mapa não tem nenhum ponto do tipo «WC»." | `mapFilter.test.mjs`, `phone.spec.mjs` · `US-22 AC-2 …` |
| The map has no points at all | "Este mapa ainda não tem pontos de referência." | `mapFilter.test.mjs` |
| Filter after an empty result | The message goes and the pins are back | `phone.spec.mjs` |
| Seven filters on a phone | They wrap; the page does not scroll sideways | `phone.spec.mjs` |

## 4. Handoff

- **31 December 2026:** the type check, the build and the 151 tests of the web app pass. The page was looked at in Chrome at 390 px, with sample points.
- `phone.spec.mjs` (WebKit, iPhone 13) was not run locally; the *Build and check the stack* job of the pull request runs it.
