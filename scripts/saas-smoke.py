"""Exercise the opt-in frontend against a disposable local SaaS database."""
import os
import re
import hashlib
import subprocess
from secrets import token_hex
from email import message_from_bytes, policy
from queue import Queue
from socketserver import StreamRequestHandler, TCPServer
from threading import Thread
from zipfile import ZipFile
from secrets import token_urlsafe
from shutil import which
from playwright.sync_api import sync_playwright, expect

# Local SMTP sink, never sends mail or logs a token.
messages = Queue()
address = ""

def receive(title, language):
    mail = messages.get(timeout=70)
    assert str(mail["Subject"]) == "ClineCan · " + title
    html = mail.get_body(preferencelist=("html",)).get_content()
    assert '<html lang="' + language + '">' in html and "#e89b5b" in html
    text = mail.get_body(preferencelist=("plain",)).get_content()
    assert title in text
    return text.strip().splitlines()[-1]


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
                if str(mail["To"]).lower() == address.lower():
                    messages.put(mail)
            self.wfile.write(b"250 OK\r\n")


TCPServer.allow_reuse_address = True
with TCPServer(("127.0.0.1", 1025), Inbox) as inbox, sync_playwright() as playwright:
    Thread(target=inbox.serve_forever, daemon=True).start()
    browser = playwright.chromium.launch(executable_path=which("chromium") or which("google-chrome"))
    width = int(os.getenv("BETA_WIDTH","390"))
    page = browser.new_page(viewport={"width": width, "height": 844})
    def check_layout():
        for size in (390,820,1440):
            page.set_viewport_size({"width":size,"height":844})
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), size
        page.set_viewport_size({"width":width,"height":844})
    page.set_default_timeout(12000)
    page.goto("http://localhost:5174")
    page.get_by_role("button",name="Türkçe / English").click()
    expect(page.get_by_role("heading",name="Sign in")).to_be_visible()
    page.reload()
    expect(page.get_by_role("heading",name="Sign in")).to_be_visible()
    page.get_by_role("button",name="Türkçe / English").click()
    page.get_by_text("Yeni hesap oluştur").click()
    page.get_by_label("Adın").fill("Ada")
    address = token_urlsafe(12) + "@example.org"
    page.get_by_label("E-posta").fill(address)
    page.get_by_label("Şifre").fill(token_urlsafe(24))
    if os.getenv("SAAS_BETA_REQUIRED") == "true":
        code = token_hex(32)
        digest = hashlib.sha256(code.encode()).hexdigest()
        subprocess.run(["psql", "-X", "-v", "ON_ERROR_STOP=1"], check=True, text=True,
                       input=f"insert into beta_invite values ('{address.lower()}','{digest}',now()+interval '1 hour',null);")
        page.get_by_label("Beta davet kodu").fill(code)
    page.get_by_text("Kaydol").click()
    expect(page.get_by_role("heading", name="3 kredi")).to_be_visible(timeout=18000)
    page.get_by_label("Doğrulama kodu").fill(receive("E-postanı doğrula","tr"))
    page.get_by_text("Doğrula", exact=True).click()
    expect(page.get_by_label("Doğrulama kodu")).not_to_be_visible()
    receive("ClineCan’e hoş geldin","tr")
    page.get_by_text("Bildirimler",exact=True).click()
    page.get_by_label("E-posta dili").select_option("en")
    page.get_by_text("Tercihleri uygula").click()
    expect(page.get_by_text("Tercihler güncellendi.")).to_be_visible()
    page.get_by_text("Bildirimler",exact=True).click()
    page.get_by_role("button",name="İlk adımlar ve geri bildirim").click()
    dialog=page.get_by_role("dialog")
    expect(dialog.get_by_text("Simülasyon ·",exact=False)).to_be_visible()
    dialog.get_by_text("Hata bildir veya öneri paylaş").click()
    dialog.get_by_label("Açıklama").fill("Tablet test <b>text only</b>")
    dialog.get_by_text("Bildirim gönder").click()
    expect(dialog.get_by_text("Tablet test <b>text only</b>",exact=True)).to_be_visible()
    expect(dialog.get_by_text("Hata · Açık")).to_be_visible()
    check_layout()
    dialog.get_by_text("Kapat",exact=True).click()
    page.get_by_label("Adın").fill("Deniz")
    page.get_by_role("button",name="Kaydet",exact=True).click()
    expect(page.get_by_text("Merhaba, Deniz")).to_be_visible()
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.get_by_role("combobox", name="Model").select_option("ADVANCED")
    expect(page.locator(".credit-quote")).to_contain_text("En fazla 12 kredi")
    page.get_by_role("combobox", name="Model").select_option("ECONOMY")
    page.get_by_label("Proje fikri").fill("task manager")
    page.get_by_text("Proje oluştur", exact=True).click()
    expect(page.get_by_role("heading", name="2 kredi")).to_be_visible()
    page.locator("button[aria-expanded]").first.click()
    editor = page.get_by_label("Dosya içeriği")
    expect(editor).to_be_visible()
    page.locator(".editor select").select_option(label="src/App.tsx")
    editor.press("Control+a")
    page.keyboard.insert_text("export default function App() { return <h1>Editor test</h1> }")
    page.get_by_text("Dosyayı kaydet").click()
    expect(page.get_by_text("Kaydedildi.", exact=True)).to_be_visible()
    page.get_by_text("Önizle", exact=True).click()
    expect(page.frame_locator("iframe").get_by_text("Editor test")).to_be_visible()
    check_layout()
    assert page.locator("iframe").get_attribute("sandbox") == "allow-scripts"
    with page.expect_download() as result:
        page.get_by_text("ZIP indir",exact=True).click()
    with ZipFile(result.value.path()) as archive:
        assert b"Editor test" in archive.read("src/App.tsx")
    page.get_by_text("Önizlemeyi kapat").click()
    page.get_by_text("Proje sohbeti",exact=False).click()
    page.locator('input[type="file"]').set_input_files({
        "name":"sample.png", "mimeType":"image/png", "buffer":page.locator("header").screenshot()
    })
    expect(page.get_by_text("Referanstan düzen oluştur")).to_be_visible()
    page.get_by_label("Komut").fill("başlık: Atlas")
    page.get_by_text("Uygula",exact=True).click()
    expect(editor).to_contain_text("Editor test")
    page.get_by_text("Reddet",exact=True).click()
    expect(editor).to_contain_text("Editor test")
    page.get_by_text("Uygula",exact=True).click()
    page.get_by_text("Kabul et",exact=True).click()
    expect(editor).to_have_text("export default function App() { return <h1>Atlas</h1> }")
    page.locator("summary").filter(has_text="Sürümler ·").click()
    page.get_by_role("button",name="v1 → v2",exact=False).click()
    expect(page.locator("details pre:visible")).to_contain_text("Editor test")
    page.get_by_text("Geri yükle v1").click()
    expect(editor).to_have_text("export default function App() { return <h1>Editor test</h1> }")
    page.get_by_text("GitHub · Simülasyon").click()
    page.get_by_text("İzinleri incele").click()
    page.get_by_text("Aktarımı simüle et").click()
    expect(page.get_by_text("SIMULATION ·",exact=False)).to_be_visible()
    page.get_by_text("Dosya ağacı ve kod").click()
    page.get_by_label("Yeni dosya").fill("src/note.txt")
    page.get_by_text("Dosya oluştur").click()
    expect(editor).to_have_text("")
    editor.press("Control+a")
    page.keyboard.insert_text("autosave")
    expect(page.get_by_text("Sürümler · v5")).to_be_visible()
    page.once("dialog",lambda dialog: dialog.accept())
    # Simulate the GitHub adapter only. No provider or repository traffic.
    commits = []
    def github(route):
        endpoint = route.request.url.split("/api/saas/github")[-1]
        if endpoint == "":
            route.fulfill(json={"enabled": True, "login": "tester"})
        elif endpoint == "/preview":
            route.fulfill(json={"approval":"once", "target":{"name":"tester/project","branch":"main","head":"a"*40},
                                "changes":[{"path":"demo.js","before":"original","after":"replacement"}]})
        elif endpoint == "/commit":
            commits.append(route.request.post_data_json)
            route.fulfill(json={"oid":"b"*40})
        elif endpoint == "/disconnect":
            route.fulfill(status=204)
        else:
            route.abort()
    github_routes = re.compile(r"/api/saas/github(/.*)?$")
    page.route(github_routes, github)
    page.get_by_text("Dosyayı sil").click()
    expect(page.get_by_text("Sürümler · v6")).to_be_visible()
    page.get_by_text("GitHub · tester").click()
    page.get_by_label("Özel depo").fill("tester/project")
    page.get_by_text("Değişiklikleri incele",exact=True).click()
    page.get_by_text("Δ demo.js").click()
    expect(page.get_by_text("replacement",exact=True)).to_be_visible()
    approve = page.get_by_text("Onayla ve commit oluştur")
    page.once("dialog",lambda dialog: dialog.dismiss())
    approve.click()
    assert not commits
    page.once("dialog",lambda dialog: dialog.accept())
    approve.click()
    expect(page.get_by_text("Commit · " + "b"*40)).to_be_visible()
    assert commits == [{"approval":"once","approved":True}]
    page.get_by_text("Bağlantıyı kaldır").click()
    expect(page.get_by_text("Bağlantı başlat")).to_be_visible()
    page.unroute(github_routes, github)
    assert page.evaluate("document.documentElement.scrollWidth <= innerWidth")
    page.reload()
    expect(page.get_by_text("Projelerim (1)")).to_be_visible()
    with page.expect_download() as export:
        page.get_by_text("Verilerim ve hesap kapatma").click()
        page.get_by_text("Verilerimi indir",exact=True).click()
    import json
    exported=json.loads(export.value.path().read_text())
    assert len(exported["feedback"]) == 1
    assert len(exported['versions'])==6 and 'password_hash' not in exported['profile']
    page.get_by_text("Kredi mağazası").click()
    if os.getenv("SAAS_PAYMENTS_MODE") == "mock":
        page.get_by_text("Starter seç").click()
        page.get_by_text("Test ödemesini onayla").click()
        expect(page.get_by_role("heading", name="22 kredi", exact=True)).to_be_visible()
        expect(page.get_by_text("Ödendi", exact=True)).to_be_visible()
        receive("Test purchase confirmed","en")
        page.get_by_text("Çalışma alanı", exact=True).click()
        page.get_by_role("combobox", name="Uygulama türü").select_option("full")
        page.get_by_label("Proje fikri").fill("Full stack tasks")
        page.get_by_text("Proje oluştur", exact=True).click()
        expect(page.get_by_role("heading", name="21 kredi", exact=True)).to_be_visible(timeout=15000)
        page.get_by_role("button", name="local-demo", exact=False).click()
        with page.expect_download() as full:
            page.get_by_text("ZIP indir",exact=True).click()
        full.value.save_as(os.environ["FULLSTACK_ARCHIVE"])
        page.get_by_role("combobox", name="Uygulama türü").select_option("SQL:tasks")
        page.get_by_label("Proje fikri").fill("SQLite demo")
        page.get_by_text("Proje oluştur", exact=True).click()
        expect(page.get_by_role("heading", name="20 kredi",exact=True)).to_be_visible(timeout=15000)
        page.get_by_role("button", name="tasks ·",exact=False).first.click()
        with page.expect_download() as sql:
            page.get_by_text("ZIP indir",exact=True).click()
        sql.value.save_as(os.environ["FULLSTACK_ARCHIVE"]+".sql.zip")
        print("Verified invite, mailbox, mock checkout, editor, preview and ZIP")
    else:
        expect(page.get_by_text("Ödemeler kapalı.")).to_be_visible()
        expect(page.get_by_text("Test ödemesini onayla")).to_have_count(0)
    page.get_by_text("Çıkış yap").click()
    expect(page.get_by_role("button", name="Giriş yap")).to_be_visible()
    page.get_by_text("Şifremi unuttum").click()
    page.get_by_label("Kayıtlı adres").fill(address)
    page.get_by_text("Sıfırlama kodu gönder").click()
    page.get_by_label("Sıfırlama kodu", exact=True).fill(receive("Reset your password","en"))
    page.get_by_label("Yeni şifre").fill(token_urlsafe(24))
    page.get_by_text("Şifremi değiştir").click()
    expect(page.get_by_role("status")).to_contain_text("Şifren değiştirildi")
    receive("Password changed","en")
    browser.close()
    inbox.shutdown()
