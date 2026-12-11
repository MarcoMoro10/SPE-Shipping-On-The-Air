import httpx

from session_service.application.ports import Account


class AccountServiceProxy:
    def __init__(self, client: httpx.Client) -> None:
        self._client = client

    def login(self, username: str, password: str) -> Account | None:
        try:
            response = self._client.post(
                "/api/v1/accounts/login", json={"username": username, "password": password}
            )
        except httpx.HTTPError:
            return None
        if response.status_code != httpx.codes.OK:
            return None
        body = response.json()
        return Account(body["accountId"], body["role"])
