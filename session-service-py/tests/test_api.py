from collections.abc import Iterator
from typing import Any

import httpx
import pytest
import respx
from fastapi.testclient import TestClient

from session_service.application.service import SessionService
from session_service.infrastructure.account_proxy import AccountServiceProxy
from session_service.infrastructure.api import create_app
from session_service.infrastructure.repository import InMemorySessionRepository

ACCOUNT_URL = "http://account-service:9000"
LOGIN = "/api/v1/accounts/login"


@pytest.fixture
def account_service() -> Iterator[respx.MockRouter]:
    with respx.mock(base_url=ACCOUNT_URL, assert_all_called=False) as mock:
        mock.post(LOGIN, json={"username": "marco", "password": "Secret#123"}).respond(
            200, json={"accountId": "acc-1", "role": "SENDER"}
        )
        mock.post(LOGIN, json={"username": "ada", "password": "Secret#123"}).respond(
            200, json={"accountId": "acc-admin", "role": "ADMIN"}
        )
        mock.post(LOGIN).respond(401, json={"error": "Invalid credentials"})
        yield mock


@pytest.fixture
def client(account_service: respx.MockRouter) -> TestClient:
    accounts = AccountServiceProxy(httpx.Client(base_url=ACCOUNT_URL))
    return TestClient(create_app(SessionService(accounts, InMemorySessionRepository())))


def test_health_reports_up(client: TestClient) -> None:
    response = client.get("/api/v1/health")

    assert response.status_code == 200
    assert response.json() == {"status": "UP"}


def test_login_then_introspection_resolves_the_identity(client: TestClient) -> None:
    login = client.post("/api/v1/login", json={"username": "marco", "password": "Secret#123"})

    assert login.status_code == 200
    session_id = login.json()["sessionId"]
    base = f"/api/v1/user-sessions/{session_id}"
    assert login.json() == {
        "sessionId": session_id,
        "accountId": "acc-1",
        "role": "SENDER",
        "links": {
            "createDeliveryLink": f"{base}/create-delivery",
            "trackDeliveryLink": f"{base}/track-delivery",
        },
    }

    introspection = client.get(base)

    assert introspection.status_code == 200
    assert introspection.json() == {"accountId": "acc-1", "role": "SENDER"}


def test_admin_login_links_fleet_and_scheduling(client: TestClient) -> None:
    login = client.post("/api/v1/login", json={"username": "ada", "password": "Secret#123"})

    assert login.status_code == 200
    assert sorted(login.json()["links"]) == ["fleetLink", "schedulingLink"]


def test_login_with_invalid_credentials_is_unauthorized(client: TestClient) -> None:
    response = client.post("/api/v1/login", json={"username": "marco", "password": "wrong"})

    assert response.status_code == 401
    assert response.json() == {"error": "Invalid credentials"}


def test_login_is_unauthorized_when_the_account_service_is_unreachable(
    client: TestClient, account_service: respx.MockRouter
) -> None:
    account_service.routes.clear()
    account_service.post(LOGIN).mock(side_effect=httpx.ConnectError("refused"))

    response = client.post("/api/v1/login", json={"username": "marco", "password": "Secret#123"})

    assert response.status_code == 401


@pytest.mark.parametrize(
    "request_body",
    [
        pytest.param({"json": {"username": "marco"}}, id="missing password"),
        pytest.param({"json": {"username": " ", "password": "x"}}, id="blank username"),
        pytest.param(
            {"content": "{nope", "headers": {"Content-Type": "application/json"}}, id="bad json"
        ),
        pytest.param({}, id="no body"),
    ],
)
def test_login_without_username_or_password_is_a_bad_request(
    client: TestClient, request_body: dict[str, Any]
) -> None:
    response = client.post("/api/v1/login", **request_body)

    assert response.status_code == 400
    assert response.json() == {"error": "Missing username or password"}


def test_introspection_of_an_unknown_session_is_unauthorized(client: TestClient) -> None:
    response = client.get("/api/v1/user-sessions/does-not-exist")

    assert response.status_code == 401
    assert response.json() == {"error": "Invalid or expired session"}
