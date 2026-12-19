import { Icon } from "../farol/icon";
import { eventApi } from "../operations/api";
import { useApi } from "../operations/useApi";
import { sourceWarning } from "./sourceWarning";
import type { TransportSourceStatus } from "./sourceWarning";

export default function TransportSourceWarning({ eventId }: { eventId: string }) {
  const { data, forbidden } = useApi<TransportSourceStatus>(`${eventApi(eventId)}/transport-source-status`,
    { period: 30_000, waitForProjection: true });
  const warning = forbidden ? undefined : sourceWarning(data, new Date());
  if (!warning) return null;
  return <div className="notification" role="status">
    <Icon name="bus" size={19} />
    <span><strong>{warning.title}</strong> {warning.detail}</span>
  </div>;
}
