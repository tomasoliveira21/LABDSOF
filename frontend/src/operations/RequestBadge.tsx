import { Icon } from "../farol/icon";
import { requestStatuses } from "./labels";
import type { RequestStatus } from "./types";

const appearance: Record<RequestStatus, { css: string; icon: string }> = {
  Submitted: { css: "received", icon: "clock" },
  Seen: { css: "dispatched", icon: "check" },
  OnTheWay: { css: "on-way", icon: "route" },
  Resolved: { css: "resolved", icon: "check" },
  Closed: { css: "resolved", icon: "check" },
};

export function RequestBadge({ status }: { status: RequestStatus }) {
  const { css, icon } = appearance[status];
  return <span className={`status status-${css}`}><Icon name={icon} size={15} />{requestStatuses[status]}</span>;
}
