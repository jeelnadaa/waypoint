import datetime
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parents[3]
sys.path.insert(0, str(ROOT / "tools" / "refresh"))
import refresh as r  # noqa: E402

FRESH = {"places": 1, "routing": 1, "basemap": 1, "buildings": 1}


def test_what_is_old_is_built_again_and_again_until_it_works():
    assert r.look(FRESH, set()) == ([], [])
    assert r.look({**FRESH, "places": 14}, set()) == (["places"], [])
    assert r.look({**FRESH, "places": 15}, {"places.yml"}) == ([], [])  # already building
    assert r.look({**FRESH, "places": 28, "buildings": 89}, set()) == (["places"], ["places"])
    assert r.look({**FRESH, "basemap": None}, set()) == (["basemap"], ["basemap"])


def test_age_counts_from_the_upload():
    now = datetime.datetime(2027, 1, 15, 3, tzinfo=datetime.timezone.utc)
    assert r.age("2027-01-01T02:00:00Z", now) == 14
    assert r.age(None, now) is None


def test_a_second_build_on_one_day_is_newer_too():
    catalog = {"schema": 1, "areas": [{"id": "monaco", "version": 20270101}, {"id": "india", "version": 20270115}]}
    today = datetime.date(2027, 1, 15)
    assert r.next_version(today, r.published(catalog, "india")) == 20270116
    assert r.next_version(today, r.published(catalog, "monaco")) == 20270115
    assert r.next_version(today, r.published(None, "india")) == 20270115


def test_every_workflow_exists_takes_a_region_and_leaves_the_schedule_to_this_job():
    for name in (w for w, _ in r.DATA.values()):
        text = (ROOT / ".github" / "workflows" / name).read_text(encoding="utf-8")
        assert "region:" in text and "workflow_dispatch" in text and not re.search(r"^\s+schedule:", text, re.M), name
    assert re.search(r"^\s+schedule:", (ROOT / ".github" / "workflows" / r.SELF).read_text(encoding="utf-8"), re.M)
