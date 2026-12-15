# What the Sprint 2 presentations must contain, 15 December 2026

**Recorded:** 15 December 2026 · **Source:** the professor's message to the students about the Sprint 2 presentations, relayed by Tiago Teixeira on 15 December 2026. No meeting was held.

## 1. The format

The presentations are online and split into a T part and a PL part, as for Sprint 1.

| Class | Time | Content |
|---|---|---|
| **T** | 20 min | Recap of the product vision · functional demo (video) · previous sprint: burndown chart and retrospective · next sprint: high-level presentation of the full sprint scope and the actions from the retrospective |
| **PL** | 30 min | Previous sprint: technical presentation (design, implementation, validation) of **one** user story per team member, *have you complied with the Definition of Done?* · next sprint: low-level presentation (analysis, acceptance criteria) of **one** user story per team member, *have you complied with the Definition of Ready?* |

## 2. What it changed

| # | Finding in the Sprint B decks of #290 | Change |
|---|---|---|
| 1 | The burndown, the retrospective and its actions were in the PL deck, and the Sprint C stories with their Definition of Ready were in the T/TP deck | Both decks rebuilt from the full deck in the order above: T/TP has 11 slides, PL has 15 |
| 2 | No slide recapped the product vision | New T/TP slide 2, from [`product-vision.md`](../Product/product-vision.md) §1–3 |
| 3 | There was no functional demo | New T/TP slide 3 with the scenes of the demo video (5 min 32 s, no sound). The video file is larger than GitHub's 100 MB limit, so the deck in the repository shows a still image and the deck with the video is kept outside it |

## 3. Open points

- [x] Insert the demo video on T/TP slide 3: done on 15 December 2026 in the copy used to present.
- [ ] The video has no sound and does not show a request without an AI suggestion: whoever presents it narrates it and says so.
- [ ] Definition of Ready of the Sprint C stories in the PL deck: US-23 AC-2 (ADR-007 placement, not on the board) and US-42 (blocked by US-39) are not *Ready*; US-37 has one acceptance criterion in the issue; US-25 has its dependency box to tick. Either close the gaps before the presentation or choose stories that are *Ready*.
- [ ] Tomás's Sprint B slide presents #268, which is a task, not a user story, and its browser flow is a rehearsal, not an automated test (`~` in the Definition of Done).
