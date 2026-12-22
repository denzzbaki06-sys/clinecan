"""Exercise the opt-in frontend against a disposable local SaaS database."""
from secrets import token_urlsafe
from shutil import which
from playwright.sync_api import sync_playwright, expect

with sync_playwright() as playwright:
    browser = playwright.chromium.launch(executable_path=which("chromium") or which("google-chrome"))
    page = browser.new_page(viewport={"width": 390, "height": 844})
    page.goto("http://localhost:5174")
    page.get_by_text("Yeni hesap oluştur").click()
    page.get_by_label("Adın").fill("Ada")
    page.get_by_label("E-posta").fill(token_urlsafe(12) + "@example.org")
    page.get_by_label("Şifre").fill(token_urlsafe(24))
    page.get_by_text("Kaydol").click()
    expect(page.get_by_role("heading", name="10 kredi")).to_be_visible()
    page.get_by_label("Adın").fill("Deniz")
    page.get_by_text("Kaydet").click()
    expect(page.get_by_text("Merhaba, Deniz")).to_be_visible()
    page.get_by_label("Proje fikri").fill("task manager")
    page.get_by_text("Proje oluştur", exact=True).click()
    expect(page.get_by_role("heading", name="9 kredi")).to_be_visible()
    expect(page.locator("summary").first).to_be_visible()
    page.reload()
    expect(page.get_by_text("Projelerim (1)")).to_be_visible()
    page.get_by_text("Çıkış yap").click()
    expect(page.get_by_role("button", name="Giriş yap")).to_be_visible()
    browser.close()
