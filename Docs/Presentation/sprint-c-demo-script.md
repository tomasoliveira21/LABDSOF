# Live demo script, final presentation (Sprint C)

Seven minutes, slide 4 of the [Sprint C deck](Farol_Sprint_C_Presentation.pptx). One person drives, another speaks. Everything runs on one laptop, on `localhost`, with test accounts and synthetic data ([local delivery](../Technical/local-delivery.md) §8).

**Status, 31 December 2026: rehearsed by a script, not yet by people.** The application of `main` at `cf5d6c6`, with the AI, in Chrome (Playwright), one session per person and both failures live. Two complete passes in a row, each with a new event, had no failed step: 44 s and 55 s from the first scene to the last, without the speech. A third pass, at the pace of the *Time* column and recorded, ended at 6 min 55 s with no failed step. An earlier try of that pass lost the AI suggestion, because the video recorder took the processor (section 2). Every text and button of section 3 was checked. Still to do: rehearse it twice with a clock and the people who present.

| Scene | Planned | The app needed (pass 1 / pass 2) | Left for the speech |
|---|---|---|---|
| Rita arrives | 60 s | 1 s / 1 s | 59 s |
| A friend faints | 165 s | 19 s / 20 s, of which 13 s to 14 s for the AI suggestion | 145 s |
| The AI goes down | 60 s | 12 s / 11 s, *Sem triagem* 4 s to 6 s after sending | 48 s |
| Plans change | 45 s | 11 s / 2 s, the notice 10 s / 1 s after publishing | 34 s |
| Going home | 90 s | 1 s / 22 s, the warning at most 9 s / 22 s after `stop wiremock` | 68 s |

The script types at once and clicks without looking: typing, scrolling and changing windows come out of the last column.

The demo uses only what has a page. Community reports (US-47 to US-52), points of interest and shuttles exist in the API and have no page in the web app yet: the preparation script creates the points and the shuttle, and reports are not shown.

## 1. The day before

1. Use the commit you will show, and rebuild. **`down -v` deletes every local event and account**; take a dump first if you need them ([local delivery](../Technical/local-delivery.md) §6).

   ```sh
   docker compose -f infra/compose.yaml down -v
   docker compose -f infra/compose.yaml up --build --wait
   ```

2. Start the AI. Set `FAROL_AI_URL=http://ai:11434` in `infra/.env` before `up`, then:

   ```sh
   docker compose -f infra/compose.yaml --profile ai up -d
   docker compose -f infra/compose.yaml exec ai ollama pull qwen3:4b   # first time only, needs the internet
   docker compose -f infra/compose.yaml restart reports                # after the pull: Reports warms the model up
   docker compose -f infra/compose.yaml logs -f reports                # wait for "AI model warmed up", up to 3 minutes
   ```

3. Create the event. The script prints the name of the event, the address for each person and the venue QR address. Each run makes a new event with the date and time in its name, so run it again for each rehearsal and open the last one. On Windows the command is `python`, not `python3`.

   ```sh
   python3 -I infra/demo/demo_data.py infra/.env
   ```

4. Record the backup video (section 5) and prepare the backup laptop with steps 1 to 3.

## 2. Thirty minutes before

| Check | How |
|---|---|
| Laptop plugged in, notifications off, no other containers | `docker compose -f infra/compose.yaml ps`: every container healthy |
| Nothing else uses the processor | no screen recording, no video call, no build. The AI needs 11 s to 17 s of its 20 s limit: with three video recorders on the same laptop, one rehearsal lost the suggestion |
| A new event for today, on both laptops | run `demo_data.py` again on each. Its shuttle has departures for 3 hours only, so the event of the day before would show *Sem mais partidas.* In *Os meus eventos*, open the one with the latest time |
| The AI is warm | from Inês's window, area *Participante*, send one help request (mark the place on the map). Wait for its suggestion, close the request in the control room, and put Inês back on *Equipa no terreno* |
| Bus positions are arriving | Rita, *Transportes*: at least one bus, with the current time |
| Internet on | the background of the bus map comes from OpenStreetMap; without it the buses and the list still show |
| Two terminals ready | the commands of scenes 3 and 5 typed, not run |

**Windows.** Use a separate browser profile for each person, because one profile holds one session.

| Window | Account | Page |
|---|---|---|
| Left, phone width (device mode) | `rita@farol.test` | *Os meus eventos*, with the venue QR address ready to paste |
| Right, laptop width | `miguel@farol.test` | *Sala de controlo* |
| Behind, phone width | `ines@farol.test` | *Equipa no terreno* |

The password is `FAROL_DEMO_PASSWORD` in `infra/.env`. Log in to all three before the class comes in, so that no password is typed on the projector.

