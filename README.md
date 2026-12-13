# Shipping on the Air

[![CI/CD](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/actions/workflows/ci-cd.yml)
[![codecov](https://codecov.io/gh/MarcoMoro10/SPE-Shipping-On-The-Air/graph/badge.svg)](https://codecov.io/gh/MarcoMoro10/SPE-Shipping-On-The-Air)
[![Release](https://img.shields.io/github/v/release/MarcoMoro10/SPE-Shipping-On-The-Air)](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/releases/latest)
[![License](https://img.shields.io/github/license/MarcoMoro10/SPE-Shipping-On-The-Air)](LICENSE)

Drone delivery system: senders register, request immediate or scheduled deliveries and track them in real time,
while admins monitor the fleet and the automatic scheduling. Drones are simulated inside the delivery-service.

The project started as the SAP (Software Platform and Architecture) assignment, whose history it keeps, and was
adapted for the SPE (Software Process Engineering) exam with a CI/CD process: Gradle build for both platforms,
automated tests at three levels, automatic releases and deployment on Docker Compose and Kubernetes.

## Architecture

Microservices designed with DDD and hexagonal architecture, communicating over REST and Apache Kafka. Two target
platforms: the JVM (Java 25, Vert.x 5) and CPython (Python 3.14, FastAPI).

| Service            | Platform | Responsibility                                                       | Ports                              |
|--------------------|----------|----------------------------------------------------------------------|------------------------------------|
| `api-gateway`      | Java     | Single client entrypoint, REST routing and WebSocket tracking        | 8080 (HTTP), 9401 (metrics)        |
| `account-service`  | Java     | Users context: registration, accounts and roles (sender/admin)       | 9000                               |
| `session-service`  | Python   | Login and user sessions                                              | 9001                               |
| `delivery-service` | Java     | Deliveries and Fleet contexts, drone simulation, Kafka request/reply | 9002, 9003 (admin), 9400 (metrics) |

Infrastructure: Kafka 8.4 (KRaft), Prometheus (9090). REST routes are versioned under `/api/v1`.

![Core system](doc/core_system_SPE.drawio.png)

## Repository layout

The code of each platform lives in its own modules; Gradle drives both.

```
account-service/       Java    Users context
delivery-service/      Java    Deliveries and Fleet contexts, drone simulation
api-gateway/           Java    edge router and WebSocket relay
commons/               Java    shared DDD and hexagonal building blocks
system-end-to-end/     Java    system tests (Cucumber, JUnit) on the Compose stack
session-service-py/    Python  login and sessions (Poetry; models generated from its OpenAPI spec)
buildSrc/              Gradle convention plugins (toolchain, locking, Checkstyle, PMD, JaCoCo, fat jar)
gradle/                version catalog and wrapper
config/                Checkstyle and PMD rules
kubernetes/            Kubernetes manifests
doc/                   requirements, domain and quality documents, diagrams, SAP reports
report/                LaTeX   SPE report, built by the pipeline
.github/workflows/     CI/CD pipeline
```

Each service keeps its API contract in `<service>/doc/`. The Node files in the root (`package.json`,
`commitlint.config.js`, `release.config.js`) only serve commit linting and releases.

## Getting started

Requirements: Docker Desktop (with Compose). To build from the sources also JDK 25; Python 3.13+ with Poetry 2
only to build and test the session-service outside Docker (`-x :session-service-py:check` skips it). On Windows use `.\gradlew.bat` instead of `./gradlew` and, in
Windows PowerShell, `curl.exe` instead of `curl`.

### Docker Compose

From the sources (`docker-compose.override.yml` adds the builds; the Java images copy the jars built by Gradle):

```bash
./gradlew shadowJar
docker compose up --build -d
curl http://localhost:8080/api/v1/health   # UP once Kafka is ready, about 30 s
```

A published release, with the images from GHCR (`-f` skips the override; `--pull always` replaces the images built
locally):

```bash
docker compose -f docker-compose.yml up -d --pull always
```

This runs the latest release. For another one set `VERSION` first: `VERSION=1.1.0 docker compose ...` in bash,
`$env:VERSION = '1.1.0'` in PowerShell (then `Remove-Item Env:VERSION`).

Prometheus is at <http://localhost:9090>. `docker compose down -v` stops the stack and deletes its data.

### Kubernetes (minikube)

Use one of the two blocks below. Stop the Compose stack first: the port-forward needs port 8080.

A published release: every GitHub release attaches `kubernetes.yaml`, with the images pinned to its version.

```bash
minikube start
kubectl apply -f https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/releases/latest/download/kubernetes.yaml
kubectl -n shipping-on-the-air wait --for=condition=Available deployment --all --timeout=10m
kubectl -n shipping-on-the-air port-forward svc/api-gateway 8080:8080
```

From the sources: the images built by Compose already have the names of the manifests, minikube only needs a copy.

```bash
./gradlew shadowJar
docker compose build
minikube start
minikube image load ghcr.io/marcomoro10/spe-shipping-on-the-air/account-service:latest
minikube image load ghcr.io/marcomoro10/spe-shipping-on-the-air/session-service:latest
minikube image load ghcr.io/marcomoro10/spe-shipping-on-the-air/delivery-service:latest
minikube image load ghcr.io/marcomoro10/spe-shipping-on-the-air/api-gateway:latest
kubectl apply -f kubernetes/
kubectl -n shipping-on-the-air wait --for=condition=Available deployment --all --timeout=10m
kubectl -n shipping-on-the-air port-forward svc/api-gateway 8080:8080
```

### Trying the API

Register with `POST /api/v1/accounts`, log in with `POST /api/v1/login` and use the returned `sessionId` in the
`/api/v1/user-sessions/{sessionId}/...` routes; the admin account `admin-1` / `Admin#123` is pre-loaded.
`track-delivery` returns a `webSocketUrl`: open it and send a first message to receive the drone positions.
The routes are described in the [gateway OpenAPI](api-gateway/doc/gateway-openapi.yaml).

## Build and tests

| Command                                       | What it does                                                         |
|-----------------------------------------------|----------------------------------------------------------------------|
| `./gradlew build`                             | compiles both platforms, runs unit and integration tests and the static analysis |
| `./gradlew test`                              | unit and component tests (JUnit, Cucumber, ArchUnit, pytest)         |
| `./gradlew integrationTest`                   | Kafka integration tests on Testcontainers (needs Docker)             |
| `./gradlew e2eTest`                           | system tests on the Compose stack, started and removed if not running |
| `./gradlew testCodeCoverageReport`            | aggregated JaCoCo report (unit and integration) for Codecov          |
| `./gradlew checkstyleMain pmdMain`            | Java static analysis only                                            |
| `./gradlew :session-service-py:check`         | ruff, mypy, import-linter and pytest with coverage                   |
| `./gradlew shadowJar`                         | fat jars in `*/build/libs/`, used by the Docker images               |

Unit and integration tests bind random ports and start their own Kafka on Testcontainers, so several builds can
run on the same machine. The e2e tests need a fresh stack: run `docker compose down -v` before them.

## Development process

- **Branching**: GitHub Flow. `main` is protected and always releasable; every change arrives through a short-lived
  branch and a pull request whose required checks must pass.
- **Commits**: [Conventional Commits](https://www.conventionalcommits.org/), checked by commitlint in CI and by a
  husky hook on the developer machine (`npm ci` installs it).
- **Merging**: rebase and merge only, so `main` has a linear history and every commit reaches the release tooling.
- **Versioning**: semantic-release computes the version from the commits (`feat` minor, `fix` patch, `!` major)
  and tags `vX.Y.Z`; Gradle reads it from the tags.
- **Dependencies**: locked (Gradle lockfiles, `poetry.lock`, `package-lock.json`) and updated by Renovate pull
  requests, merged automatically for minor and patch updates when the checks pass.

## CI/CD

One workflow, [`.github/workflows/ci-cd.yml`](.github/workflows/ci-cd.yml), on pull requests and on `main`:

| Job            | What it checks or produces                                                                    |
|----------------|-----------------------------------------------------------------------------------------------|
| `commitlint`   | commit messages of the pull request                                                           |
| `build`        | Java build, unit tests and static analysis on Linux, Windows and macOS                        |
| `python`       | session-service on Python 3.13 and 3.14 on the same three systems; generated models up to date |
| `integration`  | Kafka integration tests on Testcontainers                                                     |
| `e2e`          | system tests on the Compose stack                                                             |
| `coverage`     | aggregated coverage uploaded to Codecov                                                       |
| `deploy-smoke` | deploys the stack on minikube and checks its health                                           |
| `report`       | compiles the LaTeX report into a PDF                                                          |
| `release`      | on `main`: semantic-release creates the GitHub release with jars, API specs, `kubernetes.yaml` and the report |
| `images`       | after a release: pushes the four images to GHCR with the version and `latest` tags            |

Pull requests from forks run the same checks without access to secrets; only pushes to `main` release.

## Documentation

- Requirements: [functional, non-functional and process requirements with their definition of done](doc/requirements.md)
- API contracts: [api-gateway](api-gateway/doc/gateway-openapi.yaml), [account-service](account-service/doc/account-service-openapi.yaml),
  [session-service](session-service-py/doc/session-service-openapi.yaml) (OpenAPI),
  [delivery-service](delivery-service/doc/asyncapi.yaml) (AsyncAPI)
- Domain: [user stories](doc/user_stories.md), [user journeys](doc/user_journeys.md),
  [ubiquitous language](doc/ubiquitous_language.md)
- Quality: [quality attribute scenarios](doc/quality_attribute_scenarios.md),
  [service level objectives](doc/service_level_objectives.md)
- Diagrams: [account-service](doc/account-service-v2.drawio.png), [session-service](doc/session-service-py.drawio.png),
  [api-gateway](doc/api-gateway-v3.drawio.png), [delivery-service](doc/delivery-service-v3.drawio.png), [kubernetes](doc/kubernets_SPE.drawio.png)
- SPE report: [latest PDF](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/releases/latest/download/report.pdf), sources in [report/](report/report.tex)
- SAP reports: [assignment 1](doc/report-sap-1.pdf), [assignment 2](doc/report-sap-2.pdf), [assignment 3](doc/report-sap-3.pdf)

## License

[Apache-2.0](LICENSE)
