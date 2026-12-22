import { useState } from "react";
import { api, ApiError } from "./api";

export default function Recovery() {
  const [message, setMessage] = useState("");
  async function submit(route: string, form: FormData) {
    try {
      await api(route, Object.fromEntries(form));
      setMessage(route === "forgot" ? "Kayıtlı adresine kod gönderilecek. Kod 15 dakika geçerli."
        : "Şifren değiştirildi. Yeni şifrenle giriş yapabilirsin.");
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : "İstek başarısız oldu.");
    }
  }
  return <details>
    <summary>Şifremi unuttum</summary>
    <form onSubmit={e => { e.preventDefault(); void submit("forgot", new FormData(e.currentTarget)); }}>
      <label>Kayıtlı adres<input type="email" name="email" required /></label>
      <button>Sıfırlama kodu gönder</button>
    </form>
    <p role="status">{message}</p>
    <form onSubmit={e => {
      e.preventDefault();
      void submit("reset", new FormData(e.currentTarget));
      e.currentTarget.reset();
    }}>
      <label>Sıfırlama kodu<input name="token" required autoComplete="one-time-code" /></label>
      <label>Yeni şifre<input type="password" name="password" minLength={12} maxLength={128} required autoComplete="new-password" /></label>
      <button>Şifremi değiştir</button>
    </form>
  </details>;
}
