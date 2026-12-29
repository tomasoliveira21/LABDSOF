import assert from "node:assert/strict";
import test from "node:test";
import { badgeView } from "../src/operations/badgeView.ts";

const first = { eventId: "4923c85b-79cd-46dd-8d06-ff3d8d27eda7", eventName: "Queima 2027", eventStatus: "Published", role: "RegularUser" };
const second = { ...first, eventId: "b5e036c6-437a-4222-803b-a19213e51144", eventName: "Receção", eventStatus: "Suspended" };
const badge = { track: "EventReporter", eventId: first.eventId, tier: "Wood", qualifyingCount: 1 };

test("US-55 badges use their own event, tier and count regardless of membership order", () => {
  const [one, two, total] = badgeView([badge, { ...badge, eventId: second.eventId, tier: "Bronze", qualifyingCount: 3 },
    { track: "ReportHistory", tier: "Bronze", qualifyingCount: 4 }], [second, first]);
  assert.equal(one.title, "Queima 2027");
  assert.equal(one.href, `/events/${first.eventId}`);
  assert.equal(one.tier, "Madeira");
  assert.equal(one.description, "1 ocorrência confirmada");
  assert.equal(two.title, "Receção");
  assert.equal(two.href, undefined);
  assert.equal(two.tier, "Bronze");
  assert.equal(two.description, "3 ocorrências confirmadas");
  assert.equal(total.title, "Histórico de ocorrências");
  assert.equal(total.description, "4 ocorrências confirmadas");
  assert.equal(total.href, undefined);
});

test("US-55 a past event without a membership keeps its badge without an inaccessible link", () => {
  const [past] = badgeView([badge], [second]);
  assert.equal(past.title, "Evento sem detalhes disponíveis (ref. 4923C85B)");
  assert.equal(past.href, undefined);
});

test("US-55 events with the same name have distinct references and keep their own links", () => {
  const events = [first, { ...second, eventName: first.eventName, eventStatus: "Closed" }];
  const [one, two] = badgeView([badge, { ...badge, eventId: second.eventId }], events);
  assert.equal(one.title, "Queima 2027 (ref. 4923C85B)");
  assert.equal(two.title, "Queima 2027 (ref. B5E036C6)");
  assert.equal(one.href, `/events/${first.eventId}`);
  assert.equal(two.href, `/events/${second.eventId}`);
});

test("US-57 attendance shows only the total across events and the tier", () => {
  const attendance = { track: "EventAttendance", eventId: null, tier: "Wood", qualifyingCount: 1 };
  const [one] = badgeView([attendance], [first]);
  assert.equal(one.title, "Presença em eventos");
  assert.equal(one.description, "1 evento");
  assert.equal(one.tier, "Madeira");
  assert.equal(one.href, undefined);
  const [three] = badgeView([{ ...attendance, qualifyingCount: 3, tier: "Bronze" }], [first, second]);
  assert.equal(three.description, "3 eventos");
  assert.equal(three.tier, "Bronze");
  assert.equal(three.href, undefined);
});
