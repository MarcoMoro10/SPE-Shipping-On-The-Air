from session_service.domain.session import Session, SessionId


class InMemorySessionRepository:
    def __init__(self) -> None:
        self._store: dict[SessionId, Session] = {}

    def save(self, session: Session) -> None:
        self._store[session.id] = session

    def find_by_id(self, session_id: SessionId) -> Session | None:
        return self._store.get(session_id)
