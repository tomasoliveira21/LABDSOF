import { useEffect, useRef, useSyncExternalStore } from "react";
import type { ReactNode } from "react";
import { Icon } from "../farol/icon";

const compactQuery = "(max-width: 740px)";
function listen(change: () => void) {
  const media = window.matchMedia(compactQuery);
  media.addEventListener("change", change);
  return () => media.removeEventListener("change", change);
}
function compact() {
  return window.matchMedia(compactQuery).matches;
}

export function EmptyPanel({ icon, title, children }: { icon: string; title: string; children?: ReactNode }) {
  return <div className="empty"><span><Icon name={icon} /></span><h2>{title}</h2>{children && <p>{children}</p>}</div>;
}

export default function DetailPanel({ label, open, onClose, children }: {
  label: string; open: boolean; onClose: () => void; children: ReactNode;
}) {
  const mobile = useSyncExternalStore(listen, compact);
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    if (open && mobile && !dialog.current?.open) dialog.current?.showModal();
  }, [open, mobile]);

  if (!mobile) return <section className="ops-info" aria-label={label}>{children}</section>;
  if (!open) return null;
  return <dialog className="sheet sheet-ops live-operation-dialog" aria-label={label} ref={dialog} onCancel={event => {
    event.preventDefault();
    onClose();
  }}>
    <div className="sheet-grip" />
    <button type="button" className="close floating-close" aria-label="Fechar detalhes" onClick={onClose}><Icon name="x" /></button>
    {children}
  </dialog>;
}
