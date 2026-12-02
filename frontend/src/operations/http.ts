export class ApiError extends Error {
  readonly response: Response;

  constructor(response: Response, detail?: string) {
    const status = response.status;
    super(status === 401 ? "A sessão expirou. Inicia sessão novamente."
      : status === 403 ? "Não tens permissão para esta operação."
      : status === 404 ? "Este recurso não está disponível."
      : status === 429 ? "Demasiados pedidos. Aguarda e tenta novamente."
      : status >= 500 ? "O serviço está indisponível. Tenta novamente."
      : detail || "A operação foi recusada. Verifica os dados e tenta novamente.");
    this.response = response;
  }
}

function wait(delay: number, signal?: AbortSignal): Promise<void> {
  signal?.throwIfAborted();
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", abort);
      resolve();
    }, delay);
    function abort() {
      clearTimeout(timer);
      reject(signal?.reason);
    }
    signal?.addEventListener("abort", abort, { once: true });
  });
}

/** An already accepted event, membership or team can take a moment to reach the next service. */
export async function awaitProjection<T>(operation: () => Promise<T>, signal?: AbortSignal): Promise<T> {
  for (const delay of [500, 800, 1_200]) {
    signal?.throwIfAborted();
    try {
      return await operation();
    } catch (error) {
      // A refused lookup or write made no change. Timeouts and other ambiguous errors stay visible.
      if (!(error instanceof ApiError) || error.response.status !== 404) throw error;
      await wait(delay, signal);
    }
  }
  signal?.throwIfAborted();
  return operation();
}
