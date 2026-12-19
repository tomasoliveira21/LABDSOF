export type AccountAction = "UPDATE_PROFILE" | "UPDATE_PASSWORD";
export type ActionStatus = "success" | "cancelled" | "error";

const saved: Record<AccountAction, string> = {
  UPDATE_PROFILE: "O teu nome foi atualizado.",
  UPDATE_PASSWORD: "A palavra-passe foi alterada.",
};

export function actionMessage(status: ActionStatus, action?: string): { text: string; error: boolean } | undefined {
  if (action !== "UPDATE_PROFILE" && action !== "UPDATE_PASSWORD") return undefined;
  if (status === "success") return { text: saved[action], error: false };
  if (status === "error") return { text: "Não foi possível concluir a alteração. Tenta novamente.", error: true };
  return undefined;
}
