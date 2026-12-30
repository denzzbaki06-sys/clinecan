"""Local TLS acceptance probe for a fresh staging project. Do not log secrets."""
from pathlib import Path
import base64
import http.cookiejar
import json
import os
import secrets
import ssl
import subprocess
import urllib.request as web
from urllib.error import HTTPError
from urllib.parse import urlencode

directory = Path(os.environ["STAGE_SECRETS"])
context = ssl.create_default_context(cafile=str(directory / "certificate.pem"))
jar = http.cookiejar.CookieJar()
client = web.build_opener(web.ProxyHandler({}), web.HTTPSHandler(context=context), web.HTTPCookieProcessor(jar))
password = (directory / "operator-password").read_text().strip()
auth = base64.b64encode(("operator:" + password).encode()).decode()
base = "https://127.0.0.1:8443/api/saas/"

def request(path, payload=None):
    headers = {"Authorization": "Basic " + auth}
    data = None
    if payload is not None:
        headers["X-CSRF-TOKEN"] = request("csrf")["token"]
        if path == "login":
            data = urlencode(payload).encode()
        else:
            headers["Content-Type"] = "application/json"
            data = json.dumps(payload).encode()
    with client.open(web.Request(base + path, data, headers), timeout=10) as response:
        return json.loads(response.read() or b"null")

if os.environ.get("PILOT_TEST") == "1":
    import time

    def pilot(*args):
        return subprocess.check_output(["staging/pilot.sh", *args], text=True).strip()

    def select_user(name):
        global auth
        jar.clear()
        auth = base64.b64encode((name + ":" + pilot("password", name)).encode()).decode()

    def denied(*args):
        result = subprocess.run(["staging/pilot.sh", *args], stdout=subprocess.DEVNULL)
        assert result.returncode != 0

    denied("invite", "guest1")
    denied("password", "guest6")
    for name in ("founder", "guest1"):
        select_user(name)
        login = {"email": name + "@example.invalid", "password": secrets.token_hex(24)}
        request("register", dict(login, name=name, invitation=pilot("invite", name)))
        if name == "founder":
            denied("founder")
        request("login", login)
        for attempt in range(10):
            try:
                token = pilot("code", name)
                break
            except subprocess.CalledProcessError:
                time.sleep(1)
        else:
            raise AssertionError("Mailpit verification unavailable")
        request("verify", {"token":token})
        denied("code", name)
        assert request("me")["verified"]
        if name == "founder":
            pilot("founder")
            select_user(name)
            request("login", login)
            assert request("me")["role"] == "ADMIN"
            request("admin/stats")
        else:
            assert request("me")["role"] == "USER"
            try:
                request("admin/stats")
            except HTTPError as e:
                assert e.code == 403
            else:
                raise AssertionError("Guest reached admin endpoint")
    denied("founder")
    for number in range(2,6):
        assert len(pilot("invite", "guest" + str(number))) == 64
    jar.clear()
    auth = base64.b64encode(("operator:" + password).encode()).decode()
    # Let the gateway's short burst window drain before the existing probe.
    time.sleep(5)
    print("Local founder, five invitation slots, guest separation and Mailpit passed")

address = secrets.token_hex(10) + "@example.org"
user = {"email": address, "password": secrets.token_hex(24)}
try:
    request("register", dict(user, name="Beta"))
except HTTPError as error:
    assert error.code == 410
else:
    raise AssertionError("Invitation gate missing")
invite = subprocess.check_output(["staging/ops.sh", "invite", address], text=True).strip()
request("register", dict(user, name="Beta", invitation=invite))
request("login", user)
assert request("me")["balance"] == 3
assert request("models")["engine"] == "SIMULATION"
assert request("payments/catalog")["provider"] == "DISABLED"
assert any(cookie.secure and cookie.has_nonstandard_attr("HttpOnly") for cookie in jar)

# Dedicated unauthenticated client. Disabled providers must never settle.
anonymous = web.build_opener(web.ProxyHandler({}), web.HTTPSHandler(context=context))
for route, body, media in [
    ("callback", b"token=offline", "application/x-www-form-urlencoded"),
    ("webhook", b'{"status":"SUCCESS"}', "application/json"),
]:
    url = base + "payments/" + route
    for data in (None, body):
        try:
            anonymous.open(web.Request(url, data, {"Content-Type": media}), timeout=10)
        except HTTPError as error:
            assert error.code == 403, (route, error.code)
        else:
            raise AssertionError("Unexpected payment ingress acceptance")
assert request("me")["balance"] == 3
