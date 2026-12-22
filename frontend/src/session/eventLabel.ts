export type NamedEvent = { eventId: string; name: string | null };

/** The event's name, with the start of its id when the name is missing or another event of the list has it too. */
export function eventLabel({ eventId, name }: NamedEvent, events: NamedEvent[]) {
  if (name && !events.some(event => event.name === name && event.eventId !== eventId)) return name;
  return `${name ?? "Evento sem detalhes disponíveis"} (ref. ${eventId.slice(0, 8).toUpperCase()})`;
}
