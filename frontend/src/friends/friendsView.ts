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
