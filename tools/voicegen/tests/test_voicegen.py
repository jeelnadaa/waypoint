import json
import pathlib
import shutil

import pytest

from voicegen import pack, script

CHARS = pathlib.Path(__file__).resolve().parents[1] / "characters"
NAMES = ["sergeant", "hustler", "outlaw", "netrunner", "builder", "arcade", "sage", "scavenger", "swordmaster", "shipmind", "captain"]


@pytest.mark.parametrize("name", NAMES)
def test_script_covers_required_events_and_buckets(name):
    c = script.load_character(CHARS / name)
    lines = script.expand(c)
    events = {l.event for l in lines}
    assert set(script.REQUIRED) <= events
    for ev in ("turn_left", "turn_right"):
        slots = {l.slot for l in lines if l.event == ev}
        assert set(script.METRIC) | set(script.IMPERIAL) | {"now"} <= slots
    assert all(len(l.text) < 80 for l in lines), "lines must stay short (under ~3 s)"


@pytest.mark.parametrize("name", NAMES)
def test_lines_use_the_worlds_words(name):
    c = script.load_character(CHARS / name)
    lines = script.expand(c)
    lex = script.theme_lexicon(c["theme"])
    arrived = script.lex_word(lex, "arrived")
    assert any(arrived in l.text for l in lines if l.event == "arrive")
    assert script.default_word_leaks(c, lines) == []


def test_unknown_placeholder_or_event_fails():
    c = script.load_character(CHARS / "sergeant")
    bad = dict(c, lines={**c["lines"], "teleport": {"now": ["Zap."]}})
    with pytest.raises(ValueError):
        script.expand(bad)


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_build_writes_a_valid_pack(tmp_path):
    manifest = pack.build(CHARS / "sergeant", "tone", takes=1, out_root=tmp_path, units="metric", use_asr=False, log=lambda *_: None)
    out = tmp_path / "sergeant"
    data = json.loads((out / "voice.json").read_text(encoding="utf-8"))
    assert data == manifest
    for event in script.REQUIRED:
        assert data["lines"][event]
    for slots in data["lines"].values():
        for clips in slots.values():
            for c in clips:
                assert (out / c["file"]).stat().st_size > 200
                assert c["text"]
    assert "not cloned" in (out / "SOURCE.md").read_text(encoding="utf-8")
    assert not (tmp_path / ".sergeant.partial").exists()  # built aside, then swapped in


def test_word_check_normalises_numbers_and_spelling():
    from voicegen.qa import word_error_rate
    assert word_error_rate("Two hundred metres. Left turn.", "200 meters left turn.") == 0
    assert word_error_rate("Aight, hang a left.", "Alright, hang left") == 0
    assert word_error_rate("Keep ridin' for a hundred metres.", "Keep riding for 100 meters.") == 0
    assert word_error_rate("Hold course for three kilometres.", "Hold course for 3 km.") == 0
    assert word_error_rate("Left in three hundred metres.", "Right in three hundred meters") > 0
    # Sound-alikes Whisper cannot separate are not mistakes in the take.
    assert word_error_rate("One mile, bear right, partner.", "one-mile bare rights partners.") == 0
    assert word_error_rate("Roundabout ahead.", "Round about ahead.") == 0
    assert word_error_rate("Off course. Retasking.", "Of course retasking.") == 0
    assert word_error_rate("Deviation detected. Re-tasking.", "Deviation detected, retasking.") == 0
    assert word_error_rate("Two miles, we spinnin' it around.", "Two miles we spin in it around.") == 0
    # Real slurs still fail.
    assert word_error_rate("One mile, sharp right, watch it.", "Will Miles Sharp rate watch it?") > 0.3


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_only_regenerates_the_named_lines(tmp_path):
    quiet = lambda *_: None
    pack.build(CHARS / "sergeant", "tone", takes=1, out_root=tmp_path, units="metric", use_asr=False, log=quiet)
    out = tmp_path / "sergeant"
    before = {p.name: p.stat().st_mtime_ns for p in (out / "clips").iterdir()}
    first = script.expand(script.load_character(CHARS / "sergeant"), "metric")[0]
    import time; time.sleep(0.05)
    manifest = pack.build(CHARS / "sergeant", "tone", takes=1, out_root=tmp_path, units="metric", use_asr=False,
                          log=quiet, only={first.key})
    after = {p.name: p.stat().st_mtime_ns for p in (out / "clips").iterdir()}
    assert after.keys() == before.keys()
    changed = [n for n in after if after[n] != before[n]]
    assert changed == [first.file.split("/")[-1]]
    assert json.loads((out / "voice.json").read_text(encoding="utf-8")) == manifest
    with pytest.raises(ValueError):
        pack.build(CHARS / "sergeant", "tone", out_root=tmp_path, units="metric", use_asr=False, log=quiet, only={"nope/now#0"})


