# Usability test and accessibility review (NFR-23, NFR-25)

[Issue #284](https://github.com/tomasoliveira21/LABDSOF/issues/284), Tiago Teixeira. **State on 2 January 2027:**

| Part | State |
|---|---|
| NFR-25, keyboard | Done on 2 January 2027: ten defects found, all corrected (§1) |
| NFR-25, screen reader | **Not done.** Needs a person who listens; script in §2 |
| NFR-23, usability test with students | **Not done.** Needs students; script in §3 |

## 1. Keyboard check

**How:** Chrome driven only with the keyboard by a script, on a local Compose stack with synthetic data, at 1280 px and at 390 px. After each step the script read which element had the focus. Nobody watched a person do it. Each defect below was seen in the page before the correction.

| # | Page | Defect | WCAG 2.1 | Correction |
|---|---|---|---|---|
| K1 | Venue map | Choosing a place in the list removed the list, and the keyboard started again at the top of the page | 2.4.3 | The focus goes to the name of the place |
| K2 | Venue map | The same with *Ver pontos* | 2.4.3 | The focus goes back to the place in the list |
| K3 | Venue map, phone | The sheet of a place opened without the focus, over a page the keyboard still walked through | 2.4.3 | The sheet is a modal dialog, as in the control room |
| K4 | Venue map, phone | Escape did not close that sheet, and closing it lost the focus | 2.4.3 | Escape closes it, and the focus goes back to the pin, or to the name of the place when it was opened from the list |
| K5 | Map, everywhere | *Ampliar mapa* turned disabled at the maximum zoom and lost the focus | 2.4.3 | It stays in the keyboard's path, marked as not available |
| K6 | Ask for help | Moving the point with the arrows told a screen reader nothing | 4.1.3 | It says where the point is, in % of the map |
| K7 | Ask for help | After a request failed, the focus was outside the form | 2.4.3 | The focus goes to the message, next to *Reenviar* |
| K8 | My requests | *Fechar detalhe* lost the focus | 2.4.3 | The focus goes back to *Ver detalhe* |
| K9 | Control room | *Marcar como visto* lost the focus; the other actions of the request use the same code | 2.4.3 | The focus goes to *Detalhe do pedido*, or to the message when the action fails |
| K10 | Control room, phone | Closing the request lost the focus | 2.4.3 | The focus goes back to the request in the queue |

K7 was read in the code, not seen before the correction; the test covers it now.

**No defect found in:** the visible focus and the order of the stops in the help form and in the control room, the way out of the form with Escape, and the width of 320 px (no page scrolls sideways).

**Tests:** [`keyboard.spec.mjs`](../../../frontend/e2e/keyboard.spec.mjs), in CI with the other browser checks. Its keyboard tests fail without the corrections. A fourth test checks that a long place name stays clear of the close button of the sheet. axe finds no violation in the sheet, the help form, the participant's request and the control room's request, the last one also at 390 px.

## 2. Screen reader: script

NVDA with Chrome on Windows, sound on, screen off or not looked at. One line for each step: *what was heard*, *pass or fail*. TalkBack or VoiceOver on a phone is a good second pass.

| # | Page | Step | Passes when |
|---|---|---|---|
| S1 | Venue map | Go through the page with H and Tab | The title, the filters with *pressed* or not, and each pin with its name are heard |
| S2 | Venue map | Filter by a type the map does not have | The message is heard without moving |
| S3 | Venue map | Choose an entrance with a status | The name, the status and the time are heard |
| S4 | Ask for help | Open the form | *Pedir ajuda, caixa de diálogo* is heard, and then the field with its label |
| S5 | Ask for help | Mark the place with Enter and the arrows | Each move says where the point is. **Judge also:** is a % of the map enough to say where you are? |
| S6 | Ask for help | Send | *Pedido enviado* is heard |
| S7 | Control room | Go through the queue | Each request says its status, text and priority |
| S8 | Control room | Open a request, mark it as seen, route it | Each notice is heard, and the title of the request after it |

| Date | Who | Reader and browser | Step | Heard | Result |
|---|---|---|---|---|---|
| | | | | | |

## 3. Usability test with students: script

**Question:** is the median time from opening *Pedir ajuda* to the request sent ≤ 30 s (NFR-23, SC11)?

**Who:** at least 5 students who never used Farol and are not in the team. With so few, the median says whether the target is plausible, not what every participant would do; write the number next to the result.

**Prepare:** the local stack, one published event with a map and its reference points, and a participant account already signed in, on the map page. The participant uses a phone. Over `http`, the browser only gives the location and the sign-in on `localhost`, so connect an Android phone by USB and run:

```sh
adb reverse tcp:3000 tcp:3000
adb reverse tcp:8080 tcp:8080
adb reverse tcp:8180 tcp:8180
```

Then open `http://localhost:3000` on the phone. This was not tried yet: try it before the day. Without an Android phone, use Chrome on the laptop at 390 px and say so in the results, because typing is faster there. An account sends 5 requests in ten minutes at most, so change the account after the fifth.

**Say to each one (Portuguese, always the same words):**

> Estás na Queima. Uma amiga tua sentiu-se mal e está sentada no chão, ao pé do palco. Pede ajuda à organização com esta aplicação. Não estamos a avaliar-te a ti, estamos a avaliar a aplicação. Podes parar quando quiseres.

Do not help or point. Start the stopwatch at the tap on *Pedir ajuda* and stop it when *Pedido enviado* shows. Someone who gives up, or needs help, counts as *not completed*: no time, and the number goes next to the median.

**Ask at the end:** "O que foi mais difícil?" and "De 1 (muito difícil) a 5 (muito fácil), como foi pedir ajuda?"

**Record:** no name, e-mail or photo. P1, P2 and so on.

| P | Date | Device | Time (s) | Completed without help | Location: phone or by hand | Ease (1 to 5) | What was difficult |
|---|---|---|---|---|---|---|---|
| | | | | | | | |

**Result:** median — s, n = —, not completed —.
