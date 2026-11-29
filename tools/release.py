"""Publish one Badge Studio release from the laptop: build, verify, tag and upload the APK.

    uv run python release.py --notes notes.md             (from a clean main equal to origin/main)
    uv run python release.py --notes notes.md --dry-run   (all checks and the build, no tag or upload)

The version comes from gradle.properties. The script refuses when the tree is not a clean main,
the version is released already or its tag points at another commit, the version is not newer than
the latest release, the notes or the APK contain a private pattern (read from
.git/info/private-patterns, which stays out of the repository) or dash punctuation, or the APK is
not signed with the release key. A run that failed after tagging HEAD resumes where it stopped.
After the upload it downloads the asset again and compares its SHA-256.
"""

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
REPO = TOOLS.parent
PACKAGE = "io.github.nghorbani.ledbadge"
CERT_SUBJECT = "CN=nghorbani"
CERT_SHA256 = "bb8a4e5e83095fe41377f2ab181c61cd384a69df498495ea748ac0d8a31bcc3f"
# No leading zeros, so a version is written one way only; the app's tag parser refuses them too.
VERSION = re.compile(r"^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$")
DASHES = re.compile("[" + chr(0x2013) + chr(0x2014) + "]| -- ")  # en dash, em dash, spaced --


def parse_version(text):
    m = VERSION.match(text)
    if not m or any(int(part) > 99 for part in m.groups()[1:]):
        raise ValueError(f"version must be major.minor.patch with minor and patch up to 99, got {text!r}")
    return tuple(int(part) for part in m.groups())


def version_code(text):
    major, minor, patch = parse_version(text)
    return major * 10000 + minor * 100 + patch


def is_newer(version, latest_tag):
    """True when version is above the latest release tag (vX.Y.Z), or there is no release yet."""
    if latest_tag is None:
        return True
    return parse_version(version) > parse_version(latest_tag.removeprefix("v"))


def read_version(repo):
    for line in (Path(repo) / "gradle.properties").read_text(encoding="utf-8").splitlines():
        if line.startswith("version="):
            return line.split("=", 1)[1].strip()
    raise ValueError("gradle.properties has no version= line")


def read_patterns(repo):
    common = subprocess.run(["git", "rev-parse", "--git-common-dir"], cwd=repo, check=True,
                            capture_output=True, text=True).stdout.strip()
    path = (Path(repo) / common / "info" / "private-patterns").resolve()
    if not path.is_file():
        raise SystemExit(f"missing {path}: the private pattern list is required for a release")
    lines = (line.strip() for line in path.read_text(encoding="utf-8").splitlines())
    patterns = [line for line in lines if line and not line.startswith("#")]
    if not patterns:
        raise SystemExit(f"{path} has no patterns: the private pattern list is required for a release")
    return patterns


def note_hits(text, patterns):
    """(line number, matched text) for every private pattern or dash punctuation in the notes."""
    rx = re.compile("|".join(f"(?:{p})" for p in patterns), re.I) if patterns else None
    hits = []
    for n, line in enumerate(text.splitlines(), 1):
        m = (rx.search(line) if rx else None) or DASHES.search(line)
        if m:
            hits.append((n, m.group(0)))
    return hits


def apk_hits(apk, patterns):
    """(entry, matched bytes) for private patterns anywhere in the APK, UTF-16 text included."""
    if not patterns:
        return []
    rx = re.compile("|".join(f"(?:{p})" for p in patterns).encode(), re.I)
    hits = []
    with zipfile.ZipFile(apk) as z:
        for info in z.infolist():
            data = z.read(info)
            for view in (data, data.replace(b"\x00", b"")):
                m = rx.search(view)
                if m:
                    hits.append((info.filename, m.group(0)))
                    break
    return hits


def parse_badging(output):
    line = next(line for line in output.splitlines() if line.startswith("package:"))
    fields = dict(re.findall(r"(\w+)='([^']*)'", line))
    return {k: fields[k] for k in ("name", "versionCode", "versionName")}


def parse_certs(output):
    subjects = re.findall(r"certificate DN: (.+)", output)
    digests = re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})", output)
    return list(zip((s.strip() for s in subjects), digests, strict=True))


