# Shipping on the Air

[![CI/CD](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/actions/workflows/ci-cd.yml/badge.svg?branch=main)](https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/actions/workflows/ci-cd.yml)
[![codecov](https://codecov.io/gh/MarcoMoro10/SPE-Shipping-On-The-Air/graph/badge.svg)](https://codecov.io/gh/MarcoMoro10/SPE-Shipping-On-The-Air)

Drone delivery system: senders register, request immediate or scheduled deliveries and track them in real time,
while admins monitor the fleet and the automatic scheduling. Drones are simulated inside the delivery-service.

The project started as the SAP (Software Platform and Architecture) assignment, whose history it keeps, and is being
adapted for the SPE (Software Process Engineering) exam with a CI/CD process.

## Architecture

Microservices in Java 25 + Vert.x 4.5 (session-service in Python 3.14 + FastAPI), designed with DDD and hexagonal
architecture, communicating over REST and Apache Kafka.

| Service            | Responsibility                                                         | Ports                                  |
|--------------------|------------------------------------------------------------------------|----------------------------------------|
| `api-gateway`      | Single client entrypoint, REST routing and WebSocket tracking          | 8080 (HTTP), 9401 (metrics)            |
| `account-service`  | Users context: registration, accounts and roles (sender/admin)         | 9000                                   |
| `session-service`  | Login and user sessions (Python)                                       | 9001                                   |
| `delivery-service` | Deliveries and Fleet contexts, drone simulation, Kafka request/reply   | 9002, 9003 (admin), 9400 (metrics)     |

Infrastructure: Kafka (KRaft), Prometheus (9090). REST routes are versioned under `/api/v1`.

![Core system](doc/core_system_v3.drawio.png)

## Getting started

Requirements: Docker Desktop (with Compose). From the sources also JDK 25: the images copy the jars built by Gradle.

From the sources (`docker-compose.override.yml` adds the builds; without `--build` Compose pulls the published `latest`):

```bash
./gradlew shadowJar
docker compose up --build
curl http://localhost:8080/api/v1/health
```

A published release, with the images from GHCR:

```bash
VERSION=1.0.3 docker compose -f docker-compose.yml up
```

Prometheus is at <http://localhost:9090>.

### Kubernetes (minikube)

A published release: every GitHub release attaches `kubernetes.yaml`, with the images pinned to its version.

```bash
minikube start
kubectl apply -f https://github.com/MarcoMoro10/SPE-Shipping-On-The-Air/releases/download/v1.0.3/kubernetes.yaml
kubectl -n shipping-on-the-air port-forward svc/api-gateway 8080:8080
```

From the sources: the images built by Compose already have the names of the manifests, minikube only needs a copy.

```bash
./gradlew shadowJar
docker compose build
minikube start
for service in account-service session-service delivery-service api-gateway; do
  minikube image load "ghcr.io/marcomoro10/spe-shipping-on-the-air/$service:latest"
done
kubectl apply -f kubernetes/
kubectl -n shipping-on-the-air port-forward svc/api-gateway 8080:8080
```

## Documentation

- API contracts: [api-gateway](api-gateway/doc/gateway-openapi.yaml), [account-service](account-service/doc/account-service-openapi.yaml),
  [session-service](session-service-py/doc/session-service-openapi.yaml) (OpenAPI),
  [delivery-service](delivery-service/doc/asyncapi.yaml) (AsyncAPI)
- Domain: [user stories](doc/user_stories.md), [user journeys](doc/user_journeys.md),
  [ubiquitous language](doc/ubiquitous_language.md)
- Quality: [quality attribute scenarios](doc/quality_attribute_scenarios.md),
  [service level objectives](doc/service_level_objectives.md)
- Diagrams: [account-service](doc/account-service-v2.drawio.png), [api-gateway](doc/api-gateway-v3.drawio.png),
  [delivery-service](doc/delivery-service-v3.drawio.png), [kubernetes](doc/kubernets.drawio.png)
- SAP report: [doc/report.pdf](doc/report.pdf)

## License

[Apache-2.0](LICENSE)
