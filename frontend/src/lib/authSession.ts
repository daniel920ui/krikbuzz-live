"use client";

import { useSyncExternalStore } from "react";

const TOKEN_KEY = "krikbuzz_token";
const USER_KEY = "krikbuzz_user";
const AUTH_EVENT = "krikbuzz-auth";

function notify() {
  if (typeof window !== "undefined") window.dispatchEvent(new Event(AUTH_EVENT));
}

function subscribe(listener: () => void) {
  if (typeof window === "undefined") return () => { };
  window.addEventListener("storage", listener);
  window.addEventListener(AUTH_EVENT, listener);
  return () => {
    window.removeEventListener("storage", listener);
    window.removeEventListener(AUTH_EVENT, listener);
  };
}

export function saveSession(token: string, user: unknown) {
  localStorage.setItem(TOKEN_KEY, token);
  localStorage.setItem(USER_KEY, JSON.stringify(user));
  notify();
}

export function clearSession() {
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(USER_KEY);
  notify();
}

/** True when a browser session token exists; false during server rendering. */
export function useAuthenticated() {
  return useSyncExternalStore(
    subscribe,
    () => Boolean(localStorage.getItem(TOKEN_KEY)),
    () => false,
  );
}

/** Raw stored user JSON, or "null" when absent; stable during server rendering. */
export function useStoredUserJson() {
  return useSyncExternalStore(
    subscribe,
    () => localStorage.getItem(USER_KEY) ?? "null",
    () => "null",
  );
}
