from dataclasses import dataclass
from typing import Protocol

from session_service.domain.session import Session, SessionId


@dataclass(frozen=True)
class Account:
    account_id: str
    role: str


class AccountService(Protocol):
    def login(self, username: str, password: str) -> Account | None: ...


class SessionRepository(Protocol):
    def save(self, session: Session) -> None: ...

    def find_by_id(self, session_id: SessionId) -> Session | None: ...
