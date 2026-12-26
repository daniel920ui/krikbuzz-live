import type { Snapshot, Summary } from "@/lib/realMatches";
import { API_BASE } from "@/lib/api";

export type RealScoreEvent = {
  type: "score";
  snapshot: Snapshot<Summary>;
};

export type ConnectionState = "connecting" | "connected" | "reconnecting";



export function socketUrl(matchId: string, apiBase = API_BASE) {
  return `${apiBase.replace(/^http/i, "ws").replace(/\/$/, "")}/ws/cricket?matchId=${encodeURIComponent(matchId)}`;
}

export function parseRealScoreEvent(raw: string): { event?: RealScoreEvent; frameKey?: string; error?: string } {
  try {
    const parsed = JSON.parse(raw) as { type?: string; message?: string; snapshot?: RealScoreEvent["snapshot"] };
    if (parsed.type === "error") return { error: typeof parsed.message === "string" ? parsed.message : "Live update unavailable" };
    if (parsed.type !== "score" || !parsed.snapshot?.data || parsed.snapshot.data.mode !== "REAL_MATCH"
      || typeof parsed.snapshot.syncedAt !== "string") return {};
    return { event: parsed as RealScoreEvent, frameKey: `${parsed.snapshot.syncedAt}:${raw}` };
  } catch {
    return {};
  }
}

export function subscribeToRealMatch(
  matchId: string,
  onEvent: (event: RealScoreEvent) => void,
  onState: (state: ConnectionState, reconnected: boolean) => void,
  onReconnect: () => void,
) {
  let disposed = false;
  let socket: WebSocket | undefined;
  let retry: number | undefined;
  let retryCount = 0;
  let hasConnected = false;
  let openIsHealthy = false;
  let lastFrame = "";
  let lastSync = 0;

  const connect = () => {
    if (disposed) return;
    onState(retryCount > 0 ? "reconnecting" : "connecting", false);
    try {
      socket = new WebSocket(socketUrl(matchId));
    } catch {
      schedule();
      return;
    }
    socket.onopen = () => {
      if (disposed) return;
      const reconnected = hasConnected;
      hasConnected = true;
      openIsHealthy = true;
      retryCount = 0;
      lastFrame = "";
      onState("connected", reconnected);
      if (reconnected) onReconnect();
    };
    socket.onmessage = event => {
      if (disposed || typeof event.data !== "string") return;
      const { event: score, frameKey, error } = parseRealScoreEvent(event.data);
      if (error) {
        // The server accepted the socket but reported the provider is unavailable.
        // Do not treat the next open as a healthy reconnect that triggers a refetch loop.
        openIsHealthy = false;
        hasConnected = false;
        retryCount = Math.max(retryCount, 1);
        return;
      }
      if (!score || !frameKey || frameKey === lastFrame) return;
      lastFrame = frameKey;
      const syncedAtMs = Date.parse(score.snapshot.syncedAt);
      if (!Number.isFinite(syncedAtMs) || syncedAtMs < lastSync) return;
      lastSync = syncedAtMs;
      onEvent(score);
    };
    socket.onerror = () => socket?.close();
    socket.onclose = () => {
      if (disposed) return;
      if (!openIsHealthy) hasConnected = false;
      openIsHealthy = false;
      retryCount = Math.min(retryCount + 1, 5);
      schedule();
    };
  };

  const schedule = () => {
    if (disposed || retry !== undefined) return;
    onState("reconnecting", false);
    retry = window.setTimeout(() => {
      retry = undefined;
      connect();
    }, Math.min(30000, 1000 * 2 ** retryCount));
  };

  connect();
  return () => {
    disposed = true;
    if (retry !== undefined) {
      window.clearTimeout(retry);
      retry = undefined;
    }
    if (socket) {
      socket.onopen = null;
      socket.onmessage = null;
      socket.onerror = null;
      socket.onclose = null;
      socket.close();
    }
  };
}
