import { tr } from "../locale.ts";
import { API_URL } from "./agentApi.ts";
import type { GenerationMode } from "../types/agent.ts";

export const sandboxLabels = {
  READY: tr("Hazır","Ready"),
  IMAGE_MISSING: tr("İmaj eksik","Image missing"),
  UNAVAILABLE: tr("Erişilemiyor","Unavailable"),
  DISABLED: tr("Devre dışı","Disabled"),
};

export type Ready = {
  generationMode: GenerationMode;
  sandbox: keyof typeof sandboxLabels;
};

export function httpError(status: number) {
  if (status === 401) return tr("Bu sunucu özel erişim gerektiriyor.","This server requires private access.");
  if (status === 404) return tr("API adresi bulunamadı (404).","API URL not found (404).");
  if (status === 503) return tr("Sunucu geçici olarak kullanılamıyor (503).","Server temporarily unavailable (503).");
  if (status === 429) return tr("Can şu an meşgul veya istek sınırına ulaşıldı. Bir dakika sonra tekrar dene.","Can is busy or rate limited. Retry in a minute.");
  return tr(`Sunucu isteği reddetti (HTTP ${status}).`,`Server rejected the request (HTTP ${status}).`);
}

export function errorMessage(error: unknown) {
  if (error instanceof Error) {
    if (error.name === "TimeoutError") return tr("Sunucu yanıtı zaman aşımına uğradı.","Server response timed out.");
    if (error.name === "AbortError") return tr("İşlem iptal edildi.","Cancelled.");
    if (error instanceof TypeError) return tr("Sunucuya ulaşılamadı. Ağ ve API bağlantısını kontrol et.","Server unreachable. Check your network and API connection.");
    if (error instanceof SyntaxError) return tr("Sunucudan geçersiz yanıt geldi.","Invalid server response.");
    return error.message;
  }
  return tr("Beklenmeyen bir hata oluştu.","Unexpected error.");
}

export async function checkReadiness(signal: AbortSignal): Promise<Ready> {
  if (!API_URL || !/\/api\/agent\/run\/?$/.test(API_URL))
    throw new Error(tr("VITE_AGENT_API_URL ayarını kontrol et.","Check VITE_AGENT_API_URL."));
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
    throw new Error(tr("Backend hazır değil veya durum yanıtı geçersiz.","Backend not ready or invalid readiness response."));
  return { generationMode: data.generationMode, sandbox: data.sandbox };
}
