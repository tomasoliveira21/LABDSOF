# Live demo script, final presentation (Sprint C)

Seven minutes, slide 4 of the [Sprint C deck](Farol_Sprint_C_Presentation.pptx). One person drives, another speaks. Everything runs on one laptop, on `localhost`, with test accounts and synthetic data ([local delivery](../Technical/local-delivery.md) §8).

**Status, 29 December 2026: not rehearsed yet.** The laptop was busy with the load runs of #282. The steps and the button names come from the code of `main` at `cf5d6c6`, and `demo_data.py` has not been run. Rehearse it twice, with a clock, before the presentation.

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
   ```

3. Create the event. The script prints the address for each person and the venue QR address. Each run makes a new event, so run it again for each rehearsal.

   ```sh
   python3 -I infra/demo/demo_data.py infra/.env
   ```

4. Record the backup video (section 5) and copy the setup to the backup laptop.

## 2. Thirty minutes before

| Check | How |
|---|---|
| Laptop plugged in, notifications off, no other containers | `docker compose -f infra/compose.yaml ps`: every container healthy |
| A new event for today | run `demo_data.py` again |
| The AI is warm | send one help request, wait for its suggestion, then close the request in the control room |
| Bus positions are arriving | Rita, *Transportes*: at least one bus, with the current time |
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
| 1:40 | Miguel: open the new request | "It is already in the control room. The AI is still thinking, and nobody waits for it." | Description, place, *Telemóvel · ± 12 m* |
| 2:10 | Miguel: when the suggestion arrives, read it, *Aceitar sugestão*, choose *Primeiros socorros*, *Encaminhar pedido* | "The AI suggests. Miguel decides, and the history says who did what." | Category, priority and reason, then the history |
| 3:10 | Inês: open the request, *Aceitar pedido*. Go back to Rita | "Inês is on her way, and Rita knows." | Rita's request: *A caminho* |
| **3:45 The AI goes down** | Terminal: `docker compose -f infra/compose.yaml stop ai`. Rita: send "Alguém caiu na zona do palco" | "Now we break it. This is the moment that matters." | The request at once in the queue, *Sem triagem* |
| 4:15 | Miguel: set category and priority, *Guardar triagem manual* | "No AI, same service." | The values and the history |
| **4:45 Plans change** | Miguel: *Avisos*, write "Entrada norte fechada. Usa a entrada sul.", *Publicar aviso*. **Then, at once, in the terminal:** `docker compose -f infra/compose.yaml stop wiremock`. Stay on Rita's window | "One message, every open phone, in seconds." | The notice on Rita's page, about 10 s later |
| **5:30 Going home** | Rita: *Transportes* | "Buses near the venue, and our own shuttle. These are real positions from October, replayed by a simulator, so that we can switch it off. We just did." | Buses and their time, and the shuttle |
| 6:15 | Point at the warning, the time and the shuttle | "It says how old the data is. The shuttle is still there." | *Informação em tempo real indisponível*, the last buses, the shuttle |
| **7:00 End** | Back to the slides | "Two failures, and nobody was left without help." | Slide 5 |

The D2 warning takes up to about a minute after the source stops ([local delivery](../Technical/local-delivery.md) §8). That is why it stops in scene 4. If the warning is not there at 6:30, go to plan B.

An account can send 5 help requests in 10 minutes. The demo uses 2, and the warm-up 1: use another account for extra tries.

## 4. Afterwards, and between rehearsals

```sh
docker compose -f infra/compose.yaml start ai wiremock
python3 -I infra/demo/demo_data.py infra/.env
```

The buses come back within about two minutes. A new event is enough: `down -v` is not needed again.

## 5. Plan B

| If | Then |
|---|---|
| A step gives nothing after 20 s | Say what should be there and go to the next scene |
| No suggestion after 30 s | "This is the case we designed for": triage by hand, and shorten scene 3 |
| The position is refused | Mark the place on the map: that is the product's own fallback |
| The warning of scene 5 is late | Use slide 13, which has the mockup and the sequence |
| The stack is down | Play the backup video from the start of the scene. Do not restart anything live |
| The laptop is down | The backup laptop, prepared as in section 1 |

**Backup video: not recorded yet.** Record the full section 3 once it runs without a stop: 1080p, the three windows visible, no password on screen, no sound. Then cut it into the five scenes, so that one can be played alone. Keep it on both laptops, not in the repository.
