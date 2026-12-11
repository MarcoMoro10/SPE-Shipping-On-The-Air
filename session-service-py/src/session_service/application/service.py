from session_service.application.ports import AccountService, SessionRepository
from session_service.domain.session import Session, SessionId


class InvalidCredentialsError(Exception):
    pass


class SessionService:
    def __init__(self, accounts: AccountService, sessions: SessionRepository) -> None:
        self._accounts = accounts
        self._sessions = sessions

    def login(self, username: str, password: str) -> Session:
        account = self._accounts.login(username, password)
        if account is None:
            raise InvalidCredentialsError("Invalid credentials")
        session = Session.create(account.account_id, account.role)
        self._sessions.save(session)
        session.clear_domain_events()
        return session

    def get_session(self, session_id: SessionId) -> Session | None:
        session = self._sessions.find_by_id(session_id)
        return session if session is not None and session.active else None
