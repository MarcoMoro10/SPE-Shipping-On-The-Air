import pytest

from session_service.application.ports import Account
from session_service.application.service import InvalidCredentialsError, SessionService
from session_service.domain.session import Session, SessionCreated, SessionId
from session_service.infrastructure.repository import InMemorySessionRepository


class FakeAccountService:
    """Resolves only the configured credentials, like the account-service login."""

    def __init__(self, username: str, password: str, account: Account) -> None:
        self._credentials = (username, password)
        self._account = account

    def login(self, username: str, password: str) -> Account | None:
        return self._account if (username, password) == self._credentials else None


@pytest.fixture
def repository() -> InMemorySessionRepository:
    return InMemorySessionRepository()


def service_with(
    repository: InMemorySessionRepository, username: str, account: Account
) -> SessionService:
    return SessionService(FakeAccountService(username, "Secret#123", account), repository)


def test_login_coins_an_active_session_for_valid_credentials(
    repository: InMemorySessionRepository,
) -> None:
    service = service_with(repository, "marco", Account("acc-1", "SENDER"))

    session = service.login("marco", "Secret#123")

    assert session.account_id == "acc-1"
    assert session.role == "SENDER"
    assert session.active
    assert repository.find_by_id(session.id) is session
    assert session.domain_events == []


def test_a_new_session_registers_a_session_created_event() -> None:
    session = Session.create("acc-1", "SENDER")

    assert session.domain_events == [
        SessionCreated(session.id, "acc-1", "SENDER", session.created_at)
    ]


def test_login_rejects_invalid_credentials(repository: InMemorySessionRepository) -> None:
    service = service_with(repository, "marco", Account("acc-1", "SENDER"))

    with pytest.raises(InvalidCredentialsError):
        service.login("marco", "wrong")


def test_introspection_resolves_a_stored_active_session(
    repository: InMemorySessionRepository,
) -> None:
    service = service_with(repository, "ada", Account("acc-admin", "ADMIN"))
    session = service.login("ada", "Secret#123")

    assert service.get_session(session.id) is session


def test_introspection_of_an_unknown_session_is_empty(
    repository: InMemorySessionRepository,
) -> None:
    service = service_with(repository, "ada", Account("acc-admin", "ADMIN"))

    assert service.get_session(SessionId("does-not-exist")) is None
