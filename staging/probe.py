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
