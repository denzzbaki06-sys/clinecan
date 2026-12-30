import { tr } from "../locale";
import { useState } from "react";
import { api, ApiError } from "./api";

export default function Recovery() {
  const [message, setMessage] = useState("");
  async function submit(route: string, form: FormData) {
    try {
      await api(route, Object.fromEntries(form));
      setMessage(route === "forgot" ? tr("Kayıtlı adresine kod gönderilecek. Kod 15 dakika geçerli.","A code will be sent to your registered address. Valid for 15 minutes.")
        : tr("Şifren değiştirildi. Yeni şifrenle giriş yapabilirsin.","Password changed. Sign in with your new password."));
    } catch (error) {
      setMessage(error instanceof ApiError ? error.message : tr("İstek başarısız oldu.","Request failed."));
    }
  }
  return <details>
    <summary>{tr("Şifremi unuttum","Forgot password")}</summary>
    <form onSubmit={e => { e.preventDefault(); void submit("forgot", new FormData(e.currentTarget)); }}>
      <label>{tr("Kayıtlı adres","Registered email")}<input type="email" name="email" required /></label>
      <button>{tr("Sıfırlama kodu gönder","Send reset code")}</button>
    </form>
    <p role="status">{message}</p>
    <form onSubmit={e => {
      e.preventDefault();
      void submit("reset", new FormData(e.currentTarget));
      e.currentTarget.reset();
    }}>
      <label>{tr("Sıfırlama kodu","Reset code")}<input name="token" required autoComplete="one-time-code" /></label>
      <label>{tr("Yeni şifre","New password")}<input type="password" name="password" minLength={12} maxLength={128} required autoComplete="new-password" /></label>
      <button>{tr("Şifremi değiştir","Change password")}</button>
    </form>
  </details>;
}
