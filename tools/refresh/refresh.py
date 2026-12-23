"""Keeps the published map data fresh (SPEC.md §4.2). Run every day by .github/workflows/data-refresh.yml.

    refresh.py run                     start the builds that are due, keep the schedules alive, complain when something is stuck
    refresh.py version <list> <region> the version a new build gets: today, or one more than the published one
"""
from __future__ import annotations

import datetime
import json
import os
import subprocess
import sys
import urllib.error
import urllib.request

# release (its list is <release>.json) -> (workflow, days after which it is due)
DATA = {"places": ("places.yml", 14), "routing": ("routing-tiles.yml", 14), "basemap": ("basemap.yml", 14), "buildings": ("buildings.yml", 90)}
SELF = "data-refresh.yml"
REGION = "india"


def published(catalog: dict | None, region: str) -> int:
    return next((a["version"] for a in (catalog or {}).get("areas", []) if a["id"] == region), 0)


def next_version(today: datetime.date, old: int) -> int:
    return max(int(today.strftime("%Y%m%d")), old + 1)


def look(ages: dict[str, int | None], running: set[str]) -> tuple[list[str], list[str]]:
    """(what to build now, what is stuck) from the age in days of every list; None = never published."""
    due = [k for k, (workflow, days) in DATA.items() if (ages[k] is None or ages[k] >= days) and workflow not in running]
    stuck = [k for k, (_, days) in DATA.items() if ages[k] is None or ages[k] >= 2 * days]
    return due, stuck


def age(asset_time: str | None, now: datetime.datetime) -> int | None:
    """Days since GitHub received the list: also right for a version that is no date."""
    return None if not asset_time else (now - datetime.datetime.fromisoformat(asset_time.replace("Z", "+00:00"))).days


def gh(*args: str) -> str:
    return subprocess.run(["gh", *args], check=True, capture_output=True, text=True, encoding="utf-8").stdout


def list_time(repo: str, release: str) -> str | None:
    assets = json.loads(gh("release", "view", release, "--repo", repo, "--json", "assets"))["assets"]
    return next((a["updatedAt"] for a in assets if a["name"] == f"{release}.json"), None)


def run(repo: str) -> int:
    now = datetime.datetime.now(datetime.timezone.utc)
    # GitHub stops schedules after 60 days without activity in the repository; switching them on again starts the count anew.
    for workflow in (SELF, *(w for w, _ in DATA.values())):
        gh("api", "-X", "PUT", f"repos/{repo}/actions/workflows/{workflow}/enable")
    ages = {release: age(list_time(repo, release), now) for release in DATA}
    running = set()
    for workflow, _ in DATA.values():
        runs = json.loads(gh("run", "list", "--repo", repo, "--workflow", workflow, "--limit", "10", "--json", "status"))
        if any(r["status"] != "completed" for r in runs):
            running.add(workflow)
    due, stuck = look(ages, running)
    for release in DATA:
        print(f"{release}: {'never published' if ages[release] is None else f'{ages[release]} days old'}{', building' if DATA[release][0] in running else ', due' if release in due else ''}")
    for release in due:
        gh("workflow", "run", DATA[release][0], "--repo", repo, "-f", f"region={REGION}")
        print("started", DATA[release][0])
    for release in stuck:
        print(f"::error::{release} is more than {2 * DATA[release][1]} days old: its builds keep failing, see {DATA[release][0]}")
    return 1 if stuck else 0


def fetch(repo: str, release: str) -> dict | None:
    try:
        with urllib.request.urlopen(f"https://github.com/{repo}/releases/download/{release}/{release}.json", timeout=60) as r:
            return json.load(r)
    except urllib.error.HTTPError as e:
        if e.code == 404:
            return None
        raise


if __name__ == "__main__":
    where = os.environ.get("GITHUB_REPOSITORY", "jeelnadaa/waypoint")
    if sys.argv[1:] == ["run"]:
        sys.exit(run(where))
    elif len(sys.argv) == 4 and sys.argv[1] == "version":
        print(next_version(datetime.datetime.now(datetime.timezone.utc).date(), published(fetch(where, sys.argv[2]), sys.argv[3])))
    else:
        sys.exit(__doc__)