def run(*cmd, cwd=REPO, capture=True):
    result = subprocess.run(cmd, cwd=cwd, capture_output=capture, text=True)
    if result.returncode != 0:
        raise SystemExit(f"failed: {' '.join(map(str, cmd))}\n{result.stderr or ''}")
    return result.stdout if capture else ""


PROPERTY = re.compile(r"((?:\\.|[^\\=:\s])*)\s*[=:]?\s*(.*)", re.S)
PROPERTY_ESCAPE = re.compile(r"\\(u[0-9a-fA-F]{4}|.)", re.S)
CONTROL = {"t": "\t", "n": "\n", "r": "\r", "f": "\f"}


def _unescape(text):
    def one(m):
        s = m.group(1)
        return chr(int(s[1:], 16)) if len(s) == 5 else CONTROL.get(s, s)
    return PROPERTY_ESCAPE.sub(one, text)


def parse_properties(text):
    """key=value pairs as java.util.Properties.load reads them, the way Gradle reads local.properties:
    # and ! comments, =, : or whitespace as separator, backslash escapes and continuation lines."""
    props = {}
    lines = iter(text.splitlines())
    for raw in lines:
        line = raw.lstrip()
        if not line or line[0] in "#!":
            continue
        while (len(line) - len(line.rstrip("\\"))) % 2:
            line = line[:-1] + next(lines, "").lstrip()
        key, value = PROPERTY.match(line).groups()
        props[_unescape(key)] = _unescape(value)
    return props


def local_properties():
    path = REPO / "local.properties"
    return parse_properties(path.read_text(encoding="utf-8")) if path.is_file() else {}


def apk_paths():
    """Where Gradle writes the release APK and where released APKs are kept."""
    root = local_properties().get("buildRoot")
    out = Path(root) / REPO.name if root else REPO
    build = out / "app" / ("outputs" if root else "build/outputs") / "apk" / "release" / "app-release.apk"
    archive = Path(root) / "apk" if root else REPO / "build" / "apk"
    return build, archive


def build_tools():
    """The newest build-tools folder of the SDK Gradle uses: sdk.dir, else ANDROID_HOME."""
    sdk = (local_properties().get("sdk.dir") or os.environ.get("ANDROID_HOME")
           or os.environ.get("ANDROID_SDK_ROOT"))
    folder = Path(sdk) / "build-tools" if sdk else None
    versions = sorted(folder.iterdir(), key=lambda p: tuple(int(x) for x in re.findall(r"\d+", p.name))) \
        if folder and folder.is_dir() else []
    if not versions:
        raise SystemExit("no Android build-tools found: set sdk.dir in local.properties or ANDROID_HOME")
    return versions[-1]