**Phone position (Rita's window).** Open the browser's developer tools, *Sensors*, *Location*, *Other*: latitude `41.1724`, longitude `-8.6841`, accuracy `12`. Above 50 m the app refuses the position and asks for the place on the map. Allow the location for `localhost` once.

## 3. The demo

| Time | Do | Say | They see |
|---|---|---|---|
| **0:00 Rita arrives** | Rita: open the venue QR address. Press *Ampliar mapa* | "Rita scans the code at the gate. Nothing to install." | *Presença registada*, the map and its places |
| **1:00 A friend faints** | Rita: *Pedir ajuda*, write "A minha amiga desmaiou ao pé do bar", wait for *Estás aqui · precisão ± 12 m*, *Enviar pedido* | "She writes what happened. The phone gives the place, and only a point on the map leaves it." | The request in *Pedidos*, as *Enviado* |
| 1:40 | Miguel: open the new request | "It is already in the control room. The AI is still thinking, and nobody waits for it." If the suggestion is already there: "The AI took seconds, and nobody waited for it." | Description, place, *Telemóvel · ± 12 m* |
| 2:10 | Miguel: when the suggestion arrives, read it, *Aceitar sugestão*. Scroll down: *Primeiros socorros* is already chosen, *Encaminhar pedido*, then the history below it | "The AI suggests. Miguel decides, and the history says who did what." | Category, priority and reason, then the history |
| 3:10 | Inês: open the request, *Aceitar pedido*. Go back to Rita | "Inês is on her way, and Rita knows." | Rita's request: *A caminho* |
| **3:45 The AI goes down** | Terminal: `docker compose -f infra/compose.yaml stop ai`. Rita: send "Alguém caiu na zona do palco" | "Now we break it. This is the moment that matters." | The request at once in the queue, *Sem triagem* |
| 4:15 | Miguel: set category and priority, *Guardar triagem manual* | "No AI, same service." | The values and the history |
| **4:45 Plans change** | Miguel: scroll up, *Avisos*, write "Entrada norte fechada. Usa a entrada sul.", *Publicar aviso*. **Then, at once, in the terminal:** `docker compose -f infra/compose.yaml stop wiremock`. Stay on Rita's window | "One message, every open phone, in seconds." | The notice on Rita's page, up to 10 s later |
| **5:30 Going home** | Rita: *Transportes* | "Buses near the venue, and our own shuttle. These are real positions from October, replayed by a simulator, so that we can switch it off. We just did." | Buses and their time, and the shuttle. The warning may already be there: then join this row with the next |
| 6:15 | Rita: scroll down. Point at the warning, the time and the shuttle | "It says how old the data is. The shuttle is still there." | *Informação em tempo real indisponível*, the last buses, the shuttle |
| **7:00 End** | Back to the slides | "Two failures, and nobody was left without help." | Slide 5 |

The D2 warning takes from a few seconds to about a minute after the source stops ([local delivery](../Technical/local-delivery.md) §8). That is why it stops in scene 4. If the warning is not there at 6:30, go to plan B.

An account can send 5 help requests in 10 minutes. The demo uses 2 of Rita's, so two rehearsals fit in 10 minutes and a third has to wait. The warm-up uses Inês's.

## 4. Afterwards, and between rehearsals

```sh
docker compose -f infra/compose.yaml start ai wiremock
docker compose -f infra/compose.yaml restart reports
docker compose -f infra/compose.yaml logs --since 1m -f reports   # wait for "AI model warmed up"
python3 -I infra/demo/demo_data.py infra/.env
```

**Do not skip `restart reports`.** The model comes back cold, and only the start of Reports warms it up. Without it the first request passes the 20 s limit, Reports stops calling the AI for a while, and the next requests read *Sem triagem* too (seen in the rehearsal). The buses and the AI are back within two to three minutes. A new event is enough: `down -v` is not needed again.

## 5. Plan B

| If | Then |
|---|---|
| A step gives nothing after 20 s | Say what should be there and go to the next scene |
| No suggestion after 30 s | "This is the case we designed for": triage by hand, and shorten scene 3 |
| The position is refused | Mark the place on the map: that is the product's own fallback |
| The warning of scene 5 is late | Use slide 13, which has the mockup and the sequence |
| The stack is down | Play the backup video from the start of the scene. Do not restart anything live |
| The laptop is down | The backup laptop, prepared as in section 1, with the event of section 2 |

**Backup video: a draft exists**, one file per window from the rehearsal of 31 December 2026, without sound. For the final one, record the full section 3 once it runs without a stop: 1080p, the three windows visible, no password on screen, no sound. Record from another machine or with a light recorder: a heavy one takes the processor from the AI (section 2). Then cut it into the five scenes, so that one can be played alone. Keep it on both laptops, not in the repository.
