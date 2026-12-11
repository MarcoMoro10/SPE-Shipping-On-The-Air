# Requirements

The requirements below come from the [user stories](user_stories.md), the
[quality attribute scenarios](quality_attribute_scenarios.md) and the
[service level objectives](service_level_objectives.md). Each one has its definition of done (DoD): the acceptance
criteria that must hold, and the automated tests that check them in CI.

Test levels, all run by the CI/CD pipeline:

- **unit / component**: `./gradlew test` (JUnit, Cucumber component tests, ArchUnit) and pytest for the session-service;
- **integration**: `./gradlew integrationTest`, Kafka on Testcontainers;
- **system**: `./gradlew e2eTest`, Cucumber and JUnit against the whole stack on Docker Compose.

## Definition of done for every requirement

A requirement is done when, besides its own criteria below:

1. the change reached `main` through a pull request whose required checks are green: `commitlint`, `build` on
   Linux, Windows and macOS, `python` on Python 3.13 and 3.14 on the same three systems, `integration`, `e2e`,
   `deploy-smoke` (the stack deployed on Kubernetes answers its health check);
2. Checkstyle, PMD, ruff, mypy and import-linter report no violations;
3. the project coverage on Codecov stays at 80% or more;
4. the OpenAPI/AsyncAPI specs describe any change to the public contract;
5. semantic-release published the version that contains it: jars, specs and `kubernetes.yaml` on GitHub Releases,
   images on GHCR.

## Functional requirements

