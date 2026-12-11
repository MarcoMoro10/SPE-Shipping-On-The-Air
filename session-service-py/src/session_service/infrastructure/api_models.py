from pydantic import BaseModel


class Health(BaseModel):
    status: str


class LoginRequest(BaseModel):
    username: str
    password: str


class LoginResponse(BaseModel):
    sessionId: str
    accountId: str
    role: str
    links: dict[str, str]


class Identity(BaseModel):
    accountId: str
    role: str
