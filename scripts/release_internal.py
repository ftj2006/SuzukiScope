#!/usr/bin/env python3
"""Prepare a SuzukiScope release for the Google Play internal track.

By default it bumps the version, writes the notes, runs the tests, commits, tags and pushes; the pushed tag starts the
Release workflow (.github/workflows/release.yml), which builds and uploads. --upload-here uploads from this machine
instead (the fallback when GitHub Actions is unavailable).
"""

from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[1]
GRADLE_FILE = ROOT / "androidApp/build.gradle.kts"
CHANGELOG_FILE = ROOT / "CHANGELOG.md"
NOTES_FILE = ROOT / "androidApp/src/main/play/release-notes/en-US/default.txt"
DEFAULT_CREDENTIALS = Path.home() / ".keys/SuzukiScope.json"
VERSION_PATTERN = re.compile(r"^(\d+)\.(\d+)\.(\d+)(-[0-9A-Za-z.-]+)?$")
CHANGELOG_HEADING = re.compile(r"(?m)^## (\S+) \((\d+)\)$")


class ReleaseError(Exception):
    pass


def fail(message: str) -> None:
    raise ReleaseError(message)


def git(*args: str) -> str:
    result = subprocess.run(
        ["git", *args], cwd=ROOT, text=True, capture_output=True, check=False
    )
    if result.returncode:
        fail(result.stderr.strip() or f"git {' '.join(args)} failed")
    return result.stdout.strip()


def gradle_version(text: str) -> tuple[str, int]:
    names = re.findall(r'^\s*versionName\s*=\s*"([^"]+)"\s*$', text, re.MULTILINE)
    codes = re.findall(r"^\s*versionCode\s*=\s*(\d+)\s*$", text, re.MULTILINE)
    if len(names) != 1 or len(codes) != 1:
        fail("Expected exactly one versionName and versionCode in androidApp/build.gradle.kts")
    return names[0], int(codes[0])


def changelog_version(text: str) -> tuple[str, int]:
    match = CHANGELOG_HEADING.search(text)
    if not match:
        fail("Could not find the latest version heading in CHANGELOG.md")
    return match.group(1), int(match.group(2))


def next_version(version_name: str, version_code: int) -> tuple[str, int]:
    match = VERSION_PATTERN.fullmatch(version_name)
    if not match:
        fail(f"Cannot automatically increment versionName {version_name!r}")
    major, minor, patch, suffix = match.groups()
    return f"{major}.{minor}.{int(patch) + 1}{suffix or ''}", version_code + 1


def configure_java() -> dict[str, str]:
    env = os.environ.copy()
    java_home = env.get("JAVA_HOME")
    if not java_home:
        candidates = sorted(Path.home().glob(".local/jdk/jdk-21*")) or sorted(
            Path("/usr/lib/jvm").glob("java-21-openjdk*")
        )
        if not candidates:
            fail("Set JAVA_HOME to JDK 21 (e.g. apt install openjdk-21-jdk-headless)")
        java_home = str(candidates[-1])
        env["JAVA_HOME"] = java_home
        env["PATH"] = f"{java_home}/bin:{env.get('PATH', '')}"

    java = Path(java_home) / "bin/java"
    if not java.is_file():
        fail(f"JAVA_HOME does not contain bin/java: {java_home}")
    result = subprocess.run([str(java), "-version"], text=True, capture_output=True)
    version_output = result.stderr + result.stdout
    if result.returncode or not re.search(r'version "21(?:\.|\")', version_output):
        fail(f"JDK 21 is required; JAVA_HOME points to {java_home}")
    return env


def validate_credentials() -> Path:
    configured = os.environ.get("PLAY_SERVICE_ACCOUNT_JSON")
    credentials = Path(configured).expanduser() if configured else DEFAULT_CREDENTIALS
    if not credentials.is_file():
        fail("Google Play service-account credentials are unavailable")
    try:
        data = json.loads(credentials.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError):
        fail("Google Play service-account credentials are unreadable or invalid JSON")
    if not data.get("client_email") or not data.get("private_key"):
        fail("Google Play credentials do not contain a service-account key")
    return credentials


