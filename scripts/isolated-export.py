"""Run a downloaded demo ZIP in an ephemeral networkless Node sandbox."""
from pathlib import Path
from subprocess import run
from tempfile import TemporaryDirectory
from zipfile import ZipFile
import sys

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
    names = {"server.mjs", "style.css", "app.js", "index.html"}
    assert len(archive.infolist()) == len(names) and set(archive.namelist()) == names
    for entry in archive.infolist():
        assert entry.file_size <= 250000
        file = root / entry.filename
        file.write_bytes(archive.read(entry))
        file.chmod(0o444)
    if sys.argv[1].endswith(".sql.zip"):
        probe = probe.replace("['Demo']", "['Tasarımı incele','Testleri çalıştır','Sürümü yayınla']")
    run(["docker", "run", "--env", "DB_FILE=:memory:", "--rm", "--network=none", "--read-only", "--cap-drop=ALL",
         "--security-opt=no-new-privileges", "--user=1000:1000", "--pids-limit=48",
         "--memory=192m", "--cpus=0.5", "--log-driver=none", "--workdir=/app",
         "--mount", f"type=bind,src={root},dst=/app,readonly", "--entrypoint=timeout",
         "clinecan-sandbox:phase3", "12", "node", "--input-type=module", "-e", probe],
        check=True, timeout=30)
