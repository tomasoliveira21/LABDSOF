import { useEffect, useState } from "react";
import { ApiError, errorMessage, jsonApi, writeApi } from "../operations/api";
import { Feedback, Loading } from "../operations/ui";
import { useAction } from "../operations/useApi";
import { isDeadLink, relationView } from "./friendsView";
import type { FriendLinkOwner } from "./friendsView";
import "./friends.css";

function deadLink(failure: unknown) {
  return failure instanceof ApiError && isDeadLink(failure.response.status);
}

/** US-61 D15: the page a friend's link opens. Opening it sends nothing (D1). */
export default function FriendLinkPage({ code }: { code?: string }) {
  const [owner, setOwner] = useState<FriendLinkOwner>();
  const [dead, setDead] = useState(!code);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);
  const [sent, setSent] = useState(false);
  const sending = useAction();

  // Read here and not with useApi, which does not say which status it got
  useEffect(() => {
    if (!code) return;
    const request = new AbortController();
    setError("");
    jsonApi<FriendLinkOwner>(`/api/v1/me/friend-links?code=${code}`, { signal: request.signal, cache: "no-store" })
      .then(data => {
        if (!request.signal.aborted) setOwner(data);
      })
      .catch(failure => {
        if (request.signal.aborted) return;
        if (deadLink(failure)) setDead(true);
        else setError(errorMessage(failure));
      });
    return () => request.abort();
  }, [code, attempt]);

  function send() {
    setSent(false);
    void sending.run(async () => {
      try {
        const answer = await writeApi<FriendLinkOwner>("/api/v1/me/friend-requests", "POST", { code });
        setOwner(answer);
        setSent(answer.relation === "RequestSent");
      } catch (failure) {
        if (!deadLink(failure)) throw failure;
        setDead(true);
      }
    });
  }

  const relation = owner && relationView(owner.relation);

  return <section className="member-card friends-page">
    {dead ? <p role="status">Este link já não é válido. Pede um novo a quem to enviou.</p>
      : owner && relation ? <>
        <h1>{owner.displayName}</h1>
        {/* Heard when an action changes it. After a send the notice below already says it */}
        <p role={sent ? undefined : "status"}>{relation.text}</p>
        {relation.action && <button type="button" className="member-primary" disabled={sending.busy} onClick={send}>
          {relation.action}
        </button>}
        <Feedback error={sending.error} notice={sent ? "Pedido enviado." : undefined} retry={send} />
      </>
      : error ? <Feedback error={error} retry={() => setAttempt(value => value + 1)} />
      : <Loading />}
    <p><a href="/amigos">Amigos</a></p>
  </section>;
}
