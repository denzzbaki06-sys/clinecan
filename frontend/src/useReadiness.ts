import { useCallback, useEffect, useRef, useState } from "react";
import { waitForBackend, errorMessage, type Ready } from "./services/readiness";

export function useReadiness() {
  const [ready, setReady] = useState<Ready | null>(null);
  const [failure, setFailure] = useState(() => navigator.onLine ? "" : "Ağ bağlantısı yok.");
  const [warming, setWarming] = useState(false);
  const pending = useRef<AbortController | null>(null);

  const check = useCallback((background = false) => {
    if (background && pending.current) return;
    pending.current?.abort();
    if (!background) {
      setReady(null);
      setFailure("");
    }
    const controller = new AbortController();
    pending.current = controller;
    waitForBackend(controller.signal, () => {
      if (controller.signal.aborted) return;
      setReady(null);
      setFailure("");
      setWarming(true);
    }).then(data => {
      if (controller.signal.aborted) return;
      setReady(data);
      setFailure("");
    }).catch(error => {
      if (controller.signal.aborted) return;
      setReady(null);
      setFailure(errorMessage(error));
    }).finally(() => {
      if (pending.current === controller) {
        pending.current = null;
        if (!controller.signal.aborted) setWarming(false);
      }
    });
  }, []);

  useEffect(() => {
    function offline() {
      pending.current?.abort();
      setReady(null);
      setWarming(false);
      setFailure("Ağ bağlantısı yok.");
    }
    const online = () => check();
    const poll = () => { if (!document.hidden && navigator.onLine) check(true); };
    const initial = setTimeout(poll, 0);
    const timer = setInterval(poll, 30000);
    document.addEventListener("visibilitychange", poll);
    window.addEventListener("online", online);
    window.addEventListener("offline", offline);
    return () => {
      pending.current?.abort();
      clearInterval(timer);
      clearTimeout(initial);
      document.removeEventListener("visibilitychange", poll);
      window.removeEventListener("online", online);
      window.removeEventListener("offline", offline);
    };
  }, [check]);
  return { ready, failure, warming, check };
}