def sha256(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def check_tree():
    if run("git", "branch", "--show-current").strip() != "main":
        raise SystemExit("release from main only")
    if run("git", "status", "--porcelain").strip():
        raise SystemExit("the working tree is not clean")
    run("git", "fetch", "-q", "origin")
    if run("git", "rev-parse", "HEAD") != run("git", "rev-parse", "origin/main"):
        raise SystemExit("main is not equal to origin/main")


def release_lookup(result):
    """Tag name from `gh release view`, None when there is no such release; any other failure stops."""
    if result.returncode == 0:
        return result.stdout.strip() or None
    if "release not found" in (result.stderr or "").lower():
        return None
    raise SystemExit(f"could not look up the releases: {(result.stderr or '').strip()}")


def release_tag(*tag):
    """The latest release's tag, or with a tag argument that tag if it has a release; None otherwise."""
    return release_lookup(subprocess.run(["gh", "release", "view", *tag, "--json", "tagName", "--jq",
                                          ".tagName"], cwd=REPO, capture_output=True, text=True))


def tag_plan(tag, local, remote, head, released):
    """What publishing still needs: "create" the tag, "push" it, or only "publish" the release.

    local is (tag object, commit) of the local tag or None, remote the tag object on origin or None.
    A run that failed after tagging resumes on the next run, as long as the tag is on HEAD, origin
    has the same tag and the release does not exist yet."""
    if released:
        raise SystemExit(f"{tag} is released already; a published version is never replaced")
    if local is None:
        if remote:
            raise SystemExit(f"tag {tag} exists only on origin; fetch it and check where it points")
        return "create"
    tag_object, commit = local
    if commit != head:
        raise SystemExit(f"tag {tag} points at {commit[:7]}, not at HEAD {head[:7]}")
    if remote is None:
        return "push"
    if remote != tag_object:
        raise SystemExit(f"tag {tag} on origin differs from the local one; check both by hand")
    return "publish"


def tag_state(tag):
    """(local tag object and commit or None, tag object on origin or None) for tag_plan."""
    local = None
    if run("git", "tag", "--list", tag).strip():
        local = (run("git", "rev-parse", f"refs/tags/{tag}").strip(),
                 run("git", "rev-parse", f"refs/tags/{tag}^{{commit}}").strip())
    remote = run("git", "ls-remote", "--tags", "origin", f"refs/tags/{tag}").split()
    return local, (remote[0] if remote else None)


def verify_apk(apk, version, patterns):
    tools = build_tools()
    exe = ".bat" if sys.platform == "win32" else ""
    certs = parse_certs(run(str(tools / f"apksigner{exe}"), "verify", "--print-certs", str(apk)))
    if certs != [(CERT_SUBJECT, CERT_SHA256)]:
        raise SystemExit(f"APK is not signed with the release key: {certs}")
    aapt = ".exe" if sys.platform == "win32" else ""
    badging = parse_badging(run(str(tools / f"aapt2{aapt}"), "dump", "badging", str(apk)))
    expected = {"name": PACKAGE, "versionCode": str(version_code(version)), "versionName": version}
    if badging != expected:
        raise SystemExit(f"APK identity {badging} differs from {expected}")
    hits = apk_hits(apk, patterns)
    if hits:
        raise SystemExit(f"APK contains private text in {sorted({name for name, _ in hits})}")


def parse_args(argv=None):
    ap = argparse.ArgumentParser(description="Publish one Badge Studio release.")
    ap.add_argument("--notes", required=True, type=lambda p: Path(p).resolve(),
                    help="release notes (Markdown)")
    ap.add_argument("--dry-run", action="store_true", help="run every check and the build, publish nothing")
    return ap.parse_args(argv)


def main():
    args = parse_args()

    check_tree()
    version = read_version(REPO)
    tag = f"v{version}"
    version_code(version)
    head = run("git", "rev-parse", "HEAD").strip()
    tag_plan(tag, *tag_state(tag), head, released=release_tag(tag) is not None)  # refuse before the build
    latest = release_tag()
    if not is_newer(version, latest):
        raise SystemExit(f"{version} is not newer than the latest release {latest}")
    patterns = read_patterns(REPO)
    notes = args.notes.read_text(encoding="utf-8")
    title = f"Badge Studio {version}"
    hits = note_hits(notes, patterns) + note_hits(title, patterns)
    if hits:
        raise SystemExit(f"notes or title contain private text or dash punctuation on lines {hits}")

    build_tools()  # stop before the long build when the SDK cannot be found
    gradlew = "gradlew.bat" if sys.platform == "win32" else "./gradlew"
    run(str(REPO / gradlew) if sys.platform == "win32" else gradlew, "clean", ":app:assembleRelease",
        "--console=plain", "-q", capture=False)
    built, archive = apk_paths()
    verify_apk(built, version, patterns)
    archive.mkdir(parents=True, exist_ok=True)
    apk = archive / f"BadgeStudio-{version}.apk"
    shutil.copyfile(built, apk)
    print(f"{apk}: signed, {PACKAGE} {version} ({version_code(version)}), sha256 {sha256(apk)}")
    if args.dry_run:
        print("dry run: no tag, no release")
        return

    # The build took minutes: read the tag and release state again before acting on it.
    plan = tag_plan(tag, *tag_state(tag), head, released=release_tag(tag) is not None)
    if plan == "create":
        run("git", "tag", "-a", tag, "-m", title, head)
    if plan in ("create", "push"):
        run("git", "push", "-q", "origin", tag)
    run("gh", "release", "create", tag, "--verify-tag", "--title", title, "--notes-file", str(args.notes),
        str(apk))
    with tempfile.TemporaryDirectory() as tmp:
        run("gh", "release", "download", tag, "--pattern", apk.name, "--dir", tmp)
        if sha256(Path(tmp) / apk.name) != sha256(apk):
            raise SystemExit("the uploaded APK differs from the built one; check the release by hand")
    print(f"released {tag}: uploaded APK matches sha256 {sha256(apk)}")


if __name__ == "__main__":
    main()
