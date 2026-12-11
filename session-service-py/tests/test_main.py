from typing import Any

import pytest
import uvicorn

from session_service.__main__ import main


def test_main_serves_on_the_port_from_the_environment(monkeypatch: pytest.MonkeyPatch) -> None:
    served: dict[str, Any] = {}
    monkeypatch.setattr(uvicorn, "run", lambda _app, **kwargs: served.update(kwargs))
    monkeypatch.setenv("SESSION_PORT", "9101")

    main()

    assert served == {"host": "0.0.0.0", "port": 9101}
