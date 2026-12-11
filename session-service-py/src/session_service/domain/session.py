import uuid
from dataclasses import dataclass, field
from datetime import UTC, datetime
from typing import Self


@dataclass(frozen=True)
class SessionId:
    value: str

    @classmethod
    def generate(cls) -> Self:
        return cls(str(uuid.uuid4()))


@dataclass(frozen=True)
class SessionCreated:
    session_id: SessionId
    account_id: str
    role: str
    occurred_on: datetime


@dataclass
class Session:
    id: SessionId
    account_id: str
    role: str
    created_at: datetime
    active: bool = True
    domain_events: list[SessionCreated] = field(default_factory=list)

    @classmethod
    def create(cls, account_id: str, role: str) -> Self:
        session = cls(SessionId.generate(), account_id, role, datetime.now(UTC))
        session.domain_events.append(
            SessionCreated(session.id, account_id, role, session.created_at)
        )
        return session

    def clear_domain_events(self) -> None:
        self.domain_events.clear()
