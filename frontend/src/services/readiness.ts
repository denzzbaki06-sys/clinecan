import { API_URL } from "./agentApi.ts";
import type { GenerationMode } from "../types/agent.ts";

export const sandboxLabels = {
  READY: "Hazır",
  IMAGE_MISSING: "İmaj eksik",
  UNAVAILABLE: "Erişilemiyor",
  DISABLED: "Devre dışı",
};

export type Ready = {
  generationMode: GenerationMode;
  sandbox: keyof typeof sandboxLabels;
};

export function httpError(status: number) {
  if (status === 401) return "Bu sunucu özel erişim gerektiriyor.";
  if (status === 404) return "API adresi bulunamadı (404).";
  if (status === 503) return "Sunucu geçici olarak kullanılamıyor (503).";
  if (status === 429) return "Can şu an meşgul veya istek sınırına ulaşıldı. Bir dakika sonra tekrar dene.";
  return `Sunucu isteği reddetti (HTTP ${status}).`;
}

export function errorMessage(error: unknown) {
  if (error instanceof Error) {
    if (error.name === "TimeoutError") return "Sunucu yanıtı zaman aşımına uğradı.";
    if (error.name === "AbortError") return "İşlem iptal edildi.";
    if (error instanceof TypeError) return "Sunucuya ulaşılamadı. Ağ ve API bağlantısını kontrol et.";
    if (error instanceof SyntaxError) return "Sunucudan geçersiz yanıt geldi.";
    return error.message;
  }
  return "Beklenmeyen bir hata oluştu.";
}

class TemporaryFailure extends Error {}

export async function checkReadiness(signal: AbortSignal): Promise<Ready> {
  if (!API_URL || !/\/api\/agent\/run\/?$/.test(API_URL))
    throw new Error("Render bağlantısı için VITE_AGENT_API_URL ayarını kontrol et.");
  const response = await fetch(API_URL.replace(/\/run\/?$/, "/readiness"), {
    signal: AbortSignal.any([signal, AbortSignal.timeout(25000)]),
    cache: "no-store",
  });
  if ([502, 503, 504].includes(response.status)) throw new TemporaryFailure(httpError(response.status));
  if (!response.ok) throw new Error(httpError(response.status));
  // Free instances may answer with an HTML wake-up page before Spring starts.
  if (response.headers.get("content-type")?.includes("text/html"))
    throw new TemporaryFailure("Sunucu henüz API yanıtı vermedi.");
  const data = await response.json();
  if (data?.backend !== "READY" ||
      (data.generationMode !== "DEMO" && data.generationMode !== "LLM") ||
      data.llmConfigured !== (data.generationMode === "LLM") ||
      typeof data.sandbox !== "string" || !Object.hasOwn(sandboxLabels, data.sandbox))
    throw new Error("Backend hazır değil veya durum yanıtı geçersiz.");
  if (new URL(API_URL).hostname.endsWith(".onrender.com") &&
      (data.generationMode !== "DEMO" || data.sandbox !== "DISABLED"))
    throw new Error("Render güvenli demo ayarları doğrulanamadı.");
  return { generationMode: data.generationMode, sandbox: data.sandbox };
}

function pause(ms: number, signal: AbortSignal) {
  return new Promise<void>((resolve, reject) => {
    signal.throwIfAborted();
    const timer = setTimeout(() => {
      signal.removeEventListener("abort", cancel);
      resolve();
    }, ms);
    function cancel() {
      clearTimeout(timer);
      reject(signal.reason);
    }
    signal.addEventListener("abort", cancel, { once: true });
  });
}

// Only retry the read-only probe. Never resubmit a project automatically.
export async function waitForBackend(signal: AbortSignal, onSlow: () => void, delays = [5000, 10000]) {
  const slow = setTimeout(onSlow, 4000);
  try {
    for (let attempt = 0; ; attempt++) {
      signal.throwIfAborted();
      try {
        return await checkReadiness(signal);
      } catch (error) {
        signal.throwIfAborted();
        const transient = error instanceof TemporaryFailure || error instanceof TypeError ||
          (error instanceof Error && error.name === "TimeoutError");
        if (!transient || attempt >= delays.length) throw error;
        onSlow();
        await pause(delays[attempt], signal);
      }
    }
  } finally {
    clearTimeout(slow);
  }
}
