import os

import httpx
import uvicorn

from session_service.application.service import SessionService
from session_service.infrastructure.account_proxy import AccountServiceProxy
from session_service.infrastructure.api import create_app
from session_service.infrastructure.repository import InMemorySessionRepository


def main() -> None:
    account_host = os.getenv("ACCOUNT_HOST") or "localhost"
    account_port = os.getenv("ACCOUNT_PORT") or "9000"
    accounts = AccountServiceProxy(httpx.Client(base_url=f"http://{account_host}:{account_port}"))
    service = SessionService(accounts, InMemorySessionRepository())
    uvicorn.run(create_app(service), host="0.0.0.0", port=int(os.getenv("SESSION_PORT") or "9001"))


if __name__ == "__main__":
    main()
