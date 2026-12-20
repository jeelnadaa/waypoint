"""Builds the downloadable pack catalog (SPEC.md §5.4).

    python tools/packs/build_packs.py --out dist-packs

Zips every folder in packs/themes/<id> and packs/voices/<id> reproducibly (sorted entries, fixed timestamps, so a
pack's checksum only changes when its files do) and writes packs.json. CI uploads the result to the repo's
"packs" release, where the app reads it.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import pathlib
import subprocess
import zipfile

ROOT = pathlib.Path(__file__).resolve().parents[2]
KINDS = {"theme": ("themes", "theme.json"), "voice": ("voices", "voice.json")}
FIXED_TIME = (1980, 1, 1, 0, 0, 0)


def pack_version(folder: pathlib.Path) -> int:
    """Commits that touched the pack: grows with every change, never goes back (needs full git history)."""
    out = subprocess.run(["git", "rev-list", "--count", "HEAD", "--", str(folder)], cwd=ROOT, capture_output=True, text=True)
    count = int(out.stdout.strip() or 0) if out.returncode == 0 else 0
    return max(1, count)


def write_zip(folder: pathlib.Path, dest: pathlib.Path) -> None:
    files = sorted(p for p in folder.rglob("*") if p.is_file() and not p.name.startswith("."))
    with zipfile.ZipFile(dest, "w") as z:
        for p in files:
            info = zipfile.ZipInfo(p.relative_to(folder).as_posix(), FIXED_TIME)
            # Audio and fonts are already compressed; storing them keeps extraction fast on the phone.
            info.compress_type = zipfile.ZIP_STORED if p.suffix in (".ogg", ".ttf", ".otf", ".png") else zipfile.ZIP_DEFLATED
            info.external_attr = 0o644 << 16
            z.writestr(info, p.read_bytes())


def build(packs_root: pathlib.Path, out: pathlib.Path, version=pack_version) -> dict:
    out.mkdir(parents=True, exist_ok=True)
    entries = []
    for kind, (sub, manifest_name) in KINDS.items():
        for folder in sorted(p for p in (packs_root / sub).glob("*") if p.is_dir() and not p.name.startswith(".")):
            manifest = json.loads((folder / manifest_name).read_text(encoding="utf-8"))
            if manifest.get("id") != folder.name:
                raise ValueError(f"{folder}: id '{manifest.get('id')}' does not match the folder")
            if kind == "voice" and not (folder / "SOURCE.md").is_file():
                raise ValueError(f"{folder}: every voice pack needs SOURCE.md (AGENTS.md §7)")
            v = version(folder)
            name = f"{kind}-{folder.name}-{v}.zip"
            write_zip(folder, out / name)
            data = (out / name).read_bytes()
            entry = {
                "kind": kind, "id": folder.name, "name": manifest.get("name", folder.name),
                "description": manifest.get("description", ""), "version": v,
                "minApp": manifest.get("minAppVersion", 0), "size": len(data),
                "sha256": hashlib.sha256(data).hexdigest(), "file": name,
            }
            if kind == "voice" and manifest.get("theme"):
                entry["theme"] = manifest["theme"]
            entries.append(entry)
    index = {"schema": 1, "packs": entries}
    (out / "packs.json").write_text(json.dumps(index, indent=1, ensure_ascii=False) + "\n", encoding="utf-8")
    return index


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--packs", default=str(ROOT / "packs"))
    ap.add_argument("--out", default=str(ROOT / "dist-packs"))
    args = ap.parse_args()
    index = build(pathlib.Path(args.packs), pathlib.Path(args.out))
    for p in index["packs"]:
        print(f"{p['kind']:6} {p['id']:12} v{p['version']:<4} {p['size'] / 1e6:6.1f} MB  {p['file']}")


if __name__ == "__main__":
    main()
