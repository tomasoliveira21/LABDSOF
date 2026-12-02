import type { ReactNode } from "react";

export function Feedback({ error, notice, retry }: { error?: string; notice?: string; retry?: () => void }) {
  return <>
    {error && <div className="member-ops-feedback">
      <p role="alert">{error}</p>
      {retry && <button type="button" onClick={retry}>Tentar novamente</button>}
    </div>}
    {notice && <p role="status" className="member-ops-notice">{notice}</p>}
  </>;
}

export function Loading({ children = "A carregar…" }: { children?: ReactNode }) {
  return <p role="status">{children}</p>;
}

export function Options({ labels }: { labels: Record<string, string> }) {
  return Object.entries(labels).map(([value, name]) => <option key={value} value={value}>{name}</option>);
}