def test_kokoro_takes_differ():
    from voicegen.adapters import take_variant
    takes = {take_variant("One mile, sharp right.", 1.1, seed) for seed in range(4)}
    assert len(takes) == 4
    assert take_variant("One mile, sharp right.", 1.1, 0) == ("One mile, sharp right.", 1.1)


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_build_all_batches_and_writes_stats(tmp_path):
    stats_file = tmp_path / "stats.json"
    stats = pack.build_all([CHARS / "sergeant", CHARS / "netrunner"], "tone", takes=2, out_root=tmp_path,
                           units="metric", use_asr=False, batch_size=8, stats_path=stats_file, log=lambda *_: None)
    assert set(stats) == {"sergeant", "netrunner"}
    saved = json.loads(stats_file.read_text(encoding="utf-8"))
    for cid in ("sergeant", "netrunner"):
        assert saved[cid]["rejected"] == 0
        assert saved[cid]["lines"] > 100
        assert (tmp_path / cid / "voice.json").is_file()
        assert "not cloned" in (tmp_path / cid / "SOURCE.md").read_text(encoding="utf-8")


def test_every_character_says_the_roundabout_exit():
    for d in CHARS.iterdir():
        lines = script.expand(script.load_character(d), "metric")
        exits = {l.slot: l.text for l in lines if l.event == "roundabout_exit"}
        assert set(exits) == set("123456"), d.name
        assert "third" in exits["3"]
        # A driver must hear the plain word, whatever the world calls it.
        assert all("roundabout" in l.text.lower() for l in lines if l.event == "roundabout"), d.name
        assert all("exit" in l.text.lower() for l in lines if l.event.startswith("exit_") or l.event == "roundabout_exit"), d.name
        for side in ("left", "right"):
            assert all(side in l.text.lower() for l in lines if l.event.endswith("_" + side)), d.name


