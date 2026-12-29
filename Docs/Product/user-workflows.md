# Main User Workflows

> LABDSOF 2026/27 · Sprint 1 · Assignment §5.4 and §7.1.2 (deliverable 4, *Principal user journeys*)
> **Status:** draft. The three journeys in the report (*Main user journeys*) are expanded here into step-by-step flows with diagrams. Steps that are not in the report are marked **[PROPOSED]**.
> **Personas:** [`personas.md`](personas.md) · **Features:** [`features.md`](features.md) · **Domain terms:** [`domain-model.md`](../Technical/domain-model.md)
> Diagrams use Mermaid, which GitHub renders directly.

## Overview

| ID | Journey | Persona | Source in the report | Demo priority |
|---|---|---|---|---|
| **W2** | **Participant asks for help** | P1 → P2 → P5 | Third journey (help request) | **1, the core journey** (links both sides of the product) |
| W3 | Control room handles a help request | P2 → P5 | Third journey | 1 (continuation of W2) |
| W1 | Participant finds information | P1 | First journey | 2 |
| W4 | FarolAdmin creates an event, EventAdmin sets it up | P4 → P3 | Second journey | 3 |
| W5 | Team publishes a live update | P3 → P1 | Second journey ("updates information during the night") | 4 |
| W6 | Participant loses the network | P1 | Risks: congested network, offline mode (report §5) | Could (F11). Assignment §6.8 is covered by scenarios D1 and D2 ([`features.md` §3.1](features.md#31-degraded-mode-scenarios-decided-9-october-2026)) |
| W7 | Participant reports a problem and earns a badge | P1 → P2 → P5 | Engagement mechanism ([`features.md` §6](features.md#6-ethical-engagement-mechanism-community-reports-and-badges)) | Required by assignment §5.5 |
| W8 | Participant checks in at the venue | P1 | Attendance badges (F15, F16) | Should |

For the 5–7 minute presentation, **W2 + W3 tell the whole story**: a participant asks for help, and the event team sees it on the map, prioritises it and routes it.

## Complete journeys (BPMN)

Added after the presentation of 12 October 2026 (professor feedback): one BPMN diagram per core journey, from the participant's first tap to the end, with one lane per actor. The Mermaid diagrams in W1–W8 stay as the step-by-step detail. Who receives what is in [`features.md` §4.3](features.md#43-who-receives-what-and-who-acts). The lanes are personas, and since 22 October 2026 they are jobs given by team permissions, not roles ([`features.md` §4.2](features.md#42-teams-and-permissions)): P2 stands for the members with `HelpRequests.Triage` or `Reports.Review`, P5 for the members with `HelpRequests.Respond` or `Reports.Respond`.

### Help request, end to end (W2 + W3)

![Help request journey in BPMN](bpmn/help-request-journey.svg)

- The request reaches the control room **at once**. The AI suggestion runs in parallel and never holds it back (scenario D1).
- The **operator decides** (category, priority, team, whether someone must go); the **responder acts** (accepts, goes to the point, resolves).
- The participant sees two changes: *On the way* and *Resolved*.
- Field teams see a routed request in their list on the phone, by polling; there is no push alert (US-29, US-31, guide C5).
- Not drawn, to keep it readable: the *Seen* and *Closed* statuses (see W3); the help-request consent was declined, the request fails or the rate limit is reached, where the app shows the first-aid points instead (NFR-19, US-23, US-25).

### Community report, end to end (W7)

![Community report journey in BPMN](bpmn/report-journey.svg)

- A report skips the shared queue: its **type** says who is responsible, so it goes straight to the members with `Reports.Review` for that type ([`features.md` §4.3](features.md#43-who-receives-what-and-who-acts)).
- The **reviewer decides**: confirms or rejects, if needed after a team with `Reports.Respond` checks on site. A member of that team **acts** when the problem needs fixing.
- Not drawn: the team unconfirms a report later (see W7).

**Files:** [`bpmn/`](bpmn/) has each diagram as `.bpmn` (BPMN 2.0; open and edit it in [bpmn.io](https://demo.bpmn.io) or Camunda Modeler) and as `.svg` (for reading here). After editing a `.bpmn`, export the SVG again. These diagrams are for the documentation, not the slides: they are too detailed to read on a projector.

---

## W1 · Participant finds information

Source: report, first journey: *"opens the web application through a link or QR code, selects the event, checks the map, finds entrances, services, transport options and safety information"*.

```mermaid
flowchart TD
    A["Scans QR code or opens link"] --> L{"Logged in?"}
    L -- No --> M["Logs in, or creates an account (F1, F2)"] --> B
    L -- Yes --> B{"Link already points to an event?"}
    B -- Yes --> D["Event home: map + latest announcements"]
    B -- No --> C["Chooses the event from the list"] --> D
    D --> E["Map: entrances, stages, WC, first aid, stops"]
    D --> F["Transport home: shuttles, temporary stops, link to Google Maps"]
    D --> G["Safety information and Ask for help"]
    E --> H["Every item shows 'updated at HH:MM'"]
    F --> H
```

**Login is mandatory** (decided 9 October 2026): the participant logs in once and stays logged in on the device; one account works for every event. **[PROPOSED] details:** an event-specific QR code skips the selection step; the last-update time on every item comes from the risk "information that is out of date can make things worse" (report §5).

## W2 · Participant asks for help (core journey)

Source: report, third journey: *"When a participant sends a help request, the event team receives it with context and location, assesses its priority and routes it to the right operational team."* The AI step is the **help-request triage** chosen by the team ([`features.md` §5](features.md#5-ai-assisted-workflow-help-request-triage)); the suggestion must arrive within 30 s (SC3), otherwise the fallback applies.

```mermaid
sequenceDiagram
    actor P as Participant (Rita, logged in)
    participant App as Participant web app
    participant Inc as Reports service
    participant AI as AI triage
    participant BO as Backoffice
    actor O as Control room (Miguel, HelpRequests.Triage)
    actor R as Field team (Inês, HelpRequests.Respond)

    P->>App: Taps "Ask for help"
    P->>App: Writes a short description, marks location on map
    App->>Inc: Submit help request
    Inc-->>App: Request received, status Submitted
    App-->>P: Confirmation and live status
    Inc-->>BO: New request for this event (next poll)
    BO-->>O: Request appears on list and map at once
    Inc-)AI: Request submitted (asynchronous, in parallel)
    alt AI available
        AI--)Inc: Suggested category and priority, with a reason
        Inc-->>BO: Suggestion added to the request (next poll)
    else AI unavailable or times out
        Inc->>Inc: Fallback: "Not triaged", description only, order of arrival
    end
    O->>BO: Acknowledges, accepts or sets category and priority, routes it to a team
    BO->>Inc: Status Seen, field task for the team
    Inc-->>R: Appears on the phone of the team's members (next poll), with the point on the map
    R->>Inc: Accepts
    Inc-->>App: Status On the way
    App-->>P: "Help is on the way"
    R->>Inc: Marks it resolved after helping
    Inc-->>App: Status Resolved
```

**Rules from the repository:**
- Location is marked on the map by the participant and shared only with the request (annex C6, SafeZone pattern). Survey Q10: 71 % would share the phone's location; product decision 4 of 30 October 2026 (report, *User Research*) asks for it first, with the map as the fallback. Phased on 1 November 2026 (#175): this journey uses the map in Sprint B; the phone's location comes from Sprint C, after [ADR-007](../Technical/adr/0007-venue-map-representation.md) and [assessment M-1](../Technical/security-and-privacy-assessment.md#6-data-minimisation-measures) are amended. Both were amended on 18 December 2026, and the pages follow in the [spec of #251](../specs/US-23-AC-2-phone-location-pages.md).
- The AI only **suggests** the category and the priority, from the participant's description; it never overwrites a member's decision (annex C9, NFR-22). The default team follows from the category (features §4.2). Decided on 15 November 2026 ([record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md), decision 1).

**[PROPOSED]:** the participant sees the status of their request (the market annex notes that no current channel shows the status of a request, §4 *UX* row).

## W3 · Control room handles a help request

Lifecycle of a help request. The report says the team *"assesses its priority and routes it to the right operational team"*, but does not define statuses. **One status set decided on 15 November 2026** ([record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md), decision 6, #177), with the triage as a separate state; the transitions are the proposal of the record (§4), to confirm in #198. This replaces the earlier proposal (`Triaged`, `Acknowledged`, `Dispatched`, `Cancelled`, `Duplicate`).

```mermaid
stateDiagram-v2
    [*] --> Submitted
    Submitted --> Seen: control room acknowledges it (US-28)
    Seen --> OnTheWay: a field-team member accepts the routed task (US-32)
    OnTheWay --> Resolved: that member marks it resolved (US-33)
    OnTheWay --> Seen: the task is cancelled (team deleted, US-16)
    Submitted --> Closed: control room closes it (US-30)
    Seen --> Closed
    OnTheWay --> Closed
    Resolved --> Closed
    Closed --> [*]
```

Routing to a team (US-29) creates a field task and keeps the status. The triage runs beside it:

```mermaid
stateDiagram-v2
    [*] --> Pending
    Pending --> Suggested: valid AI answer within 30 s (US-34)
    Pending --> NotTriaged: still Pending 30 s after submission, derived when read (US-36)
    Suggested --> Accepted: control room takes the suggestion (US-35)
    Suggested --> Changed: control room sets other values (US-35)
    NotTriaged --> Changed: control room sets category and priority by hand
```

Steps:
1. A new request appears on the list and the venue map of every member with `HelpRequests.Triage` (the control room, P2), with its description, location, time and, if available, the AI's suggested category and priority (US-26, US-27).
2. A control-room member acknowledges it and accepts or changes the category and priority (US-28, US-35); without a suggestion, they set both (US-36).
3. They route it to a team of the event with `HelpRequests.Respond`, by default the team that handles its help category (e.g. *Nursing* for `Health`; [`features.md` §4.2](features.md#42-teams-and-permissions), US-29), or handle it directly. The request appears on the phone of that team's members (P5, US-31); the first one who accepts it sets it *On the way* (US-32).
4. Every change is recorded with who and when (audit, assignment §6.6).
5. The team member who accepted it closes it as resolved (US-33), or the control room closes it, if it was handled from there (US-30).

> ⚠️ **GAP:** the role model is confirmed (features §4, 15 November 2026), each event creates its own teams, and the status set is decided (decision 6 of the [record](../Meetings/2026-11-15-sprint-a-review-and-sprint-b-planning.md)); who closes a request in practice is still an assumption. Needed: the answers to the security and nurses questionnaires (#207), which replace the interview with the security volunteer (report §4), to confirm how requests are handled today and which teams the pilot set-up should have (features §4.4).

## W4 · FarolAdmin creates an event, EventAdmin sets it up

Source: report, second journey: *"creates or selects an event in the backoffice, uploads or configures the venue map, adds key points such as entrances, stages, toilets, first aid and transport stops"*.

```mermaid
flowchart TD
    R["Organisation asks Farol for an event"] --> V["FarolAdmin (Daniel) verifies the requester"]
    V --> N["FarolAdmin creates the event as a draft and names its first EventAdmin (US-06)"]
    N --> A["EventAdmin (Sofia) logs in to the backoffice"]
    A --> B["Completes the event: dates, nights (US-10)"]
    B --> C["Uploads venue map: image or PDF (US-19)"]
    C --> D["Places points of interest: entrances, stages, WC, first aid, stops (US-20)"]
    D --> E["Adds transport: shuttles, temporary stops, schedules (US-37)"]
    E --> G["Creates the event's teams, e.g. Control room, Nursing, Security (US-16)"]
    G --> P["Gives each team its permissions and help categories (US-17)"]
    P --> H["Publishes the event: QR code and link generated (US-11)"]
    H --> J["Team members join with the QR code or link, as RegularUsers (US-12)"]
    J --> F["Adds them to their teams; may make other members EventAdmin (US-18, US-15)"]
```

**[PROPOSED]:** the steps *create teams*, *set their permissions*, *add members to teams* and *publish with QR code* are not in the report but are needed for per-event permissions (report, *Product vision*) and for routing (W3). Since 22 October 2026 the teams are not fixed: each event creates its own from the permission list in [`features.md` §4.2](features.md#42-teams-and-permissions); §4.4 has a suggested set-up for the Queima. People join the event first (US-12) and are added to teams after, because only members of the event can be in its teams (US-18).

**[PROPOSED] 10 October 2026:** the first three steps (request, verification, creation by the FarolAdmin, persona P4) are not in the report either. Farol hosts many festivals, so an event can only be created for a verified organisation, and its EventAdmins manage only that event (F3, US-06; roles in [`features.md` §4](features.md#4-roles-teams-and-permissions-22-october-2026)). The FarolAdmin never sees the event's help requests or reports. To confirm with the team (personas PE-5).

## W5 · Team publishes a live update

Source: report, *"updates information during the night"*; root cause 2.

```mermaid
sequenceDiagram
    actor A as EventAdmin (Sofia, or a member with Announcements.Publish)
    participant BO as Backoffice
    participant Ev as Events service
    participant App as Participant web app
    actor P as Participant

    A->>BO: Publishes "Gate 3 closed, use Gate 1"
    BO->>Ev: Save announcement with timestamp
    App->>Ev: Polls the event's announcements
    Ev-->>App: New announcement for this event
    App-->>P: Banner with the message and "updated at HH:MM"
```

## W6 · Participant loses the network (F11, Could)

Source: report §5, technical risks (*"Congested mobile network at the venue: requires caching, offline mode and short messages"*); assumption A8; assignment §6.8.

```mermaid
flowchart TD
    A["Participant opens the app"] --> B{"Network available?"}
    B -- Yes --> C["Fresh data, saved to the device cache"]
    B -- No --> D{"Event cached on this device?"}
    D -- Yes --> E["Map and information from cache, labelled 'data from HH:MM'"]
    D -- No --> F["Message: no connection, look for staff or go to the nearest first aid"]
    E --> G{"Participant asks for help?"}
    G -- Yes --> H["Request cannot be sent: show nearest first aid on the cached map"]
```

**[PROPOSED]:** help requests are **not** queued silently while offline, because a request that looks sent but is not is worse than an honest failure ("fail safely", assignment §6.8).

**Decided (9 October 2026):** network loss is **not** one of the degraded-mode scenarios of assignment §6.8, and F11 is a Could. The §6.8 scenarios are **D1 AI triage unavailable** and **D2 transport source unavailable** ([`features.md` §3.1](features.md#31-degraded-mode-scenarios-decided-9-october-2026)).

## W7 · Participant reports a problem and earns a badge

Source: engagement mechanism decided by the team on 8 October and detailed on 9 October 2026 ([`features.md` §6](features.md#6-ethical-engagement-mechanism-community-reports-and-badges)). The participant is logged in; badges belong to the account.

```mermaid
flowchart TD
    A["Participant taps Report"] --> B["Chooses type: queue, WC, water, crowd, hazard, transport, wrong info"]
    B --> C["Marks the point on the venue map"]
    C --> D["Sent to the members with Reports.Review for its type (Pending)"]
    D --> K{"Reviewer can check it from the control room?"}
    K -- No --> L["A team with Reports.Respond checks it on site"] --> E
    K -- Yes --> E{"Reviewer confirms it?"}
    E -- Yes --> F["Shown on everyone's map with its time, until it expires"]
    F --> G["Reporter's count goes up; badge tier when a level is reached (Wood 1 … Diamond 500+)"]
    F --> M{"Does the team need to act?"}
    M -- Yes --> N["A member of a team with Reports.Respond fixes it and marks it Resolved: off the map, still counts"]
    E -- No --> H["Rejected, or expires unconfirmed: no badge"]
    F --> I{"Team unconfirms it later?"}
    I -- Yes --> J["Removed from the map; count goes down; tier recalculated"]
```

Urgent situations about a person are **not** reports: the app sends the participant to *Ask for help* (W2).

## W8 · Participant checks in at the venue (F16, Should)

Source: attendance badges decided on 9 October 2026 ([`features.md` §6.3](features.md#63-badges-decided)).

```mermaid
flowchart TD
    A["Participant, logged in, scans the QR code at the venue entrance"] --> B{"Event running today?"}
    B -- No --> C["Event opens; no check-in recorded"]
    B -- Yes --> D{"Already checked in to this event?"}
    D -- Yes --> E["Nothing changes"]
    D -- No --> F["'Checked in': event counts as attended"]
    F --> G["Event attendance badge moves up a tier when a level is reached"]
```

Opening the event at home or from a link never counts as attendance.
