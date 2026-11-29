"""The release rules that need no network: version, notes, APK checks."""

import subprocess
import zipfile

import pytest

import release


@pytest.mark.parametrize(("version", "code"), [("0.1.2", 102), ("1.2.3", 10203), ("0.10.0", 1000)])
def test_version_code(version, code):
    assert release.version_code(version) == code


@pytest.mark.parametrize(
    "bad", ["0.1", "v0.1.2", "0.1.2-rc1", "0.1.100", "a.b.c", "0.02.0", "01.2.3", "1.2.03"]
)
def test_only_plain_major_minor_patch_versions(bad):
    with pytest.raises(ValueError):
        release.parse_version(bad)


@pytest.mark.parametrize(("new", "latest", "newer"), [
    ("0.10.0", "v0.9.0", True), ("0.1.2", "v0.1.2", False), ("0.1.1", "v0.1.2", False),
    ("0.2.0", "v0.1.9", True), ("0.1.0", None, True),
])
def test_a_release_must_be_newer_than_the_latest(new, latest, newer):
    assert release.is_newer(new, latest) is newer


def test_reads_the_version_from_gradle_properties(tmp_path):
    (tmp_path / "gradle.properties").write_text("org.gradle.jvmargs=-Xmx2g\nversion=0.3.1\n")
    assert release.read_version(tmp_path) == "0.3.1"


def test_note_hits_cover_private_patterns_and_dash_punctuation():
    patterns = ["secret\\s+board", "example\\.org"]
    text = ("Fine line.\nSee EXAMPLE.org for it.\nA dash " + chr(0x2013) + " here.\nAn em"
            + chr(0x2014) + "dash.\n"
            "Two -- hyphens.\n`--verify-tag` is fine.\n")
    hits = release.note_hits(text, patterns)
    assert [line for line, _ in hits] == [2, 3, 4, 5]


def test_clean_notes_have_no_hits():
    assert release.note_hits("Fixes the send.\nInstall it over 0.1.1.\n", ["secret"]) == []


def test_parses_aapt2_badging():
    line = ("package: name='io.github.nghorbani.ledbadge' versionCode='102' versionName='0.1.2' "
            "platformBuildVersionName='16'")
    assert release.parse_badging(line) == {"name": "io.github.nghorbani.ledbadge", "versionCode": "102",
                                           "versionName": "0.1.2"}


def test_parses_apksigner_certificates():
    out = ("Signer #1 certificate DN: CN=nghorbani\n"
           "Signer #1 certificate SHA-256 digest: " + "ab" * 32 + "\n"
           "Signer #1 certificate SHA-1 digest: " + "cd" * 20 + "\n")
    assert release.parse_certs(out) == [("CN=nghorbani", "ab" * 32)]


def test_apk_scan_finds_plain_and_utf16_text(tmp_path):
    apk = tmp_path / "app.apk"
    with zipfile.ZipFile(apk, "w") as z:
        z.writestr("res/a.txt", b"nothing here")
        z.writestr("res/b.arsc", "Secret Board".encode("utf-16-le"))
    assert [name for name, _ in release.apk_hits(apk, ["secret\\s+board"])] == ["res/b.arsc"]


def test_notes_path_is_resolved_against_the_callers_directory(tmp_path, monkeypatch):
    monkeypatch.chdir(tmp_path)
    assert release.parse_args(["--notes", "notes.md"]).notes == tmp_path / "notes.md"


def test_properties_are_read_the_way_java_reads_them():
    text = "\n".join([
        "# comment",
        "! also a comment",
        "",
        r"sdk.dir=C\:\\Android\\Sdk",
        "buildRoot = D:/builds/led-badge",
        r"spaced\ key: value",
        "long=first\\",
        "     second",
        r"unicode=caf\u00e9",
    ])
    assert release.parse_properties(text) == {
        "sdk.dir": "C:\\Android\\Sdk",
        "buildRoot": "D:/builds/led-badge",
        "spaced key": "value",
        "long": "firstsecond",
        "unicode": "caf" + chr(0xE9),
    }


