export const API_BASE = process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080";

export function token() {
  if (typeof window === "undefined") return null;
  return localStorage.getItem("krikbuzz_token");
}

const inFlightGets = new Map<string, Promise<unknown>>();

export async function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  const headers = new Headers(options.headers);
  headers.set("Content-Type", "application/json");
  const auth = token();
  if (auth) headers.set("Authorization", `Bearer ${auth}`);

  const method = (options.method || "GET").toUpperCase();
  const dedupe = method === "GET" && !options.signal;
  const requestKey = dedupe ? `${method}:${API_BASE}${path}:${auth || "anonymous"}` : "";
  if (requestKey) {
    const existing = inFlightGets.get(requestKey) as Promise<T> | undefined;
    if (existing) return existing;
  }

  const request = (async () => {
    const response = await fetch(`${API_BASE}${path}`, {
      cache: method === "GET" ? "no-store" : undefined,
      ...options,
      headers,
    });
    if (!response.ok) {
      const body = await response.json().catch(() => ({ error: "Request failed" }));
      if (response.status === 401 && auth && typeof window !== "undefined") {
        window.localStorage.removeItem("krikbuzz_token");
        window.localStorage.removeItem("krikbuzz_user");
        window.dispatchEvent(new Event("krikbuzz-auth"));
      }
      throw new Error(body.error || `Request failed (${response.status})`);
    }
    return response.json() as Promise<T>;
  })();

  if (requestKey) {
    inFlightGets.set(requestKey, request);
    request.finally(() => inFlightGets.delete(requestKey)).catch(() => {});
  }
  return request;
}
