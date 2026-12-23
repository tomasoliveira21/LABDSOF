import type { ApiPath } from "../operations/api";

export type FriendRelation = "None" | "Own" | "RequestSent" | "RequestReceived" | "Friends";
export type Friend = { friendshipId: string; displayName: string };
export type MyFriends = { linkCode?: string; friends: Friend[]; received: Friend[]; sent: Friend[] };
export type FriendLinkOwner = { displayName: string; relation: FriendRelation };

/** US-61 D9: the code is in the fragment, which a browser never sends to a server. */
export function friendCode(hash: string) {
  return /^#([A-Za-z0-9_-]{22})$/.exec(hash)?.[1];
}

export function friendLink(code: string, origin: string) {
  return `${origin}/amigos/convite#${code}`;
}

// US-61 D15. Sending and accepting are the same call (D6), so an action is only its label.
const relations: Record<FriendRelation, { text: string; action?: string }> = {
  None: { text: "Esta pessoa vai ver o teu nome.", action: "Enviar pedido" },
  RequestReceived: { text: "Já te enviou um pedido.", action: "Aceitar" },
  RequestSent: { text: "Já enviaste um pedido. Está à espera de resposta." },
  Friends: { text: "Já são amigos." },
  Own: { text: "Este é o teu link. Partilha-o com quem conheces." },
};

export function relationView(relation: FriendRelation) {
  return relations[relation];
}

/** On plain http a browser has no clipboard, which is not a failure of the service (US-61 D14). */
export async function copyLink(link: string, clipboard: { writeText(text: string): Promise<void> } | undefined) {
  try {
    if (clipboard) {
      await clipboard.writeText(link);
      return { notice: "Link copiado." };
    }
  } catch {
    // Refused: the same answer as no clipboard
  }
  return { error: "Não foi possível copiar. Seleciona o endereço e copia-o." };
}

// US-61 D15: a code the service does not accept, or one that opens nothing
export function isDeadLink(status: number) {
  return status === 400 || status === 404;
}

// US-61 D7, US-62 D7: answered or removed on another device or by the other person, or their account is gone
export function isGone(status: number) {
  return status === 404;
}

/** US-62 D1: the id is in the query string, because the services log the path of each request. */
export function removal(friend: Friend): ApiPath {
  return `/api/v1/me/friends?friendshipId=${friend.friendshipId}`;
}

/** What a write replaced ("link", or a friendshipId), and the read that was on the page when it worked. */
export type Replaced<T> = { what: string; read: T | undefined };

// US-61 D14: a failed read leaves the same object on the page, a newer one brings another
export function isReplaced<T>(replaced: Replaced<T>[], what: string, data: T | undefined) {
  return replaced.some(item => item.what === what && item.read === data);
}
