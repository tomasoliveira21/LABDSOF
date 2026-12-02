import { eventIdFromPath } from "./eventPath.ts";

export const navigation = [
  { path: "/eventos", title: "Os meus eventos", icon: "map" },
  { path: "/staff", title: "Equipa", icon: "shield" },
  { path: "/distintivos", title: "Distintivos", icon: "spark" },
  { path: "/sistema", title: "Estado dos serviços", icon: "info" },
];
export const adminLink = { path: "/administracao", title: "Administração", icon: "monitor" };

const invitationPath = /^\/join\/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\/?$/;

export function invitationEventId(path: string) {
  return invitationPath.exec(path)?.[1];
}

export function canReturnTo(path: string) {
  return path === "/" || path === adminLink.path
    || navigation.some(link => link.path === path) || Boolean(eventIdFromPath(path) || invitationEventId(path));
}

export function postLoginPath(target: string | null) {
  return target && canReturnTo(target.split(/[?#]/, 1)[0]) ? target : "/";
}

export function invitationDestination(value: string, origin: string) {
  try {
    const url = new URL(value.trim(), origin);
    if (url.origin === origin && invitationEventId(url.pathname)) {
      return url.pathname + url.search;
    }
  } catch {
    return undefined;
  }
}