def configure_gradle_proxy(env: dict[str, str]) -> list[str]:
    proxy = env.get("HTTPS_PROXY") or env.get("https_proxy")
    if not proxy:
        return []
    try:
        parsed = urlsplit(proxy)
        if parsed.scheme != "http" or not parsed.hostname:
            fail("HTTPS_PROXY must be an http:// proxy URL for Gradle publishing")
        if parsed.username or parsed.password:
            fail("Authenticated HTTPS_PROXY URLs are not supported by this release runner")
        port = parsed.port or 80
    except ValueError:
        fail("HTTPS_PROXY is not a valid proxy URL")
    return [f"-Dhttps.proxyHost={parsed.hostname}", f"-Dhttps.proxyPort={port}"]


def preflight(upload_here: bool) -> dict[str, object]:
    if Path(git("rev-parse", "--show-toplevel")).resolve() != ROOT:
        fail("Run this script from the SuzukiScope repository")
    branch = git("branch", "--show-current")
    if branch != "main":
        fail(f"Releases are made from main; current branch is {branch or '(detached)'}")

    current_name, current_code = gradle_version(GRADLE_FILE.read_text(encoding="utf-8"))
    log_name, log_code = changelog_version(CHANGELOG_FILE.read_text(encoding="utf-8"))
    if (current_name, current_code) != (log_name, log_code):
        fail("Gradle version and latest CHANGELOG.md heading do not match")
    if not NOTES_FILE.is_file():
        fail("The Play release-notes file does not exist")
    if not (ROOT / "androidApp/release.keystore").is_file():
        fail("androidApp/release.keystore is missing")
    if upload_here:
        validate_credentials()
    java_env = configure_java()
    gradle_proxy_args = configure_gradle_proxy(java_env)

    head_name, head_code = gradle_version(
        git("show", "HEAD:androidApp/build.gradle.kts")
    )
    pending = (current_name, current_code) != (head_name, head_code)
    if pending and (log_name, log_code) != (current_name, current_code):
        fail("Uncommitted version changes are not a prepared release; inspect them manually")

    status = git("status", "--short", "--untracked-files=all")
    next_name, next_code = (current_name, current_code) if pending else next_version(current_name, current_code)
    if git("tag", "--list", release_tag(next_name, next_code)):
        fail(f"Tag {release_tag(next_name, next_code)} already exists")
    if pending and not NOTES_FILE.read_text(encoding="utf-8").strip():
        fail("Prepared release has empty Play release notes")

    return {
        "branch": branch,
        "current_name": current_name,
        "current_code": current_code,
        "pending": pending,
        "status": status,
        "java_env": java_env,
        "gradle_proxy_args": gradle_proxy_args,
    }


def release_tag(name: str, code: int) -> str:
    """Git tag for a release, e.g. v1.6.45-alpha-build110 (same pattern as the earlier v1.5.29-build13 tags)."""
    return f"v{name}-build{code}"


def commit_and_tag(name: str, code: int, push: bool) -> str:
    """Commits everything in the working tree as the release, tags it, and pushes main and the tag."""
    tag = release_tag(name, code)
    notes = NOTES_FILE.read_text(encoding="utf-8").strip()
    git("add", "-A")
    git("commit", "-q", "-m", f"Release {name} ({code}) to internal track", "-m", notes)
    commit = git("rev-parse", "--short", "HEAD")
    git("tag", "-a", tag, "-m", f"{name} ({code}) on the Play internal track")
    if push:
        git("push", "-q", "origin", "main")
        git("push", "-q", "origin", tag)
    return commit


def collect_notes() -> list[str]:
    print("Enter one release-note bullet per line; a blank line finishes:")
    bullets: list[str] = []
    while True:
        try:
            line = input("- ").strip()
        except EOFError:
            fail("No release notes were provided")
        if not line:
            break
        bullets.append(line if line.startswith("- ") else f"- {line.lstrip('- ').strip()}")
    if not bullets:
        fail("At least one release-note bullet is required")
    if len("\n".join(bullets)) > 500:
        fail("Play release notes exceed the 500-character limit")
    return bullets


