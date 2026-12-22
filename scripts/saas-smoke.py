"""Exercise the opt-in frontend against a disposable local SaaS database."""
from email import message_from_bytes, policy
from queue import Queue
from socketserver import StreamRequestHandler, TCPServer
from threading import Thread
from secrets import token_urlsafe
from shutil import which
from playwright.sync_api import sync_playwright, expect

# Local SMTP sink, never sends mail or logs a token.
codes = Queue()


class Inbox(StreamRequestHandler):
    def handle(self):
        self.wfile.write(b"220 localhost ready\r\n")
        for line in self.rfile:
            if line.startswith(b"QUIT"):
                self.wfile.write(b"221 bye\r\n")
                return
            if line.startswith(b"DATA"):
                self.wfile.write(b"354 ready\r\n")
                data = bytearray()
                for part in self.rfile:
                    if part == b".\r\n":
                        break
                    data.extend(part)
                else:
                    return
                mail = message_from_bytes(bytes(data), policy=policy.default)
                codes.put(mail.get_content().strip().splitlines()[-1])
            self.wfile.write(b"250 OK\r\n")


TCPServer.allow_reuse_address = True
with TCPServer(("127.0.0.1", 1025), Inbox) as inbox, sync_playwright() as playwright:
    Thread(target=inbox.serve_forever, daemon=True).start()
    browser = playwright.chromium.launch(executable_path=which("chromium") or which("google-chrome"))
    page = browser.new_page(viewport={"width": 390, "height": 844})
    page.goto("http://localhost:5174")
    page.get_by_text("Yeni hesap oluştur").click()
    page.get_by_label("Adın").fill("Ada")
    address = token_urlsafe(12) + "@example.org"
    page.get_by_label("E-posta").fill(address)
    page.get_by_label("Şifre").fill(token_urlsafe(24))
    page.get_by_text("Kaydol").click()
    expect(page.get_by_role("heading", name="10 kredi")).to_be_visible()
    page.get_by_label("Doğrulama kodu").fill(codes.get(timeout=5))
    page.get_by_text("Doğrula", exact=True).click()
    expect(page.get_by_label("Doğrulama kodu")).not_to_be_visible()
    page.get_by_label("Adın").fill("Deniz")
    page.get_by_text("Kaydet").click()
    expect(page.get_by_text("Merhaba, Deniz")).to_be_visible()
    page.get_by_label("Proje fikri").fill("task manager")
    page.get_by_text("Proje oluştur", exact=True).click()
    expect(page.get_by_role("heading", name="9 kredi")).to_be_visible()
    page.locator("button[aria-expanded]").first.click()
    expect(page.locator("summary").first).to_be_visible()
    page.reload()
    expect(page.get_by_text("Projelerim (1)")).to_be_visible()
    page.get_by_text("Kredi mağazası").click()
    page.get_by_text("Başlangıç seç").click()
    page.get_by_text("Test ödemesini onayla").click()
    expect(page.get_by_role("heading", name="29 kredi", exact=True)).to_be_visible()
    expect(page.get_by_text("Ödendi", exact=True)).to_be_visible()
    page.get_by_text("Çalışma alanı", exact=True).click()
    expect(page.get_by_text("Kredi paketi", exact=False).first).to_be_visible()
    page.get_by_text("Çıkış yap").click()
    expect(page.get_by_role("button", name="Giriş yap")).to_be_visible()
    page.get_by_text("Şifremi unuttum").click()
    page.get_by_label("Kayıtlı adres").fill(address)
    page.get_by_text("Sıfırlama kodu gönder").click()
    page.get_by_label("Sıfırlama kodu", exact=True).fill(codes.get(timeout=5))
    page.get_by_label("Yeni şifre").fill(token_urlsafe(24))
    page.get_by_text("Şifremi değiştir").click()
    expect(page.get_by_role("status")).to_contain_text("Şifren değiştirildi")
    browser.close()
    inbox.shutdown()
