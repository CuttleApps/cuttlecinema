"""Write the GitHub release body from ci/whats-new.json, or from the commit titles when nothing was added there."""

import json
import re
import subprocess
import sys
from pathlib import Path


NOTES = Path("ci/whats-new.json")


def git(*args):
    return subprocess.check_output(["git", *args], text=True)


def entries(previous_tag):
    current = json.loads(NOTES.read_text(encoding="utf-8"))
    if not previous_tag:
        return current
    listed = git("ls-tree", "--name-only", previous_tag, "--", str(NOTES))
    previous = json.loads(git("show", f"{previous_tag}:{NOTES}")) if listed else []
    new = [entry for entry in current if entry not in previous]
    if new:
        return new
    subjects = git("log", "--no-merges", "--format=%s", f"{previous_tag}..HEAD").splitlines()
    titles = [re.sub(r" \(#\d+\)$", "", subject) for subject in subjects]
    return [{"title": title, "body": ""} for title in dict.fromkeys(titles)][:20] or [
        {"title": "This build uses the same source as the previous release.", "body": ""}
    ]


def main():
    previous_tag, body_path = sys.argv[1:]
    # The website's What's new page reads this heading and the bullets under it.
    bullets = [f"- **{e['title']}** — {e['body']}" if e["body"] else f"- {e['title']}" for e in entries(previous_tag)]
    Path(body_path).write_text("## What's new\n\n" + "\n".join(bullets) + "\n\nInstall `CuttleCinema.apk` below.\n", encoding="utf-8")


if __name__ == "__main__":
    main()