| ID | Requirement | Acceptance criteria | Verified by |
|---|---|---|---|
| FR-1 | A new user registers and becomes a Sender | `POST /api/v1/accounts` answers 201 with `accountId` and role `SENDER`; a taken username answers 409; a missing username or password answers 400; registering opens no session | account component feature (*Successful registration*, *already used username*), `GatewayRegistrationIntegrationTest`, `AccountServiceImplTest`, e2e *Successful registration, login and immediate delivery creation* |
| FR-2 | A Sender logs in | `POST /api/v1/login` answers 200 with `sessionId`, role and the links `createDeliveryLink`, `trackDeliveryLink`; wrong password or unknown account answer 401; missing fields answer 400 | account component feature (*Successful login*, *wrong password*, *unknown account*), session-service `test_login_*`, e2e creation journey |
| FR-3 | The pre-loaded Admin logs in | `admin-1` logs in with role `ADMIN` and the links `fleetLink`, `schedulingLink`; seeding the admin twice creates no duplicate | account component feature (*Successful admin login*), `AdminSeederIdempotencyTest`, `test_admin_login_links_fleet_and_scheduling` |
| FR-4 | A Sender creates a delivery from a pickup to a destination | `create-delivery` answers 201 with `deliveryId`, status and links; an invalid address or a missing deadline answers 400; an invalid session answers 401 and an Admin session 403 | `DeliveryServiceImplTest`, `DeliveryServiceControllerIntegrationTest`, `DeliveryCommandAuthorizationIntegrationTest`, e2e creation journey |
| FR-5 | The package weight selects a drone able to carry it | the nearest available drone with enough capacity is assigned; if no drone can carry the package the request is rejected with 422 | `FleetModuleTest`, `DroneTest.canCarryRespectsPayloadCapacity`, `DeliveryServiceProxyIntegrationTest.createDeliveryMapsAValidationRejectionTo422` |
| FR-6 | Immediate or scheduled delivery | an immediate delivery is `IN_PROGRESS` with its drone; a scheduled one is `SCHEDULED` with a drone reserved for the slot; a slot in the past is rejected with 400, one beyond the 7-day horizon with 422 | `DeliveryServiceImplTest.createImmediateAssignsADroneAndGoesInProgress`, `.createScheduledReservesADroneAndGoesScheduled`, `.createScheduledInThePastIsBadRequest`, `.createScheduledBeyondTheSchedulingHorizonIsRejected`, `DeliveryAggregateTest`, e2e *Start tracking a scheduled delivery* |
| FR-7 | A maximum delivery time (deadline) | `deadlineMinutes` must be greater than 0 (400 otherwise); a delivery that cannot arrive within the deadline is rejected with 422 | `DeliveryValueObjectsTest.deadlineRejectsNonPositiveDuration`, `DeliveryServiceControllerIntegrationTest.aRejectedCreationCarriesItsErrorType`, `FleetModuleTest.rejectsADeliveryThatCannotArriveWithinTheDeadline` |
| FR-8 | Immediate acceptance or rejection | the creation answers synchronously: 201 when accepted, otherwise the reason and a status (400, 401, 403, 422) | `DeliveryServiceProxyIntegrationTest.createDeliveryMapsEachErrorTypeToAStatus`, `DeliveryServiceImplTest.createImmediateRejectedWhenNoDroneAvailable`, `APIGatewayControllerTest` |
| FR-9 | Real-time tracking | `track-delivery` answers with `trackingSessionId` and a `webSocketUrl` carrying the session; only the owner opens the stream (404 or WebSocket closed otherwise); the stream sends the drone position at each step and closes after `DELIVERED`; tracking can be stopped | e2e *Successful delivery tracking and stop*, `TrackingAuthorizationIntegrationTest`, `APIGatewayControllerTest.theRelayForwardsFramesUntilTrackingIsClosed`, `ScheduledDeliveryTrackingIntegrationTest`, `ArrivalTerminalFrameIntegrationTest`, `DeliveryServiceImplTest.trackingSomeoneElsesDeliveryIsHiddenAsNotFound` |
| FR-10 | Estimated time remaining | the delivery detail returns `estimatedTimeRemainingSeconds` and its `hh:mm:ss` form, updated from the drone position, 0 once delivered | `LiveEtrReadModelTest`, `DeliveryReplayTest.completedFlowIsRebuiltAsDeliveredWithZeroEtr`, `DeliveryServiceControllerIntegrationTest.theDetailOfADeliveryIsApprovedWithTheFormattedEstimate`, e2e tracking journey |
| FR-11 | A Sender cancels a delivery before it is in flight | a `SCHEDULED` or `ASSIGNED` delivery becomes `CANCELLED` (200) and its reservation is released; an in-flight delivery answers 409, someone else's 403, an unknown one 404 | `DeliveryServiceImplTest` (`cancel*`), `DeliveryAggregateTest.cannotCancelOnceInFlight`, `CancelDuringSchedulingIntegrationTest`, `DeliveryServiceProxyIntegrationTest.cancelDeliveryMapsEachErrorTypeToAStatus`, e2e *Successful delivery cancellation via the API gateway* |
| FR-12 | The Admin monitors position and status of every drone | the fleet view lists every drone with position, status and whether it carries a package; a Sender gets 403, a request without identity 401 | `FleetMonitoringAuthorizationTest`, `APIGatewayControllerTest.theFleetIsShownOnlyToAnAdmin`, e2e *Direct access to the delivery-service enforces authorization* |
| FR-13 | The Admin views the deliveries scheduled for each drone | the scheduling view lists the scheduled deliveries with drone, slot and status, optionally filtered by `droneId` | `FleetMonitoringAuthorizationTest.anAdminSeesTheScheduledDeliveriesOfADrone`, `DeliveryServiceProxyIntegrationTest.viewSchedulingForwardsTheDroneFilterOnlyWhenGiven` |
| FR-14 | Scheduling is automatic | a scheduled delivery reserves a drone for its slot, the timer starts it when the slot is due, reservations are spread across drones, an out-of-service drone is never reserved | `SchedulerVerticleIntegrationTest`, `DeliveryServiceImplTest.assignDueScheduledDeliveriesStartsThemWhenSlotIsReached`, `ReservationLifecycleTest`, `DroneTest` |

FR-12 covers the two Admin monitoring stories (position, and status with the carried package).

## Non-functional requirements

