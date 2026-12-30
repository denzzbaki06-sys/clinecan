import { tr } from "./locale";
import { useCallback, useEffect, useRef, useState } from "react";
import { checkReadiness, errorMessage, type Ready } from "./services/readiness";

export function useReadiness() {
  const [ready, setReady] = useState<Ready | null>(null);
  const [failure, setFailure] = useState(() => navigator.onLine ? "" : tr("Ağ bağlantısı yok.","Network offline."));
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
    checkReadiness(controller.signal).then(data => {
      if (controller.signal.aborted) return;
      setReady(data);
      setFailure("");
    }).catch(error => {
      if (controller.signal.aborted) return;
      setReady(null);
      setFailure(errorMessage(error));
    }).finally(() => {
      if (pending.current === controller) pending.current = null;
    });
  }, []);

  useEffect(() => {
    function offline() {
      pending.current?.abort();
      setReady(null);
      setFailure(tr("Ağ bağlantısı yok.","Network offline."));
    }
    const online = () => check();
    const poll = () => { if (navigator.onLine) check(true); };
    const initial = setTimeout(poll, 0);
    const timer = setInterval(poll, 30000);
    window.addEventListener("online", online);
    window.addEventListener("offline", offline);
    return () => {
      pending.current?.abort();
      clearInterval(timer);
      clearTimeout(initial);
      window.removeEventListener("online", online);
      window.removeEventListener("offline", offline);
    };
  }, [check]);
  return { ready, failure, check };
}
