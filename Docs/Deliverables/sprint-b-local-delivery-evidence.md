# Sprint B · Local delivery, observability and AI

Evidence for the Sprint Work presentation and the technical part of the submission. Source tracker [#147](https://github.com/tomasoliveira21/LABDSOF/issues/147).

## Report section · Technical delivery

Farol runs locally in Docker Compose. Cloud deployment was omitted because of hosting costs. The Sprint B stack includes the web app, Keycloak, the gateway, the domain services, RabbitMQ and PostgreSQL. The showcase runs on the laptop, at phone width where appropriate. It uses test accounts and synthetic data, in line with the privacy review. [Deployment decision](../Technical/adr/0011-deployment-and-infrastructure.md) · [Privacy review](../Technical/security-and-privacy-assessment.md#86-privacy-review-before-real-data).

| What the audience sees | What was verified |
| --- | --- |
| Browser | Sign in, open event memberships, select an event and see its buses. Browser help requests are tracked in [#268](https://github.com/tomasoliveira21/LABDSOF/issues/268). Identify the exact showcase revision before presenting extra screens as implemented. |
| Authenticated API | A synthetic participant joined a published event and submitted a help request. The API returned its stored status and refused access from a non-member. Reports persisted the request and published its outbox event. Staff workflows shown through an API client should be introduced as API demonstrations. |
| Product mockups | Use the [participant mockups](../Product/mockups/README.md) to explain proposed screens, marked as prototypes. |

The local rehearsal measured **43 s** for a cold Compose start with images already built, **7 s per update or rollback** of the Reports image between adjacent commits, and **40 s** to restore six PostgreSQL databases and the venue map in a fresh Docker project on the same laptop. The synthetic request and isolation checks passed after the restore. Those numbers describe the measured rehearsal. The tagged release and backup-laptop run is tracked in [#271](https://github.com/tomasoliveira21/LABDSOF/issues/271). [Rehearsal record](https://github.com/tomasoliveira21/LABDSOF/issues/147) · [CI at the measured revision](https://github.com/tomasoliveira21/LABDSOF/actions/runs/46463539418).

The Prometheus and Grafana drill captured a service-down alert firing and resolving, telemetry loss, a NoData state and a correlation ID from the gateway through Reports and the broker. The outbox-age rule was provisioned and was not forced over its threshold. [Observability evidence](../Technical/evidence/148/README.md).

The serial synthetic holdout measured **SC3 at 61/66 (92.4%)** valid suggestions within 30 seconds among cases expected to receive a suggestion. The all-submissions calculation was **61/72 (84.7%)**, below the same **95%** target. The test did not cover a mature one-hour operational cohort. **SC5 passed separately:** the operator could see **72/72** requests with AI stopped. The reviewed offline holdout still had three under-prioritised urgent cases. Operator triage is the fallback. [Integrated results](../specs/234-ai-triage-end-to-end.md#6-handoff) · [Reviewed labels](../specs/149-close-ai-evaluation.md#6-handoff) · [Open validation](https://github.com/tomasoliveira21/LABDSOF/issues/269).

## Presentation insert

### Slide 1 · Entrega local e observabilidade

- Docker Compose num portátil. O custo de alojamento motivou a entrega local.
- 43 s de arranque. 7 s para trocar a imagem do Reports. 40 s para restaurar as bases e o mapa.
- O alerta de indisponibilidade disparou e recuperou. O ID de correlação acompanhou o pedido até ao broker.

**Notas.** Os 7 s usam imagens já compiladas. O restauro foi noutro projeto Docker no mesmo portátil. No vídeo, identificar cada segmento como browser, API ou protótipo. Usar dados sintéticos e modo de dispositivo no browser.

### Slide 2 · Triagem e continuidade do serviço

- SC3 no ensaio sintético serial. 61/66 sugestões válidas em 30 s, abaixo da meta de 95%.
- SC5 com a IA desligada. O operador viu 72/72 pedidos.
- A triagem manual é o fallback. Falta a avaliação da janela operacional de uma hora.

**Notas.** Contando todos os pedidos, o SC3 foi 61/72. Na avaliação offline, três dos 30 casos urgentes ficaram com prioridade abaixo da esperada. Apontar para [a medição integrada](../specs/234-ai-triage-end-to-end.md#6-handoff).

## Final submission references

The report section and two slides above are source material. The final Sprint B report and deck were absent from the repository at the base revision. When the team assembles them, record the report section and deck slide numbers in [#270](https://github.com/tomasoliveira21/LABDSOF/issues/270) and check that all measured values retain their scope.
