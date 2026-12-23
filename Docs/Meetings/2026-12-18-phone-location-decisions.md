# The phone's location when asking for help (US-23 AC-2), 18 December 2026

**Recorded:** 18 December 2026, with #251 · **Decided by:** Bruno de Abreu Lopes, the story's owner (Sprint C split, [record of 15 December 2026](2026-12-15-sprint-c-planning.md), decision 1), for the team's review in the pull request of #251 · **No meeting was held.** · **Sources:** [issue #251](https://github.com/tomasoliveira21/LABDSOF/issues/251); decision 5 of the [Sprint C planning](2026-12-15-sprint-c-planning.md) (three reference points and an affine transform); [ADR-007](../Technical/adr/0007-venue-map-representation.md) (*Open points*, phone location note of 1 November 2026); [security and privacy assessment](../Technical/security-and-privacy-assessment.md) M-1 and M-10; the [Definition of Ready](../Process/definition-of-ready-and-done.md#definition-of-ready-backlog-item).

## 1. Why

Decision 5 of 15 December 2026 chose how a phone position is placed on a map version, but #251 was still not *Ready*. Where the conversion runs, what Reports stores, the thresholds of AC-3, how reference points behave across map versions, who sets them, the size of the story and what the control room sees were all still open. Without them, the mockups, the ADR and the assessment could not be written.

## 2. Decisions

| # | Question | Options | Decision |
|---|---|---|---|
| 1 | Where the phone's position becomes a point on the map | (a) in the browser: the phone receives the map version's reference points, converts its position and sends only the normalised point and its accuracy; (b) on the server: Reports receives latitude and longitude and converts them | **(a)**. The raw position never leaves the phone, and the request's `location` keeps its form (`mapVersion`, `x`, `y`). M-1 changes only to allow the phone's position as a source |
| 2 | What Reports stores | (a) the normalised point and the accuracy; (b) also latitude and longitude | **(a)**, which follows from 1. Reports stores the point, the accuracy in metres and the source (`Gps` or `Map`). No geographic coordinates are stored or logged anywhere |
| 3 | "Too inaccurate" (AC-3) | 25 m, 50 m, 100 m | **50 m.** A position whose reported accuracy is above 50 m is not used, and the participant marks the place on the map |
| 4 | "Outside the venue" (AC-3) | (a) the converted point falls outside the map image (x or y outside 0 to 1); (b) a venue outline drawn by the EventAdmin | **(a)**. It needs nothing new. An outline can come later if a map image is much larger than the venue |
| 5 | Reference points and new map versions | (a) a new version starts with none; (b) they are copied from the previous version | **(a)**. A new image can have another scale or framing. Until its points are set, the version works as today: the participant marks the place on the map. Points of interest are still copied (ADR-007, decision 3) |
| 6 | Who sets the reference points, and where | EventAdmin or `Map.Edit`, on the map's backoffice page | **`Map.Edit` (and the EventAdmin)**, as the points of interest of US-20, on the backoffice map page of the version. Each point is a place on the image and its latitude and longitude typed by the member. The three points must not lie almost on one line, or the transform is refused |
| 7 | The size of the story | (a) one story; (b) split into the reference points (Events and its page) and the phone's location (web app and Reports) | **(a) one story, one pull request**, by the owner of Reports, reviewed by the owner of Events (as decision 5 of 15 December 2026 says) |
| 8 | What the control room sees (AC-2) | (a) the point; (b) the point with an accuracy circle | **(b)**: a circle converted to the map's scale from the transform, and a label saying the source (*Telemóvel · ± 12 m* or *Marcado no mapa*) |

## 3. Consequences

- **The phone pages need the reference points of the map version.** They are read through Events with the map version, as the image is today: not personal data.
- **The demo runs on the laptop** ([assessment §9](../Technical/security-and-privacy-assessment.md), decision 10 of 15 November 2026). The browser's location API works on `localhost`; the demo and the browser test set the position through the browser (DevTools *Sensors*, Playwright `setGeolocation`), so the outside, inaccurate and refused cases can all be shown.
- **Logs:** no latitude or longitude, and no point either, as today (M-10).

## Applied

- [ADR-007](../Technical/adr/0007-venue-map-representation.md): decision 6 and the open point closed.
- [Assessment](../Technical/security-and-privacy-assessment.md) M-1.
- [Domain model](../Technical/domain-model.md): `ReferencePoint` on `VenueMapVersion`, the source and accuracy of a help request's location.
- [Mockups](../Product/mockups/US-23-AC-2-phone-location.svg) of every state, linked from #251.
- Issue #251: dependencies, the board box and the Definition of Ready.
