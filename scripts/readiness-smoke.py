"""Run against a local production frontend and a keyless hosted-demo backend."""
from shutil import which
from playwright.sync_api import sync_playwright, expect

with sync_playwright() as playwright:
    browser = playwright.chromium.launch(executable_path=which("chromium") or which("google-chrome"))
    page = browser.new_page()
    status = page.locator(".connection")
    submit = page.locator(".composer .primary")
    prompt = page.locator("#prompt")
    endpoint = "**/api/agent/readiness"
    posts = []
    page.on("request", lambda r: posts.append(r.url) if r.method == "POST" else None)
    page.route(endpoint, lambda r: r.fulfill(status=404))
    page.route(endpoint, lambda r: r.fulfill(status=503), times=1)
    page.goto("http://localhost:5173")
    expect(status).to_contain_text("Sunucu bekleniyor")
    expect(submit).to_be_disabled()
    prompt.fill("Create a personal expense tracking dashboard")
    prompt.press("Control+Enter")
    assert not posts
    expect(status).to_contain_text("404", timeout=10000)
    page.unroute(endpoint)
    page.route(endpoint, lambda r: r.fulfill(json={
        "backend": "READY", "generationMode": "LLM", "llmConfigured": True, "sandbox": "DISABLED"
    }))
    status.locator("button").click()
    expect(page.get_by_test_id("generation-mode")).to_have_text("AI Configured")
    expect(status).to_contain_text("Devre dışı")
    page.context.set_offline(True)
    expect(submit).to_be_disabled()
    expect(status).to_contain_text("Çevrimdışı")
    page.unroute(endpoint)
    page.context.set_offline(False)
    expect(submit).to_be_enabled(timeout=15000)
    expect(page.get_by_test_id("generation-mode")).to_have_text("Demo Mode")
    expect(status).to_contain_text("Devre dışı")
    submit.click()
    expect(page.locator(".status-badge")).to_have_text("Tamamlandı", timeout=45000)
    expect(page.locator(".agent-panel footer")).to_contain_text("Hosted Demo")
    expect(page.locator(".preview-download")).to_have_count(0)
    assert len(posts) == 1
    print(status.inner_text(), "DEMO execution passed")
    browser.close()
