"""Render one offline Node/SQLite starter to PNG. No HTTP listener on the host."""
import argparse
import base64
import json
import os
import selectors
import shutil
import subprocess
import tempfile
import time
import uuid
from pathlib import Path
from zipfile import ZipFile
from playwright.sync_api import sync_playwright

# Only this helper exchanges bytes with the browser. Never forward headers or secrets.
BRIDGE = """
import {spawn} from 'node:child_process';
import {createInterface} from 'node:readline';
const server = spawn(process.execPath,['server.mjs'],{stdio:'ignore'});
try {
  for await(const path of createInterface({input:process.stdin})){
    if(!['/','/style.css','/app.js','/api/tasks'].includes(path))break;
    let response;
    for(let n=0;n<40;n++){
      try {
        response=await fetch('http://127.0.0.1:3000'+path,{redirect:'error',signal:AbortSignal.timeout(2000)});
        break;
      } catch { await new Promise(r=>setTimeout(r,100)); }
    }
    if(!response?.ok)break;
    const bytes=Buffer.from(await response.arrayBuffer());
    if(bytes.length>1000000)break;
    console.log(bytes.toString('base64'));
  }
} finally {server.kill();}
"""
paths = {"/":"text/html", "/style.css":"text/css", "/app.js":"application/javascript", "/api/tasks":"application/json"}
origin = "http://preview.invalid"


def snapshot(archive, output):
    name = "clinecan-view-" + uuid.uuid4().hex
    with tempfile.TemporaryDirectory() as directory, ZipFile(archive) as bundle:
        root = Path(directory) / "app"
        root.mkdir(mode=0o755)
        root.chmod(0o755)
        if len(bundle.infolist()) != 4 or set(bundle.namelist()) != {"index.html","style.css","app.js","server.mjs"}:
            raise ValueError("Expected a four-file Node starter")
        for item in bundle.infolist():
            if item.file_size > 1000000:
                raise ValueError("File too large")
            target = root / item.filename
            target.write_bytes(bundle.read(item))
            target.chmod(0o444)
        proc = subprocess.Popen(["docker","run","--rm","-i","--name",name,"--network=none","--read-only",
            "--user=1000:1000","--security-opt=no-new-privileges","--cap-drop=ALL","--memory=192m",
            "--cpus=0.5","--pids-limit=48","--log-driver=none","--tmpfs","/tmp:rw,noexec,nodev,nosuid,size=16m",
            "--ulimit","fsize=8388608:8388608","--env","DB_FILE=/tmp/app.sqlite",
            "--mount",f"type=bind,src={root},dst=/app,readonly","--workdir=/app","--entrypoint=timeout",
            "clinecan-sandbox:phase3","30","node","--input-type=module","-e",BRIDGE],
            stdin=subprocess.PIPE,stdout=subprocess.PIPE)
        responses={}
        try:
            with selectors.DefaultSelector() as selector:
                selector.register(proc.stdout,selectors.EVENT_READ)
                end=time.monotonic()+50
                for path in paths:
                    proc.stdin.write((path+"\n").encode())
                    proc.stdin.flush()
                    data=bytearray()
                    while not data.endswith(b"\n"):
                        if not selector.select(max(0,end-time.monotonic())):
                            raise TimeoutError("Preview timed out")
                        part=os.read(proc.stdout.fileno(),65536)
                        if not part or len(data)+len(part)>1400000:
                            raise ValueError("Invalid preview response")
                        data.extend(part)
                    responses[origin+path]=base64.b64decode(data[:-1],validate=True)
            if not isinstance(json.loads(responses[origin+"/api/tasks"]),list):
                raise ValueError("Invalid tasks response")
        finally:
            proc.stdin.close()
            try:
                proc.wait(timeout=4)
            except subprocess.TimeoutExpired:
                subprocess.run(["docker","rm","-f",name],timeout=10,check=False)
                proc.kill()
                proc.wait()
        # The backend has stopped. Render only the captured, fixed route set.
        with sync_playwright() as playwright:
            browser=playwright.chromium.launch(executable_path=shutil.which("chromium") or shutil.which("google-chrome"))
            context=browser.new_context(service_workers="block",accept_downloads=False)
            def route(request):
                url=request.request.url
                if url not in responses or request.request.method!="GET":
                    return request.abort()
                request.fulfill(body=responses[url],content_type=paths[url[len(origin):]]+"; charset=utf-8",
                    headers={"Content-Security-Policy":"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; form-action 'none'; base-uri 'none'; frame-src 'none'; sandbox allow-scripts allow-same-origin"})
            context.route("**/*",route)
            page=context.new_page()
            page.set_default_timeout(8000)
            errors=[]
            page.on("pageerror",lambda _:errors.append(True))
            page.goto(origin+"/",wait_until="networkidle")
            if errors or page.url!=origin+"/":
                raise ValueError("Preview runtime error or navigation")
            with open(output,"xb") as stream:
                stream.write(page.screenshot())
            browser.close()


if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("archive")
    parser.add_argument("output")
    args=parser.parse_args()
    snapshot(args.archive,args.output)
