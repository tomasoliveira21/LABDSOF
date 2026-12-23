import assert from "node:assert/strict";
import test from "node:test";
import { failedRead, shuttleCards } from "../src/transport/shuttleView.ts";

/** 22:45 in Lisbon, on 8 May 2027 (summer time: UTC+1). */
const now = new Date("2027-05-08T21:45:00Z");
const eleven = "2027-05-08T22:00:00Z";
const stops = [{ poiId: "norte", name: "Paragem Norte" }, { poiId: "trindade", name: "Trindade" }];

function shuttle(fields = {}) {
  return {
    optionId: "s1", mode: "Shuttle", version: 1, name: "Shuttle Trindade", status: "Scheduled",
    lastUpdatedAt: "2027-05-08T17:05:00Z", stopPoiIds: ["norte"], departures: [to(eleven)], ...fields,
  };
}

function to(scheduledAt, expectedAt) {
  return { destination: "Trindade", scheduledAt, expectedAt };
}

function delayed(fields = {}) {
  return shuttle({
    status: "Delayed", delayMinutes: 15, statusChangedAt: "2027-05-08T21:40:00Z", lastUpdatedAt: "2027-05-08T21:40:00Z",
    departures: [to(eleven, "2027-05-08T22:15:00Z")], ...fields,
  });
}

function card(item, at = now) {
  const cards = shuttleCards({ items: [item], stops }, at);
  assert.equal(cards.length, 1);
  return cards[0];
}

test("US-39 AC-1 a shuttle shows its stops in its order and its next departures", () => {
  assert.deepEqual(card(shuttle({ stopPoiIds: ["trindade", "norte"] })), {
    id: "s1",
    name: "Shuttle Trindade",
    status: "Scheduled",
    statusLine: "Atualizado às 18:05",
    stopsLine: "Paragens: Trindade, Paragem Norte",
    departures: ["Trindade · às 23:00"],
  });
});

test("US-39 AC-1 every shuttle has its card, in the order received", () => {
  const cards = shuttleCards({ items: [shuttle({ optionId: "b", name: "B" }), shuttle({ optionId: "a", name: "A" })], stops }, now);
  assert.deepEqual(cards.map(({ id, name }) => [id, name]), [["b", "B"], ["a", "A"]]);
});

test("US-39 AC-2 a delayed shuttle says so, with the time of the change and both times of the departure", () => {
  const { status, statusLine, departures } = card(delayed());
  assert.equal(status, "Delayed");
  assert.equal(statusLine, "Com atrasos · atualizado às 22:40");
  assert.deepEqual(departures, ["Trindade · às 23:15 (em vez das 23:00)"]);
});

test("US-39 AC-2 a cancelled shuttle shows when, and no departures", () => {
  assert.deepEqual(card(delayed({ status: "Cancelled", delayMinutes: undefined })), {
    id: "s1",
    name: "Shuttle Trindade",
    status: "Cancelled",
    statusLine: "Cancelado · atualizado às 22:40",
    stopsLine: "Paragens: Paragem Norte",
    departures: [],
  });
});

test("US-39 AC-2 a delay or a cancellation shows its own time, not the time of a later change of the shuttle", () => {
  const renamedLater = { lastUpdatedAt: "2027-05-08T21:44:00Z" };
  assert.equal(card(delayed(renamedLater)).statusLine, "Com atrasos · atualizado às 22:40");
});

/** Read at 22:50: the 22:00 left on time, and at 22:50 the team marked the 23:00 as 60 minutes late. */
const tenToEleven = new Date("2027-05-08T21:50:00Z");
const ten = "2027-05-08T21:00:00Z";

test("#331 AC-1 a departure that left on time is not shown as late when the next one is delayed", () => {
  const { status, statusLine, departures } = card(delayed({
    delayMinutes: 60, statusChangedAt: "2027-05-08T21:50:00Z", departures: [to(ten), to(eleven, "2027-05-08T23:00:00Z")],
  }), tenToEleven);
  assert.equal(status, "Delayed");
  assert.equal(statusLine, "Com atrasos · atualizado às 22:50");
  assert.deepEqual(departures, ["Trindade · 09/05 às 00:00 (em vez de 08/05 às 23:00)"]);
});

test("#331 AC-2 a departure that is late and still to leave shows its new time after the scheduled one", () => {
  const waiting = delayed({ delayMinutes: 30, departures: [to(ten, "2027-05-08T21:30:00Z")] });
  assert.deepEqual(card(waiting, new Date("2027-05-08T21:10:00Z")).departures,
    ["Trindade · às 22:30 (em vez das 22:00)"]);
});

test("#331 D6 only the late departures show two times, in the order they will leave", () => {
  const several = [to("2027-05-08T22:20:00Z"), to(eleven, "2027-05-08T22:30:00Z"), to("2027-05-08T22:40:00Z")];
  assert.deepEqual(card(delayed({ delayMinutes: 30, departures: several }), tenToEleven).departures,
    ["Trindade · às 23:20", "Trindade · às 23:30 (em vez das 23:00)", "Trindade · às 23:40"]);
});