def update_release_metadata(name: str, code: int, bullets: list[str]) -> None:
    gradle_text = GRADLE_FILE.read_text(encoding="utf-8")
    name_pattern = re.compile(r'(?m)^(\s*versionName\s*=\s*)"[^"]+"\s*$')
    code_pattern = re.compile(r"(?m)^(\s*versionCode\s*=\s*)\d+\s*$")
    if len(name_pattern.findall(gradle_text)) != 1 or len(code_pattern.findall(gradle_text)) != 1:
        fail("Version fields changed after preflight; no release metadata was updated")
    gradle_text = name_pattern.sub(rf'\g<1>"{name}"', gradle_text)
    gradle_text = code_pattern.sub(rf"\g<1>{code}", gradle_text)

    changelog = CHANGELOG_FILE.read_text(encoding="utf-8")
    first_heading = CHANGELOG_HEADING.search(changelog)
    if not first_heading:
        fail("Could not find the latest version heading in CHANGELOG.md")
    entry = f"## {name} ({code})\n" + "\n".join(bullets) + "\n\n"
    changelog = changelog[: first_heading.start()] + entry + changelog[first_heading.start() :]

    GRADLE_FILE.write_text(gradle_text, encoding="utf-8")
    CHANGELOG_FILE.write_text(changelog, encoding="utf-8")
    NOTES_FILE.write_text("\n".join(bullets) + "\n", encoding="utf-8")


def checked_on_github(status: str) -> str | None:
    """The commit whose Check workflow run passed, when this release adds nothing untested to it, else None.

    The release commit only adds the version bump and notes; everything else must be the pushed HEAD that GitHub
    already tested. Any doubt (uncommitted work, unpushed commits, no gh, a run that failed or hasn't finished) means
    the tests run here instead.
    """
    if status:
        return None
    try:
        head = git("rev-parse", "HEAD")
        git("fetch", "-q", "origin", "main")
        if git("rev-parse", "origin/main") != head:
            return None
        result = subprocess.run(
            ["gh", "run", "list", "--workflow", "check.yml", "--commit", head, "--json", "status,conclusion"],
            cwd=ROOT, capture_output=True, text=True, check=False, timeout=30,
        )
    except (ReleaseError, OSError, subprocess.SubprocessError):
        return None
    if result.returncode:
        return None
    try:
        runs = json.loads(result.stdout or "[]")
    except json.JSONDecodeError:
        return None
    if any(run.get("status") == "completed" and run.get("conclusion") == "success" for run in runs):
        return head[:7]
    return None


