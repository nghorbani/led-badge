from datetime import datetime
from pathlib import Path

import pytest

TOOLS = Path(__file__).resolve().parent.parent
REPO = TOOLS.parent
GOLDEN = REPO / "fixtures" / "golden"


def golden_bytes(name):
    return (GOLDEN / name / "badge.bin").read_bytes()


def golden_date(name):
    """The date the golden buffer was built with (header bytes 38..43)."""
    y, mo, d, h, mi, s = golden_bytes(name)[38:44]
    return datetime(2000 + y, mo, d, h, mi, s)


@pytest.fixture(params=["A", "B"])
def set_name(request):
    return request.param
