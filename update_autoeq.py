"""Actualiza `autoeq.txt`, los perfiles de audífonos incluidos en Nómada, con los del proyecto AutoEQ
(https://github.com/jaakkopasanen/AutoEq, licencia MIT). Necesita git e internet; tarda menos de un minuto.

    .venv/Scripts/python.exe update_autoeq.py            los descarga
    .venv/Scripts/python.exe update_autoeq.py <carpeta>  usa un clon que ya tengas
"""
import re
import subprocess
import sys
import tempfile
from pathlib import Path
from urllib.parse import unquote

import autoeq
import parametric

URL = "https://github.com/jaakkopasanen/AutoEq.git"
SUFFIX = " ParametricEQ.txt"


def git(repo, *args, data: bytes | None = None) -> bytes:
    return subprocess.run(["git", "-C", str(repo), *args], input=data, stdout=subprocess.PIPE, check=True).stdout


def read_blobs(repo, ids: list[str]) -> dict[str, str]:
    """El contenido de esos archivos, pedidos de una vez (el clon llega sin ninguno)."""
    git(repo, "-c", "fetch.negotiationAlgorithm=noop", "fetch", "-q", "origin", "--no-tags", "--no-write-fetch-head",
        "--filter=blob:none", "--stdin", data="\n".join(ids).encode())
    raw, out, at = git(repo, "cat-file", "--batch", data="\n".join(ids).encode()), {}, 0
    while at < len(raw):
        end = raw.index(b"\n", at)
        oid, _, size = raw[at:end].decode().split()
        out[oid] = raw[end + 1:end + 1 + int(size)].decode("utf-8-sig")
        at = end + 1 + int(size) + 1
    return out


def build(repo) -> str:
    tree = {}
    for entry in git(repo, "ls-tree", "-r", "-z", "HEAD").decode().split("\0"):
        if entry:
            meta, path = entry.split("\t", 1)
            tree[path] = meta.split()[2]
    # results/<fuente>/[<equipo> ]<tipo>/<modelo>/<modelo> ParametricEQ.txt
    files = {path: oid for path, oid in tree.items() if path.startswith("results/") and path.endswith(SUFFIX)}
    texts = read_blobs(repo, sorted({*files.values(), tree["results/README.md"], tree["LICENSE"]}))
    recommended = {unquote(p) for p in re.findall(r"^- \[.*?\]\(\./(.+)\)$", texts[tree["results/README.md"]], re.M)}

    lines = []
    for path, oid in files.items():
        _, source, kind, folder, name = path.split("/")
        preamp, bands, skipped = parametric.parse(texts[oid])
        if skipped or len(bands) > parametric.MAX_BANDS:
            raise SystemExit(f"Nómada no puede usar entero: {path}")
        lines.append(autoeq.to_line(name.removesuffix(SUFFIX), source, kind, f"{source}/{kind}/{folder}" in recommended,
                                    preamp, [b for b in bands if b["enabled"]]))
    commit = git(repo, "log", "-1", "--format=%h, %cs").decode().strip()
    head = f"Perfiles de audífonos de AutoEQ ({URL.removesuffix('.git')}, {commit}).\n" \
           "Lo genera update_autoeq.py: no lo edites a mano. Columnas en autoeq.py.\n\n" + texts[tree["LICENSE"]].strip()
    print(f"{len(lines)} perfiles, {sum(line.split(chr(9))[3] == '1' for line in lines)} recomendados ({commit})")
    return "".join(f"# {line}".rstrip() + "\n" for line in head.splitlines()) + "\n".join(sorted(lines, key=str.casefold)) + "\n"


def main():
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tmp:  # git deja archivos de solo lectura
        repo = sys.argv[1] if len(sys.argv) > 1 else tmp
        if repo == tmp:
            subprocess.run(["git", "clone", "-q", "--depth", "1", "--filter=blob:none", "--no-checkout", URL, tmp], check=True)
        text = build(repo)
    Path(autoeq.FILE).write_text(text, "utf-8", newline="\n")
    print(f"{autoeq.FILE}: {len(text.encode()) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
