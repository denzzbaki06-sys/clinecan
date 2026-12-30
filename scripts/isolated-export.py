"""Run a downloaded demo ZIP in an ephemeral networkless Node sandbox."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import sys
import uuid
from subprocess import TimeoutExpired

probe = """
import {spawn} from 'node:child_process';
import assert from 'node:assert/strict';
const child = spawn(process.execPath,['server.mjs'],{stdio:'ignore'});
const url='http://127.0.0.1:3000';
try {
  let page;
  for (let attempt=0;attempt<50;attempt++) {
    try { page=await fetch(url); break; }
    catch { await new Promise(r=>setTimeout(r,100)); }
  }
  assert.equal(page?.status,200);
  assert.match(await page.text(),/app.js/);
  for (const path of ['/app.js','/style.css']) assert.equal((await fetch(url+path)).status,200);
  assert.equal((await fetch(url+'/server.mjs')).status,404);
  assert.deepEqual(await (await fetch(url+'/api/tasks')).json(),['Demo']);
  console.log('Isolated full-stack HTTP, assets and tasks API passed');
} finally { child.kill(); }
"""
with TemporaryDirectory() as directory, ZipFile(sys.argv[1]) as archive:
    root = Path(directory)
    root.chmod(0o755)
    web = {"style.css", "app.js", "index.html"}
    backend = {"server.mjs"}
    names = set(archive.namelist())
    if len(archive.infolist()) != len(names) or names not in [web, backend, web|backend]:
        raise ValueError("Unsupported project layout")
    if names == web:
        probe = """
        import {readFileSync} from 'node:fs';
        import {Script} from 'node:vm';
        import assert from 'node:assert/strict';
        new Script(readFileSync('app.js','utf8'));
        assert.match(readFileSync('index.html','utf8'),/app.js/);
        console.log('Static entry point and JS syntax passed');
        """
    elif names == backend:
        probe=probe[:probe.index("  assert.equal(page?.status")] + """
          assert.equal(page?.status,404);
          assert.ok(Array.isArray(await (await fetch(url+'/api/tasks')).json()));
          console.log('Isolated backend and database passed');
        } finally {child.kill();}
        """
    for entry in archive.infolist():
        if entry.file_size > 1000000: raise ValueError("Oversized file")
        file = root / entry.filename
        file.write_bytes(archive.read(entry))
        file.chmod(0o444)
    if sys.argv[1].endswith(".sql.zip"):
        probe = probe.replace("['Demo']", "['Tasarımı incele','Testleri çalıştır','Sürümü yayınla']")
    name="clinecan-preview-"+uuid.uuid4().hex
    try:
        run(["docker", "run", "--name", name, "--tmpfs", "/tmp:rw,noexec,nosuid,nodev,size=16m", "--ulimit", "fsize=8388608:8388608", "--env", "DB_FILE=/tmp/local.sqlite", "--rm", "--network=none", "--read-only", "--cap-drop=ALL",
         "--security-opt=no-new-privileges", "--user=1000:1000", "--pids-limit=48",
         "--memory=192m", "--cpus=0.5", "--log-driver=none", "--workdir=/app",
         "--mount", f"type=bind,src={root},dst=/app,readonly", "--entrypoint=timeout",
         "clinecan-sandbox:phase3", "12", "node", "--input-type=module", "-e", probe],
            check=True, timeout=45)
    except TimeoutExpired:
        run(["docker","rm","-f",name],timeout=10,check=False)
        raise
