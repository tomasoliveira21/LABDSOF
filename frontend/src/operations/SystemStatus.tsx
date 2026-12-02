import { useEffect, useState } from "react";
import { diagnosticFetch } from "../session/client";
import { Loading } from "./ui";

const services = {
  gateway: "Gateway",
  "auth-users": "Contas e membros",
  events: "Eventos",
  reports: "Pedidos e ocorrências",
  transports: "Transportes",
  badges: "Distintivos",
} as const;

export default function SystemStatus() {
  const [states, setStates] = useState<Record<string, boolean>>();
  const [attempt, setAttempt] = useState(0);
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    void Promise.all(Object.keys(services).map(async service => {
      const path = service === "gateway" ? "/api/v1/status" : `/status/${service}` as const;
      try {
        const response = await diagnosticFetch(path, signal);
        const result = response.ok ? await response.json() as { service: string; status: string } : undefined;
        return [service, result?.status === "ok"] as const;
      } catch {
        return [service, false] as const;
      }
    })).then(results => {
      if (!signal.aborted) setStates(Object.fromEntries(results));
    });
    return () => controller.abort();
  }, [attempt]);

  return <section className="member-card">
    <h1>Estado dos serviços</h1>
    {!states ? <Loading /> : <ul className="member-ops-list">
      {Object.entries(services).map(([service, label]) => <li key={service}>
        <strong>{label}</strong> · {states[service] ? "Operacional" : "Indisponível"}
      </li>)}
    </ul>}
    <button type="button" onClick={() => {
      setStates(undefined);
      setAttempt(value => value + 1);
    }}>Atualizar estado</button>
  </section>;
}
