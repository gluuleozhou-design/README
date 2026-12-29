import sys
from pathlib import Path

import pytest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from cryo.vanilla import VERSIONS, Vanilla  # noqa: E402


@pytest.fixture(scope="session", params=list(VERSIONS))
def v(request):
    return Vanilla(request.param)
