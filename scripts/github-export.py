"""Validate an editor ZIP offline. Optionally publish to a new private GitHub repository."""
import argparse
import os
from pathlib import Path
import re
from subprocess import run
from tempfile import TemporaryDirectory
from zipfile import ZipFile


def extract(archive, root):
    seen = set()
    with ZipFile(archive) as source:
        if not 1 <= len(source.infolist()) <= 80:
            raise ValueError("Invalid file count")
        for entry in source.infolist():
            name = entry.filename
            if (not re.fullmatch(r"[a-zA-Z0-9_-][a-zA-Z0-9_.-]*(/[a-zA-Z0-9_-][a-zA-Z0-9_.-]*)*", name)
                    or name.lower() in seen or entry.file_size > 1000000
                    or name.endswith(".") or "./" in name or len(name) > 200):
                raise ValueError("Invalid file")
            seen.add(name.lower())
            data = source.read(entry).decode("utf-8")
            if re.search(r"(?i)PRIVATE KEY-----|sk-[\w-]{16,}|gh[pousr]_|github_pat_|AKIA[A-Z0-9]{16}|(?:secret|password|api[_-]?key)\s*[:=]\s*['\"]", data):
                raise ValueError("Possible credential. Inspect locally.")
            target = root / name
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_text(data, encoding="utf-8")
            print(name)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("archive")
    parser.add_argument("--private-repo")
    args = parser.parse_args()
    with TemporaryDirectory() as tmp:
        root = Path(tmp)
        extract(args.archive, root)
        if not args.private_repo:
            return
        if not re.fullmatch("[A-Za-z0-9][A-Za-z0-9_-]{0,79}",args.private_repo):
            parser.error("Invalid repository name")
        os.environ["GH_HOST"] = "github.com"
        owner = run(["gh","api","user","--jq",".login"],check=True,capture_output=True,text=True).stdout.strip()
        repo = owner + "/" + args.private_repo
        if input(f"Review all files for secrets. Type {repo} to publish privately: ") != repo:
            return
        for command in (["git","init","-b","main"], ["git","add","-f","--","."],
                        ["git","-c","core.hooksPath=/dev/null","commit","-m","Initial ClineCan project"],
                        ["gh","repo","create",repo,"--private","--source=.","--push"]):
            run(command, cwd=root, check=True)


if __name__ == "__main__":
    main()
