import { tr } from "../locale";
import type { FormEvent } from "react";
export function PromptComposer({
  prompt,
  onChange,
  onSubmit,
  connected,
  busy,
  error,
}: {
  prompt: string;
  onChange: (v: string) => void;
  onSubmit: () => void;
  connected: boolean;
  busy: boolean;
  error: string;
}) {
  function submit(e: FormEvent) {
    e.preventDefault();
    if (connected && !busy) onSubmit();
  }
  return (
    <form className="composer" onSubmit={submit}>
      <label htmlFor="prompt">
        {tr("FİKRİNLE BAŞLA","START WITH YOUR IDEA")} <span>01 / CREATE</span>
      </label>
      <textarea
        id="prompt"
        value={prompt}
        onChange={(e) => onChange(e.target.value)}
        disabled={busy}
        maxLength={10000}
        placeholder={tr("Proje fikrini burada anlat...","Describe your project here...")}
        aria-describedby={error ? "prompt-error" : "prompt-help"}
        aria-invalid={!!error}
        onKeyDown={(e) => {
          if ((e.metaKey || e.ctrlKey) && e.key === "Enter") {
            e.preventDefault();
            if (connected && !busy) onSubmit();
          }
        }}
      />
      <p id="prompt-help">
        {tr("Örn: kategori ve grafiklerle bir harcama takip uygulaması oluştur.","For example, build an expense tracker with categories and charts.")}
      </p>
      <div className="composer-bottom">
        <span>
          <i className="online-dot" />{" "}
          {busy ? tr("Can üzerinde çalışıyor","Can is working on it") : tr("Fikrinden ilk dosyaya","From idea to first file")}
          <small>⌘ / Ctrl + Enter</small>
        </span>
        <button className="primary" disabled={busy || !connected} type="submit">
          {busy ? tr("Oluşturuluyor…","Creating…") : tr("Projeyi Oluştur","Create project")}{" "}
          <span>{busy ? "◌" : "→"}</span>
        </button>
      </div>
      {error && (
        <div className="error" role="alert" id="prompt-error">
          {error}
        </div>
      )}
    </form>
  );
}
