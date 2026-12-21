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

export async function checkReadiness(signal: AbortSignal): Promise<Ready> {
  if (!API_URL || !/\/api\/agent\/run\/?$/.test(API_URL))
    throw new Error("VITE_AGENT_API_URL ayarını kontrol et.");
  const response = await fetch(API_URL.replace(/\/run\/?$/, "/readiness"), {
    signal: AbortSignal.any([signal, AbortSignal.timeout(10000)]),
    cache: "no-store",
  });
  if (!response.ok) throw new Error(httpError(response.status));
  const data = await response.json();
  if (data?.backend !== "READY" ||
      (data.generationMode !== "DEMO" && data.generationMode !== "LLM") ||
      data.llmConfigured !== (data.generationMode === "LLM") ||
      typeof data.sandbox !== "string" || !Object.hasOwn(sandboxLabels, data.sandbox))
    throw new Error("Backend hazır değil veya durum yanıtı geçersiz.");
  return { generationMode: data.generationMode, sandbox: data.sandbox };
}
