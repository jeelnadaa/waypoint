import hashlib
import json
import pathlib
import sys
import zipfile

import pytest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import build_packs  # noqa: E402


def make_voice(root: pathlib.Path, vid: str, source=True):
    d = root / "voices" / vid
    (d / "clips").mkdir(parents=True)
    (d / "voice.json").write_text(json.dumps({"schema": 1, "id": vid, "name": vid.title(), "theme": "frontier", "lines": {}}))
    (d / "clips" / "a.ogg").write_bytes(b"x" * 100)
    if source:
        (d / "SOURCE.md").write_text("not cloned")
    return d


def test_builds_reproducible_zips_and_a_catalog(tmp_path):
    make_voice(tmp_path / "packs", "outlaw")
    a = build_packs.build(tmp_path / "packs", tmp_path / "out1", version=lambda _: 3)
    b = build_packs.build(tmp_path / "packs", tmp_path / "out2", version=lambda _: 3)
    assert a == b  # same files -> same checksum
    p = a["packs"][0]
    assert (p["kind"], p["id"], p["version"], p["theme"], p["file"]) == ("voice", "outlaw", 3, "frontier", "voice-outlaw-3.zip")
    data = (tmp_path / "out1" / p["file"]).read_bytes()
    assert p["size"] == len(data) and p["sha256"] == hashlib.sha256(data).hexdigest()
    names = zipfile.ZipFile(tmp_path / "out1" / p["file"]).namelist()
    assert sorted(names) == ["SOURCE.md", "clips/a.ogg", "voice.json"]  # files at the zip root, no folder prefix
    assert json.loads((tmp_path / "out1" / "packs.json").read_text()) == a


def test_refuses_voice_packs_without_source(tmp_path):
    make_voice(tmp_path / "packs", "outlaw", source=False)
    with pytest.raises(ValueError, match="SOURCE.md"):
        build_packs.build(tmp_path / "packs", tmp_path / "out", version=lambda _: 1)


def test_real_packs_build(tmp_path):
    index = build_packs.build(build_packs.ROOT / "packs", tmp_path, version=lambda _: 1)
    ids = {(p["kind"], p["id"]) for p in index["packs"]}
    assert ("voice", "outlaw") in ids and ("voice", "hustler") in ids