test("#331 D6 once the late departure has left, the shuttle no longer reads as delayed", () => {
  const item = delayed({ departures: [to(eleven, "2027-05-08T22:15:00Z"), to("2027-05-08T22:40:00Z")] });
  assert.equal(card(item, new Date("2027-05-08T22:15:00Z")).statusLine, "Com atrasos · atualizado às 22:40");
  const after = card(item, new Date("2027-05-08T22:16:00Z"));
  assert.equal(after.status, "Scheduled");
  assert.equal(after.statusLine, "Atualizado às 22:40");
  assert.deepEqual(after.departures, ["Trindade · às 23:40"]);
});

test("US-39 D10 a delayed departure stays until its new time", () => {
  assert.deepEqual(card(delayed(), new Date("2027-05-08T22:05:00Z")).departures,
    ["Trindade · às 23:15 (em vez das 23:00)"]);
  assert.deepEqual(card(delayed(), new Date("2027-05-08T22:15:00Z")).departures,
    ["Trindade · às 23:15 (em vez das 23:00)"]);
  const past = card(delayed(), new Date("2027-05-08T22:16:00Z"));
  assert.deepEqual(past.departures, []);
  assert.equal(past.departuresNote, "Sem mais partidas.");
});

test("US-39 D10 past departures go, and the rest follow the time that counts", () => {
  const departures = [to("2027-05-08T21:00:00Z"), to(eleven, "2027-05-08T22:40:00Z"), to("2027-05-08T22:30:00Z")];
  assert.deepEqual(card(shuttle({ departures })).departures,
    ["Trindade · às 23:30", "Trindade · às 23:40 (em vez das 23:00)"]);
});

test("US-39 D10 a time on another Lisbon day carries its day", () => {
  const shown = card(shuttle({ departures: [to("2027-05-09T00:30:00Z")], lastUpdatedAt: "2027-05-07T17:05:00Z" }));
  assert.deepEqual(shown.departures, ["Trindade · 09/05 às 01:30"]);
  assert.equal(shown.statusLine, "Atualizado a 07/05 às 18:05");
  const lateAfterMidnight = delayed({ departures: [to("2027-05-08T23:00:00Z", "2027-05-08T23:15:00Z")] });
  assert.equal(card(lateAfterMidnight, new Date("2027-05-08T23:05:00Z")).statusLine,
    "Com atrasos · atualizado a 08/05 às 22:40");
});

test("US-39 D10 a delay past midnight, and one of 24 h, say the day of both times", () => {
  const pastMidnight = delayed({ departures: [to("2027-05-08T22:50:00Z", "2027-05-08T23:05:00Z")] });
  assert.deepEqual(card(pastMidnight).departures, ["Trindade · 09/05 às 00:05 (em vez de 08/05 às 23:50)"]);
  assert.deepEqual(card(pastMidnight, new Date("2027-05-08T23:01:00Z")).departures,
    ["Trindade · às 00:05 (em vez de 08/05 às 23:50)"]);
  const aDay = delayed({ delayMinutes: 1440, departures: [to(eleven, "2027-05-09T22:00:00Z")] });
  assert.deepEqual(card(aDay).departures, ["Trindade · 09/05 às 23:00 (em vez de 08/05 às 23:00)"]);
});

test("US-39 D10 no departure entered, none left, no stop", () => {
  assert.equal(card(shuttle({ departures: [] })).departuresNote, "Horário por anunciar.");
  assert.equal(card(shuttle({ departures: [to("2027-05-08T21:00:00Z")] })).departuresNote, "Sem mais partidas.");
  assert.equal(card(shuttle({ stopPoiIds: [] })).stopsLine, "Paragens por indicar.");
});

test("US-39 D6 a removed stop is left out", () => {
  assert.equal(card(shuttle({ stopPoiIds: ["removed", "norte"] })).stopsLine, "Paragens: Paragem Norte");
  assert.equal(card(shuttle({ stopPoiIds: ["removed"] })).stopsLine, "Paragens por indicar.");
});

test("US-39 D10 bus routes are left out", () => {
  const route = { ...shuttle(), mode: "ExternalBus", name: undefined, externalRoute: "205", departures: [] };
  assert.deepEqual(shuttleCards({ items: [route], stops }, now), []);
  assert.deepEqual(shuttleCards({ items: [], stops: [] }, now), []);
});

test("US-39 D10 names are kept as text", () => {
  assert.equal(card(shuttle({ name: "<b>A</b>" })).name, "<b>A</b>");
});

test("US-39 D9 a member removed while on the page is told the event is not available, with nothing to retry", () => {
  assert.deepEqual(failedRead({ refused: true, answered: true }),
    { text: "Este evento não está disponível.", retry: false });
});

test("US-39 D9 a 404 before any answer can be tried again: the copy of a new member may still be arriving", () => {
  assert.equal(failedRead({ refused: true, answered: false }).retry, true);
});

test("US-39 D9 a read that failed can be tried again, before or after an answer", () => {
  const failed = { text: "Não foi possível carregar os shuttles.", retry: true };
  assert.deepEqual(failedRead({ refused: false, answered: false }), failed);
  assert.deepEqual(failedRead({ refused: false, answered: true }), failed);
});
