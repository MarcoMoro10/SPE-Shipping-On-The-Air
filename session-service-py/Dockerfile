FROM python:3.14-slim AS build
RUN pip install --no-cache-dir "poetry>=2,<3"
WORKDIR /project
COPY session-service-py/pyproject.toml session-service-py/poetry.lock session-service-py/poetry.toml ./
RUN poetry install --only main --no-root --no-interaction

FROM python:3.14-slim
RUN useradd --system app
WORKDIR /project
COPY --from=build /project/.venv .venv
COPY session-service-py/src src
ENV PATH="/project/.venv/bin:$PATH" PYTHONPATH="/project/src"
USER app
EXPOSE 9001
CMD ["python", "-m", "session_service"]
