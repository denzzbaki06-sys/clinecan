export type Project = { id: string; name: string; prompt: string; createdAt: string };
export type Account = {
  name: string;
  email: string;
  role: "USER" | "ADMIN";
  balance: number;
  debt: number;
  reserve: number;
  verified: boolean;
  jobs: Job[];
  projects: Project[];
  history: { createdAt: string; amount: number; balanceAfter: number; kind: string; projectId?: string; generationId?: string; orderId?: string; debtAfter: number }[];
};

export class ApiError extends Error {
  status: number;
  constructor(status: number) {
    const messages: Record<number, string> = {
      400: "Bilgileri ve kodun geçerlilik süresini kontrol et.",
      401: "Giriş bilgilerini kontrol et veya tekrar oturum aç.",
      403: "İstek reddedildi. Sayfayı yenileyip tekrar dene.",
      409: "E-posta zaten kayıtlı veya kredi bakiyesi yetersiz.",
      410: "Davet kodu geçersiz, kullanılmış veya süresi dolmuş. Davetin gönderildiği adresi kullan.",
      422: "İstek değişti. Bilgileri kontrol ederek yeniden başlat.",
      503: "Sunucu hazır değil. Biraz sonra tekrar dene.",
      429: "İstek veya harcama sınırına ulaştın.",
    };
    super(messages[status] ?? "İstek tamamlanamadı. Tekrar dene.");
    this.status = status;
  }
}

export async function api<T = void>(path: string, body?: object, method = body ? "POST" : "GET"): Promise<T> {
  const headers = new Headers();
  if (method !== "GET") {
    const csrf = await api<{ token: string }>("csrf");
    headers.set("X-CSRF-TOKEN", csrf.token);
    if (!(body instanceof URLSearchParams)) headers.set("Content-Type", "application/json");
  }
  const response = await fetch("/api/saas/" + path, {
    method, headers, credentials: "same-origin", cache: "no-store",
    body: body instanceof URLSearchParams ? body : JSON.stringify(body),
  });
  if (!response.ok) throw new ApiError(response.status);
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export type Job = {
  id: string;
  prompt: string;
  state: "QUEUED" | "RUNNING" | "COMPLETED" | "CANCELLED" | "FAILED";
  inputTokens: number;
  cachedTokens: number; model: string; failureReason?: string;
  outputTokens: number;
  charged: number;
  reserved: number;
};
