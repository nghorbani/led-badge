"""The release rules that need no network: version, notes, APK checks."""

import zipfile

import pytest

import release


@pytest.mark.parametrize(("version", "code"), [("0.1.2", 102), ("1.2.3", 10203), ("0.10.0", 1000)])
def test_version_code(version, code):
    assert release.version_code(version) == code


@pytest.mark.parametrize("bad", ["0.1", "v0.1.2", "0.1.2-rc1", "0.1.100", "a.b.c"])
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
