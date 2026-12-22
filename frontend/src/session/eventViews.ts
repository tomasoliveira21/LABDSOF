export const participantViews = {
  map: { title: "Mapa", icon: "map" },
  notices: { title: "Avisos", icon: "bell" },
  transports: { title: "Transportes", icon: "bus" },
  requests: { title: "Pedidos", icon: "list" },
  venue: { title: "Recinto em 3D", icon: "cube" },
} as const;

export const staffViews = {
  control: { title: "Sala de controlo", icon: "monitor" },
  field: { title: "Equipa no terreno", icon: "shield" },
  broadcast: { title: "Avisos", icon: "bell" },
  teams: { title: "Equipas e membros", icon: "user" },
  setup: { title: "Configuração", icon: "info" },
} as const;

export type EventView = keyof typeof participantViews | keyof typeof staffViews;

export function viewFromSearch(search: string): EventView {
  const params = new URLSearchParams(search);
  const requested = params.get("view");
  if (requested && (Object.hasOwn(participantViews, requested) || Object.hasOwn(staffViews, requested))) {
    return requested as EventView;
  }
  return params.get("area") === "staff" ? "control" : "map";
}
