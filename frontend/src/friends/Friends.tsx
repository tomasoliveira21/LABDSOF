import { useEffect, useRef, useState } from "react";
import { flushSync } from "react-dom";
import { ApiError, writeApi } from "../operations/api";
import { Feedback, Loading } from "../operations/ui";
import { useAction, useApi } from "../operations/useApi";
import { copyLink, friendLink, isGoneRequest, isReplaced } from "./friendsView";
import type { Friend, MyFriends, Replaced } from "./friendsView";
import "./friends.css";

/**
 * US-61 D14. The page keeps no copy of the code: after every write it reads again, and until that read arrives
 * it does not offer what the write replaced.
 */
export default function Friends() {
  const friends = useApi<MyFriends>("/api/v1/me/friends", { period: 30_000 });
  const link = useAction();
  const answers = useAction();
  const [gone, setGone] = useState(false);
  const data = friends.data;
  const [replaced, setReplaced] = useState<Replaced<MyFriends>[]>([]);
  // The read on the page now, which a write that ends later cannot get from the render of its click
  const onPage = useRef(data);
  onPage.current = data;

  function readAfter(what: string) {
    // Renders any read that has already landed and aborts the one on its way, which may be from before the write
    flushSync(friends.refresh);
    const read = onPage.current;
    setReplaced(all => [...all, { what, read }]);
  }

  function createLink() {
    void link.run(async () => {
      try {
        await writeApi("/api/v1/me/friend-link", "POST");
      } catch (failure) {
        // The new link may exist all the same, if only the answer was lost
        friends.refresh();
        throw failure;
      }
      readAfter("link");
    }, "Link criado.");
  }

  function answer(request: Friend, verb: "accept" | "decline") {
    setGone(false);
    void answers.run(async () => {
      try {
        await writeApi(`/api/v1/me/friend-requests/${request.friendshipId}/${verb}`, "POST");
      } catch (failure) {
        if (!(failure instanceof ApiError) || !isGoneRequest(failure.response.status)) {
          friends.refresh();
          throw failure;
        }
        setGone(true);
      }
      readAfter(request.friendshipId);
    }, verb === "accept" ? "Pedido aceite." : "Pedido recusado.");
  }

  const received = data?.received.filter(request => !isReplaced(replaced, request.friendshipId, data)) ?? [];

  return <section className="member-card friends-page">
    <h1>Amigos</h1>
    {friends.loading && <Loading>A carregar os teus amigos…</Loading>}
    <Feedback error={friends.error} retry={friends.refresh} />
    {data && <>
      <div className="member-ops-section">
        <h2>O teu link</h2>
        <p>Quem tiver o teu link vê o teu nome e pode enviar-te um pedido.</p>
        {isReplaced(replaced, "link", data) ? <Loading>A carregar o teu link…</Loading>
          : data.linkCode
          ? <FriendLinkCard key={data.linkCode} code={data.linkCode} busy={link.busy} onReplace={createLink} />
          : <button type="button" className="member-primary" disabled={link.busy} onClick={createLink}>
              Criar o meu link
            </button>}
        <Feedback error={link.error} notice={link.notice} />
      </div>
      <div className="member-ops-section">
        <h2>Pedidos recebidos</h2>
        <p>Aceita só pessoas que conheces: cada um escolhe o nome que mostra.</p>
        {/* A request already gone ends the action without a failure, and is no success either */}
        <Feedback error={gone ? "Este pedido já não existe." : answers.error}
          notice={gone ? undefined : answers.notice} />
        {received.length === 0 ? <p className="friends-empty">Não tens pedidos por responder.</p>
          : <ul className="member-ops-list">{received.map(request => <li key={request.friendshipId}>
              <strong>{request.displayName}</strong>
              <div className="member-ops-actions">
                <button type="button" className="member-primary" disabled={answers.busy}
                  aria-label={`Aceitar o pedido de ${request.displayName}`}
                  onClick={() => answer(request, "accept")}>Aceitar</button>
                <button type="button" disabled={answers.busy}
                  aria-label={`Recusar o pedido de ${request.displayName}`}
                  onClick={() => answer(request, "decline")}>Recusar</button>
              </div>
            </li>)}</ul>}
      </div>
      <div className="member-ops-section">
        <h2>Pedidos enviados</h2>
        {data.sent.length === 0 ? <p className="friends-empty">Não tens pedidos à espera de resposta.</p>
          : <ul className="member-ops-list">{data.sent.map(request => <li key={request.friendshipId} className="friends-sent">
              <strong>{request.displayName}</strong>
              <small>à espera</small>
            </li>)}</ul>}
      </div>
      <div className="member-ops-section">
        <h2>Amigos</h2>
        {data.friends.length === 0 ? <p className="friends-empty">Ainda não tens amigos no Farol.</p>
          : <ul className="member-ops-list">{data.friends.map(friend => <li key={friend.friendshipId}>
              <strong>{friend.displayName}</strong>
            </li>)}</ul>}
      </div>
    </>}
  </section>;
}

/** Keyed by the code, so nothing of an old link (image, message, question) is left beside a new one. */
function FriendLinkCard({ code, busy, onReplace }: { code: string; busy: boolean; onReplace: () => void }) {
  const [image, setImage] = useState<string>();
  const [failed, setFailed] = useState(false);
  const [copied, setCopied] = useState<{ notice?: string; error?: string }>({});
  const [question, setQuestion] = useState<"asked" | "cancelled">();
  const url = friendLink(code, window.location.origin);

  useEffect(() => {
    let cancelled = false;
    void import("qrcode").then(qr => qr.toDataURL(url, { width: 192, margin: 2 })).then(data => {
      if (!cancelled) setImage(data);
    }).catch(() => {
      if (!cancelled) setFailed(true);
    });
    return () => { cancelled = true; };
  }, [url]);

  async function copy() {
    // Emptied first, so a screen reader hears the same message again
    setCopied({});
    setCopied(await copyLink(url, navigator.clipboard));
  }

  return <div className="member-ops-invite">
    <p className="friends-address">{url}</p>
    <button type="button" onClick={() => void copy()}>Copiar link</button>
    <Feedback {...copied} />
    {image && <img src={image} alt="Código QR do teu link de amizade" width={192} height={192} />}
    {failed && <p>O código QR não está disponível. O link continua a funcionar.</p>}
    {question === "asked" ? <div className="friends-question">
      <p>O link atual deixa de funcionar. Os teus amigos e os teus pedidos ficam.</p>
      <div className="member-ops-actions">
        <button type="button" autoFocus onClick={() => setQuestion("cancelled")}>Cancelar</button>
        <button type="button" className="member-primary" disabled={busy} onClick={() => {
          setQuestion(undefined);
          onReplace();
        }}>Gerar novo link</button>
      </div>
    </div> : <button type="button" disabled={busy} autoFocus={question === "cancelled"}
      onClick={() => setQuestion("asked")}>Gerar novo link</button>}
  </div>;
}
