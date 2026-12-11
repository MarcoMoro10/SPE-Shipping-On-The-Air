from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from starlette.exceptions import HTTPException as StarletteHTTPException

from session_service.application.service import InvalidCredentialsError, SessionService
from session_service.domain.session import Session, SessionId
from session_service.infrastructure.api_models import Health, Identity, LoginRequest, LoginResponse

MISSING_CREDENTIALS = "Missing username or password"


def create_app(service: SessionService) -> FastAPI:
    app = FastAPI(title="Session Service API")

    @app.exception_handler(StarletteHTTPException)
    async def http_error(_: Request, exc: StarletteHTTPException) -> JSONResponse:
        return JSONResponse({"error": exc.detail}, status_code=exc.status_code)

    @app.exception_handler(RequestValidationError)
    async def invalid_request(_: Request, __: RequestValidationError) -> JSONResponse:
        return JSONResponse({"error": MISSING_CREDENTIALS}, status_code=400)

    @app.get("/api/v1/health")
    def health() -> Health:
        return Health(status="UP")

    @app.post("/api/v1/login")
    def login(credentials: LoginRequest) -> LoginResponse:
        if not credentials.username.strip() or not credentials.password.strip():
            raise HTTPException(400, MISSING_CREDENTIALS)
        try:
            session = service.login(credentials.username, credentials.password)
        except InvalidCredentialsError as e:
            raise HTTPException(401, str(e)) from None
        return LoginResponse(
            sessionId=session.id.value,
            accountId=session.account_id,
            role=session.role,
            links=_links(session),
        )

    @app.get("/api/v1/user-sessions/{session_id}")
    def introspect(session_id: str) -> Identity:
        session = service.get_session(SessionId(session_id))
        if session is None:
            raise HTTPException(401, "Invalid or expired session")
        return Identity(accountId=session.account_id, role=session.role)

    return app


def _links(session: Session) -> dict[str, str]:
    base = f"/api/v1/user-sessions/{session.id.value}"
    match session.role:
        case "SENDER":
            return {
                "createDeliveryLink": f"{base}/create-delivery",
                "trackDeliveryLink": f"{base}/track-delivery",
            }
        case "ADMIN":
            return {"fleetLink": f"{base}/admin/fleet", "schedulingLink": f"{base}/admin/scheduling"}
        case _:
            return {}