| ID | Quality | Requirement | Acceptance criteria | Verified by |
|---|---|---|---|---|
| NFR-1 | Availability | SLO-1: more than 99% successful requests | the gateway counts domain requests and successful ones (status < 400, probes excluded); on a batch of 300 requests all succeed and the measured ratio is above 99% | e2e `AvailabilityTest`, `PrometheusGatewayMetricsTest`; PromQL in the SLO document |
| NFR-2 | Performance | SLO-2: more than 40 requests per second | after 500 warm-up requests, a batch of 2000 completes and the measured throughput is above 40 req/s | e2e `PerformanceTest` |
| NFR-3 | Resilience | Partial failures of the account-service do not propagate | when more than 50% of the calls fail the circuit opens and calls fail fast; it closes again once the service answers | `CircuitBreakerTest` (gateway), `AccountServiceCircuitBreakerTest`, e2e `CircuitBreakerTest` |
| NFR-4 | Security | Credentials and deliveries are protected | passwords are stored as hashes; the delivery-service verifies the session itself, not only the gateway; a Sender sees, tracks and cancels only their own deliveries; the tracking WebSocket opens only for the owner | `AccountDomainTest.passwordHashesAndMatches`, `RequestAuthorizerTest`, `DeliveryServiceImplTest` (ownership), `TrackingAuthorizationIntegrationTest`, e2e *Direct access to the delivery-service enforces authorization* |
| NFR-5 | Modularity | Bounded contexts keep clear boundaries | domain and application do not depend on infrastructure; ports live in domain or application, adapters in infrastructure; Python layers follow the same rule | `ArchitectureTests` (ArchUnit) in every Java service, import-linter `layers` contract in the session-service |
| NFR-6 | Interoperability | The system is usable from any client, e.g. a browser | the public API is HTTP/JSON plus WebSocket, versioned under `/api/v1` and described by OpenAPI/AsyncAPI; the Python models are generated from the spec | system tests use only HTTP and WebSocket clients; the `python` job fails if the generated models differ from the spec. The project has no web UI |
| NFR-7 | Latency | Tracking reflects the drone movement | positions are pushed (Kafka → gateway → WebSocket) at every simulation step, not polled | `ScheduledDeliveryTrackingIntegrationTest` (several `IN_PROGRESS` frames before `DELIVERED`), e2e tracking journey; the latency itself is not measured |
| NFR-8 | Durability | Deliveries survive a restart | deliveries are event-sourced; on restart an in-progress delivery starts again on a free drone and a scheduled one is cancelled with its reservation released | `DeliveryReplayTest`, `EventSourcedDeliveryRepositoryTest`, `DeliveryRecoveryServiceTest` |
| NFR-9 | Observability | Health and metrics are exposed | liveness and readiness endpoints (readiness is 503 when a dependency is down); Prometheus metrics on 9400 and 9401 | `GatewayHealthIntegrationTest`, `PrometheusDeliveryMetricsTest`, `PrometheusGatewayMetricsTest`, `deploy-smoke` health check |

The quality story on in-process domain events staying responsive as the number of active drones grows is not
taken as a requirement: there is no load test on the number of drones, so it is a known limitation.

## Process requirements

| ID | Requirement | Acceptance criteria | Verified by |
|---|---|---|---|
| PR-1 | Every change is reviewed by the pipeline | `main` accepts only pull requests with linear history and the required checks green | GitHub ruleset on `main` |
| PR-2 | Commits follow Conventional Commits | every commit of a pull request passes commitlint | `commitlint` job, husky hook on the developer machine |
| PR-3 | The build is portable | the Java build and tests pass on Linux, Windows and macOS; the session-service on Python 3.13 and 3.14 | `build` and `python` matrices |
| PR-4 | The system is deployable with one command | the stack runs on Docker Compose from the sources or from published images, and on Kubernetes | `e2e` job (Compose), `deploy-smoke` job (minikube) |
| PR-5 | Releases are automatic and versioned | the version is computed from the commits (SemVer); each release attaches jars, API specs and `kubernetes.yaml` and publishes the images on GHCR | `release` and `images` jobs |
| PR-6 | Dependencies stay up to date and reproducible | versions are locked (Gradle lockfiles, `poetry.lock`, `package-lock.json`) and updated by Renovate pull requests that pass the same checks | Renovate, `build` job |