def test_elevenlabs_answers_are_cached_and_capped(tmp_path, monkeypatch):
    from voicegen import adapters
    monkeypatch.setenv("ELEVENLABS_API_KEY", "test")
    a = adapters.ElevenLabsAdapter()
    a.cache = tmp_path
    calls = []
    monkeypatch.setattr(a, "_fetch", lambda vid, body, path: (calls.append(body["text"]), path.write_bytes(b"x")))
    monkeypatch.setattr(a, "_decode", lambda path: adapters.Audio(None, 44100))
    a.synthesize("Left turn.", "id|Adam|gruff", "firm")
    a.synthesize("Left turn.", "id|Adam|gruff", "firm")
    assert calls == ["[gruff, commanding] Left turn."]  # the second call came from the cache
    monkeypatch.undo()
    a.credits = a.budget
    with pytest.raises(RuntimeError, match="credits"):
        a._fetch("id", {}, tmp_path / "y.mp3")


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_each_recording_is_made_once_and_only_bad_ones_again(tmp_path):
    from voicegen import adapters, qa
    lines = script.expand(script.load_character(CHARS / "captain"), "metric")
    asked = []

    class Counting(adapters.ToneAdapter):
        def synthesize_batch(self, items, voice, speed=1.0, seed=0):
            asked.extend((seed, *i) for i in items)
            return super().synthesize_batch(items, voice, speed, seed)

    class Stutters(qa.Checker):
        """The first take of "Hard to the left!" says it twice."""
        def __init__(self): super().__init__(use_asr=False)
        def check(self, text, a):
            bad = text == "Hard to the left!" and sum(t == text for _, t, _ in asked) == 1
            return qa.TakeReport(not bad, 0 if bad else 10, ["said twice"] if bad else [], text)

    pack.build(CHARS / "captain", "tone", takes=3, out_root=tmp_path, units="metric", batch_size=200, adapter=Counting(), checker=Stutters(), log=lambda *_: None)
    first = [a[1:] for a in asked if a[0] == 0]
    assert len(first) == len(set(first)) < 80 < len(lines)
    assert first.count(("Two hundred metres!", "")) == 1
    assert [a[1] for a in asked if a[0] == 1] == ["Hard to the left!"]
    assert not [a for a in asked if a[0] == 2]
    assert len(list((tmp_path / "captain" / "clips").iterdir())) == len(lines)


def test_every_world_has_its_sound():
    from voicegen import qa
    for d in CHARS.iterdir():
        assert script.load_character(d).get("fx", "") in qa.THEME_FX, d.name


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
@pytest.mark.parametrize("fx", ["radio", "car", "synth", "arcade", "hall", "ship", "wasteland", "deck", "room"])
def test_effects_leave_the_words_whole(tmp_path, fx):
    import numpy as np
    from voicegen import qa
    from voicegen.adapters import Audio, ElevenLabsAdapter
    t = np.arange(44100) / 44100
    voice = Audio((0.4 * np.sin(2 * np.pi * 900 * t)).astype(np.float32), 44100)
    f = tmp_path / "a.ogg"
    qa.encode_ogg(qa.dress(voice, fx), str(f), qa.THEME_FX[fx])
    out = ElevenLabsAdapter._decode(f).samples
    assert 0.9 < len(out) / 44100 < 1.8  # nothing cut off, no long tail
    assert np.sqrt(np.mean(out[4410:39690] ** 2)) > 0.08 and np.max(np.abs(out)) <= 1.2


@pytest.mark.skipif(shutil.which("ffmpeg") is None, reason="ffmpeg not installed")
def test_a_slow_voice_can_be_sped_up_at_the_same_pitch():
    import numpy as np
    from voicegen import qa
    from voicegen.adapters import Audio
    t = np.arange(88200) / 44100
    out = qa.pace(Audio((0.4 * np.sin(2 * np.pi * 900 * t)).astype(np.float32), 44100), 1.25)
    assert abs(len(out.samples) / out.rate - 1.6) < 0.05
    peak = np.argmax(np.abs(np.fft.rfft(out.samples))) * out.rate / len(out.samples)
    assert abs(peak - 900) < 10


def test_a_voice_with_sharp_peaks_is_as_loud_as_a_smooth_one():
    import numpy as np
    from voicegen import qa
    from voicegen.adapters import Audio
    pyln = pytest.importorskip("pyloudnorm")
    rate = 44100
    t = np.arange(rate * 2) / rate
    smooth = 0.1 * np.sin(2 * np.pi * 400 * t)
    peaky = smooth.copy()
    for at in range(3000, len(t) - 300, 9000):  # hard consonants, 18 dB above the voice
        peaky[at:at + 200] *= 8
    loud = []
    for x in (smooth, peaky):
        out = qa.normalize(Audio(x.astype(np.float32), rate)).samples
        assert np.max(np.abs(out)) <= qa.PEAK + 1e-4
        loud.append(pyln.Meter(rate).integrated_loudness(out.astype(np.float64)))
    assert all(abs(v - qa.TARGET_LUFS) < 1.0 for v in loud), loud
