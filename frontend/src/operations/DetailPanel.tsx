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

export function useCompact() {
  return useSyncExternalStore(listen, compact);
}

/** The panel of a phone. It closes before it goes away, so that the browser gives the focus back to what opened it. */
export function Sheet({ label, className = "", closeOutside = false, onClose, children }: {
  label: string; className?: string;
  /** A tap outside closes it: only where nothing typed can be lost. */
  closeOutside?: boolean; onClose: () => void; children: ReactNode;
}) {
  const dialog = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
  }, []);

  function close() {
    dialog.current?.close();
    onClose();
  }

  return <dialog className={`sheet live-operation-dialog ${className}`} aria-label={label} ref={dialog} onCancel={event => {
    event.preventDefault();
    close();
  }} onClick={event => {
    if (closeOutside && event.target === event.currentTarget
      && event.clientY < event.currentTarget.getBoundingClientRect().top) close();
  }}>
    <div className="sheet-grip" />
    <button type="button" className="close floating-close" aria-label="Fechar detalhes" onClick={close}><Icon name="x" /></button>
    {children}
  </dialog>;
}

export default function DetailPanel({ label, open, onClose, children }: {
  label: string; open: boolean; onClose: () => void; children: ReactNode;
}) {
  if (!useCompact()) return <section className="ops-info" aria-label={label}>{children}</section>;
  if (!open) return null;
  return <Sheet label={label} className="sheet-ops" onClose={onClose}>{children}</Sheet>;
}
