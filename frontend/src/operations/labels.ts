export const categories = {
  Health: "Saúde",
  Safety: "Segurança",
  LostPerson: "Pessoa desaparecida",
  Infrastructure: "Infraestrutura",
  Other: "Outro",
};
export const priorities = { Low: "Baixa", Medium: "Média", High: "Alta", Critical: "Crítica" };
export const requestStatuses = {
  Submitted: "Enviado", Seen: "Visto", OnTheWay: "A caminho", Resolved: "Resolvido", Closed: "Fechado",
};
export const taskStatuses = { Open: "Por aceitar", Accepted: "Aceite", Resolved: "Resolvida", Cancelled: "Cancelada" };
export const permissions = {
  "HelpRequests.Triage": "Triar pedidos de ajuda",
  "HelpRequests.Respond": "Responder a pedidos de ajuda",
  "Reports.Review": "Rever ocorrências",
  "Reports.Respond": "Responder a ocorrências",
  "Announcements.Publish": "Publicar avisos",
  "Map.Edit": "Editar o mapa",
  "Transport.Edit": "Gerir transportes",
  "Entrances.Update": "Atualizar entradas",
};
export const reportTypes = {
  QueueAtEntrance: "Fila na entrada", CrowdedArea: "Aglomeração", WcProblem: "Problema nos WC",
  NoWater: "Falta de água", Hazard: "Perigo", TransportProblem: "Problema nos transportes",
  WrongInformation: "Informação errada",
};
export const poiTypes = {
  Entrance: "Entrada", Stage: "Palco", Wc: "WC", FirstAid: "Primeiros socorros",
  Information: "Informação", TransportStop: "Paragem", Other: "Outro",
};
export const fallbackReasons: Record<string, string> = {
  Timeout: "Tempo de resposta excedido", ProviderError: "Falha do fornecedor", InvalidOutput: "Resposta inválida",
  Abstained: "A IA não fez uma sugestão", Unavailable: "IA indisponível",
};
export const formatTime = new Intl.DateTimeFormat("pt-PT", { dateStyle: "short", timeStyle: "short" });

export function labelOf<T extends string>(labels: Record<T, string>, value: T | null | undefined) {
  return value == null ? "—" : labels[value] ?? value;
}