def run_gradle(args: list[str], env: dict[str, str], proxy_args: list[str]) -> None:
    result = subprocess.run(
        ["./gradlew", *proxy_args, *args], cwd=ROOT, env=env, check=False
    )
    if result.returncode:
        fail(f"Gradle failed with exit code {result.returncode}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--dry-run", action="store_true", help="run read-only preflight and show the release plan"
    )
    parser.add_argument(
        "--no-commit", action="store_true", help="leave the release uncommitted (no commit, tag or push)"
    )
    parser.add_argument(
        "--no-push", action="store_true", help="commit and tag locally but don't push"
    )
    parser.add_argument(
        "--upload-here",
        action="store_true",
        help="upload to Play from this machine, then commit and tag (fallback when GitHub Actions is unavailable)",
    )
    args = parser.parse_args()
    if not args.upload_here and args.no_commit:
        fail("--no-commit only applies with --upload-here: the Release workflow publishes from the pushed tag")

    info = preflight(args.upload_here)
    current_name = str(info["current_name"])
    current_code = int(info["current_code"])
    if info["pending"]:
        release_name, release_code = current_name, current_code
        bullets = None
        print(f"Prepared release detected: {release_name} ({release_code}); this will retry its upload.")
    else:
        release_name, release_code = next_version(current_name, current_code)
        bullets = None
        print(f"Next release: {release_name} ({release_code}) on the internal track.")

    status = str(info["status"])
    if status:
        print("Working tree changes that will be included in the release:")
        print(status)
    else:
        print("Working tree is clean.")
    checked = None if info["pending"] else checked_on_github(status)
    tests_here = "skipped (Check passed on GitHub for " + checked + ")" if checked else ":core:jvmTest :ui:jvmTest"
    if args.upload_here:
        print(f"Tests: {tests_here}; then :androidApp:publishReleaseBundle from this machine")
    else:
        print(f"Tests here: {tests_here}; the Release workflow tests again, builds and uploads from the tag")
    if args.no_commit:
        print("Afterwards: nothing committed (--no-commit).")
    else:
        print(
            f"Afterwards: commit everything, tag {release_tag(release_name, release_code)}"
            + (" (not pushed)." if args.no_push else ", push main and the tag.")
        )
    if info["gradle_proxy_args"]:
        print("Gradle HTTPS requests will use the configured HTTPS_PROXY.")

    if args.dry_run:
        print("Dry run only: no files changed and nothing will be published.")
        return 0

    if not info["pending"]:
        bullets = collect_notes()
    print("\nRelease notes:")
    if bullets is None:
        print(NOTES_FILE.read_text(encoding="utf-8").rstrip())
    else:
        print("\n".join(bullets))
    confirmation = f"PUBLISH {release_name} ({release_code})"
    if args.upload_here:
        print("\nThis runs the core and UI tests, uploads to the Google Play internal track, then commits and tags.")
    else:
        print("\nThis " + ("" if checked else "runs the core and UI tests, ") + "commits, tags and pushes; the Release workflow then uploads to Play.")
    print("Type exactly to continue: " + confirmation)
    try:
        answer = input("> ").strip()
    except EOFError:
        fail("Publication was not confirmed")
    if answer != confirmation:
        print("Cancelled; no release metadata changed and nothing was published.")
        return 0

    env = info["java_env"]
    proxy_args = info["gradle_proxy_args"]
    assert isinstance(env, dict)
    assert isinstance(proxy_args, list)
    if checked:
        print(f"Tests passed on GitHub for {checked}; not running them again here.")
    else:
        run_gradle(
            [":core:jvmTest", ":ui:jvmTest", "--no-daemon", "--offline", "--console=plain"],
            env,
            proxy_args,
        )
    if bullets is not None:
        update_release_metadata(release_name, release_code, bullets)

    if not args.upload_here:
        commit = commit_and_tag(release_name, release_code, push=not args.no_push)
        tag = release_tag(release_name, release_code)
        if args.no_push:
            print(f"Committed {commit} and tagged {tag} locally; nothing is published until main and the tag are pushed.")
        else:
            print(f"Committed {commit}, tagged {tag} and pushed; the Release workflow is now uploading it.")
            print("Follow it with: gh run watch $(gh run list --workflow release.yml --limit 1 --json databaseId -q '.[0].databaseId')")
        return 0

    run_gradle(
        [":androidApp:publishReleaseBundle", "--no-daemon", "--console=plain"],
        env,
        proxy_args,
    )
    bundles = list((ROOT / "androidApp/build/outputs/bundle/release").glob("*.aab"))
    if not bundles:
        fail("Gradle reported success, but no release bundle was found")
    print(f"Published {release_name} ({release_code}) to the internal track.")
    if args.no_commit:
        print("Release metadata remains uncommitted; commit and push main after verifying the Play upload.")
        return 0
    try:
        commit = commit_and_tag(release_name, release_code, push=not args.no_push)
    except ReleaseError as error:
        # The upload already succeeded; only the git step needs finishing by hand.
        print(f"Published, but the git step failed: {error}", file=sys.stderr)
        print(f"Commit, tag {release_tag(release_name, release_code)} and push by hand.", file=sys.stderr)
        return 1
    pushed = "" if args.no_push else " and pushed"
    print(f"Committed {commit}, tagged {release_tag(release_name, release_code)}{pushed}.")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except ReleaseError as error:
        print(f"Release stopped: {error}", file=sys.stderr)
        raise SystemExit(1)