def gh_result(code, out="", err=""):
    return subprocess.CompletedProcess(["gh"], code, out, err)


def test_release_lookup_reads_the_tag():
    assert release.release_lookup(gh_result(0, "v0.1.2\n")) == "v0.1.2"


def test_release_lookup_treats_not_found_as_no_release():
    assert release.release_lookup(gh_result(1, err="release not found\n")) is None


def test_release_lookup_stops_on_any_other_error():
    with pytest.raises(SystemExit, match="HTTP 502"):
        release.release_lookup(gh_result(1, err="HTTP 502: Bad Gateway\n"))


HEAD = "a" * 40
TAG = "c" * 40  # the annotated tag object


def plan(local=None, remote=None, released=False):
    return release.tag_plan("v0.1.3", local, remote, HEAD, released)


def test_tag_plan_creates_a_new_tag():
    assert plan() == "create"


def test_tag_plan_resumes_a_publication_that_failed_after_the_tag():
    assert plan(local=(TAG, HEAD)) == "push"
    assert plan(local=(TAG, HEAD), remote=TAG) == "publish"


def test_tag_plan_never_replaces_a_release():
    with pytest.raises(SystemExit, match="never replaced"):
        plan(local=(TAG, HEAD), remote=TAG, released=True)


def test_tag_plan_refuses_a_tag_on_another_commit():
    with pytest.raises(SystemExit, match="points at"):
        plan(local=(TAG, "b" * 40), remote=TAG)


def test_tag_plan_refuses_a_remote_tag_missing_locally():
    with pytest.raises(SystemExit, match="only on origin"):
        plan(remote=TAG)


def test_tag_plan_refuses_a_remote_tag_that_differs_from_the_local_one():
    with pytest.raises(SystemExit, match="differs"):
        plan(local=(TAG, HEAD), remote="d" * 40)


def git_repo(path):
    subprocess.run(["git", "init", "-q", str(path)], check=True)
    return path / ".git" / "info" / "private-patterns"


def test_read_patterns_skips_comments_and_blank_lines(tmp_path):
    patterns = git_repo(tmp_path)
    patterns.parent.mkdir(parents=True, exist_ok=True)
    patterns.write_text("# private names\n\nsecret\\s+board\n  # indented comment\nexample\\.org\n")
    assert release.read_patterns(tmp_path) == ["secret\\s+board", "example\\.org"]


def test_read_patterns_refuses_a_missing_file(tmp_path):
    git_repo(tmp_path)
    with pytest.raises(SystemExit, match="missing"):
        release.read_patterns(tmp_path)


def test_read_patterns_refuses_a_file_without_patterns(tmp_path):
    patterns = git_repo(tmp_path)
    patterns.parent.mkdir(parents=True, exist_ok=True)
    patterns.write_text("# only a comment\n\n")
    with pytest.raises(SystemExit, match="no patterns"):
        release.read_patterns(tmp_path)


def test_build_tools_come_from_android_home_without_sdk_dir(tmp_path, monkeypatch):
    for version in ("35.0.0", "37.0.0", "36.1.0"):
        (tmp_path / "build-tools" / version).mkdir(parents=True)
    monkeypatch.setattr(release, "local_properties", dict)
    monkeypatch.setenv("ANDROID_HOME", str(tmp_path))
    assert release.build_tools().name == "37.0.0"


def test_build_tools_explain_a_missing_sdk(monkeypatch):
    monkeypatch.setattr(release, "local_properties", dict)
    monkeypatch.delenv("ANDROID_HOME", raising=False)
    monkeypatch.delenv("ANDROID_SDK_ROOT", raising=False)
    with pytest.raises(SystemExit, match="sdk.dir"):
        release.build_tools()


def test_apk_scan_without_patterns_finds_nothing(tmp_path):
    apk = tmp_path / "app.apk"
    with zipfile.ZipFile(apk, "w") as z:
        z.writestr("res/a.txt", b"anything")
    assert release.apk_hits(apk, []) == []
