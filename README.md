# Lab Booking API

![CI](https://github.com/Kauan-V-Marques/reserva-labs-spring/actions/workflows/ci.yml/badge.svg)
![Java](https://img.shields.io/badge/Java-25-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-6DB33F?logo=springboot&logoColor=white)
![PostgreSQL](https://img.shields.io/badge/PostgreSQL-18-4169E1?logo=postgresql&logoColor=white)

REST API to **book university labs** (electronics, robotics, computer labs...). It shows the free time slots of each day, prevents overlapping bookings and applies the usage rules of every lab.

The interesting part is **concurrency**: two people trying to book the same lab at the same time can never both succeed, and that guarantee holds both in the application and in the database.

## Contents

- [Business rules](#business-rules)
- [Architecture](#architecture)
- [Data model](#data-model)
- [Endpoints](#endpoints)
- [Error responses](#error-responses)
- [How to run](#how-to-run)
- [Tests and CI](#tests-and-ci)
- [Project structure](#project-structure)

## Business rules

- Times in **15-minute slots**, lasting between **30 minutes and 4 hours**, starting and ending on the same day
- Only within the lab's **opening hours**
- No bookings in the past, nor more than **60 days ahead**
- The number of attendees can't exceed the lab's **capacity**; inactive labs don't accept bookings
- **Two confirmed bookings never overlap.** Starting exactly when another one ends is allowed
- Only **the person who made the booking** can cancel or reschedule it, and only before it starts. The old slot becomes free again
- **Weekly series:** the same slot every week for up to 8 weeks, created **all or nothing**: if any date breaks a rule (422) or collides with another booking (409), nothing is saved and the response lists the problem dates. The whole series can be cancelled at once

### Overlap protection in two layers

1. **In the application:** the lab row is locked with `SELECT ... FOR UPDATE` (pessimistic lock) before the overlap check, so simultaneous requests for the same lab wait for their turn instead of passing the check together.
2. **In PostgreSQL:** an *exclusion constraint* on `tsrange` rejects any overlap, even if someone writes straight to the database:

```sql
ALTER TABLE reservations
    ADD CONSTRAINT ex_reservations_no_overlap
    EXCLUDE USING gist (laboratory_id WITH =, tsrange(starts_at, ends_at) WITH &&)
    WHERE (status = 'CONFIRMED');
```

If the constraint ever fires, the API answers `409 Conflict` instead of a 500.

### Booking flow

```mermaid
sequenceDiagram
    autonumber
    actor U as User
    participant C as ReservationController
    participant S as ReservationService
    participant DB as PostgreSQL

    U->>C: POST /api/reservations
    C->>C: Bean Validation (400 if invalid)
    C->>S: create(request)
    S->>DB: SELECT laboratory ... FOR UPDATE
    alt lab does not exist
        S-->>U: 404 Not Found
    end
    S->>S: ReservationRules.validate (hours, duration, capacity, booking window)
    alt rule violated
        S-->>U: 422 Business rule violated
    end
    S->>DB: any confirmed overlapping booking?
    alt yes
        S-->>U: 409 Conflict
    end
    S->>DB: INSERT reservation (exclusion constraint checks again)
    DB-->>S: ok
    S-->>U: 201 Created + Location header
```

## Architecture

Packages are organized by feature, and the business rules that don't need a database are plain static functions, easy to unit test.

```mermaid
flowchart LR
    client([HTTP client]) --> LC[LaboratoryController]
    client --> RC[ReservationController]
    LC --> RS[ReservationService]
    RC --> RS
    RS --> RR[ReservationRules<br/>pure validation]
    RS --> AC[AvailabilityCalculator<br/>pure free-slot math]
    RS --> RRepo[(ReservationRepository<br/>JPA + Specifications)]
    LC --> LRepo[(LaboratoryRepository<br/>pessimistic lock)]
    RS --> LRepo
    RRepo --> PG[(PostgreSQL 18<br/>Flyway migrations)]
    LRepo --> PG
    EH[ApiExceptionHandler<br/>RFC 9457] -.-> client
```

| Layer | Technology |
|---|---|
| Language | Java 25 (records, text blocks) |
| Framework | Spring Boot 4.1 (Web MVC, Data JPA, Validation, Actuator) |
| Database | PostgreSQL 18, schema versioned with Flyway (`ddl-auto=validate`) |
| Tests | JUnit 5, AssertJ, MockMvc; H2 (PostgreSQL mode) locally, real PostgreSQL in CI |
| Infra | Docker multi-stage build (non-root user), Docker Compose, GitHub Actions, Dependabot |

Other implementation details:
- "Now" comes from an injected `Clock` in the campus time zone (`app.time-zone`), so tests are deterministic
- The booking search uses Spring Data **Specifications** for the optional filters, a whitelist for sorting and an entity graph so each page loads its labs in the same query
- Occupancy math (clipping to opening hours, spreading minutes over clock hours, percentages) lives in a pure `OccupancyCalculator`
- `db/migration/common` holds portable scripts and `db/migration/{vendor}` the PostgreSQL-only ones (the exclusion constraint), so the same migrations run on H2 and PostgreSQL
- `spring.jpa.open-in-view=false`: all database access happens inside service transactions

## Data model

```mermaid
erDiagram
    laboratories ||--o{ reservations : "is booked by"

    laboratories {
        bigint id PK
        varchar code UK "e.g. ELE-01"
        varchar name
        varchar building
        int capacity "CHECK > 0"
        time opens_at
        time closes_at "CHECK > opens_at"
        boolean active
    }
    reservations {
        bigint id PK
        bigint laboratory_id FK
        varchar requester_name
        varchar requester_email "stored lowercase, indexed"
        varchar purpose
        int attendees "CHECK > 0"
        timestamp starts_at
        timestamp ends_at "CHECK > starts_at"
        varchar status "CONFIRMED or CANCELLED"
        timestamp created_at
        timestamp cancelled_at
        uuid series_id "weekly series, indexed"
    }
```

Five sample labs are created by the `V2__sample_laboratories.sql` migration.

## Endpoints

| Method | Route | Description |
|---|---|---|
| GET | `/api/labs?building=&minCapacity=&includeInactive=` | Labs (active only by default) |
| GET | `/api/labs/{id}` | Lab details |
| POST / PUT | `/api/labs`, `/api/labs/{id}` | Create / update a lab |
| GET | `/api/labs/{id}/availability?date=2026-11-20` | Booked and free slots of the day |
| GET | `/api/labs/available?startsAt=&endsAt=&attendees=` | Labs free in a period that fit the group, smallest first |
| POST | `/api/reservations` | Make a booking |
| GET | `/api/reservations?laboratoryId=&date=&from=&to=&email=&status=&page=&size=&sort=` | Paginated search with optional filters |
| GET | `/api/reservations/{id}` | Booking details |
| PUT | `/api/reservations/{id}/period` | Reschedule (same rules and lock as a new booking) |
| POST | `/api/reservations/{id}/cancel` | Cancel (send the requester's e-mail) |
| POST | `/api/reservations/series` | Weekly series (all or nothing) |
| GET | `/api/reservations/series/{seriesId}` | Bookings of a series |
| POST | `/api/reservations/series/{seriesId}/cancel` | Cancel the remaining bookings of a series |
| GET | `/api/reports/occupancy?from=&to=&laboratoryId=` | Occupancy per lab, hour of day and weekday |
| GET | `/actuator/health` | Health check |

Making a booking:

```http
POST /api/reservations
Content-Type: application/json

{
  "laboratoryId": 2,
  "requesterName": "Kauan Marques",
  "requesterEmail": "kauan@example.com",
  "purpose": "Sumo robot tests",
  "attendees": 6,
  "startsAt": "2026-11-20T14:00",
  "endsAt": "2026-11-20T16:00"
}
```

Availability of a day:

```json
{
  "laboratory": { "id": 2, "code": "ROB-01", "name": "Laboratorio de Robotica" },
  "date": "2026-11-20",
  "opensAt": "08:00:00",
  "closesAt": "22:00:00",
  "acceptingReservations": true,
  "reserved": [ { "start": "14:00:00", "end": "16:00:00", "minutes": 120 } ],
  "free": [
    { "start": "08:00:00", "end": "14:00:00", "minutes": 360 },
    { "start": "16:00:00", "end": "22:00:00", "minutes": 360 }
  ]
}
```

The search is paginated (`page` starts at 0, `size` up to 100) and sortable by `startsAt`, `createdAt`, `laboratory` or `requesterName`, optionally followed by `,asc` or `,desc`:

```json
{ "content": [ { "id": 7, "startsAt": "2026-11-20T14:00:00", "...": "..." } ], "page": 0, "size": 20, "totalElements": 1, "totalPages": 1 }
```

Only slots that can still be booked are listed: gaps shorter than the 30-minute minimum, times that already passed (for today), past days, days beyond the 60-day booking window and inactive labs (`acceptingReservations: false`) return no free slots. More ready-to-run requests for VS Code (REST Client) or IntelliJ are in [`exemplos.http`](exemplos.http).

### Weekly series

```http
POST /api/reservations/series
Content-Type: application/json

{
  "laboratoryId": 1, "requesterName": "Prof. Silva", "requesterEmail": "silva@example.com",
  "purpose": "Digital electronics class", "attendees": 20,
  "startsAt": "2026-11-17T19:00", "endsAt": "2026-11-17T22:00", "weeks": 6
}
```

If one of the dates is already taken, nothing is created:

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "Laboratory ELE-01 is already booked on some dates of the series.",
  "conflictingDates": ["2026-12-01"]
}
```

### Occupancy report

`GET /api/reports/occupancy?from=2026-11-16&to=2026-11-22` returns, for each lab, the open and booked minutes, the occupancy and cancellation rates and the average group size, plus the booked minutes by hour of day and by weekday (ready for a heatmap in a BI tool). Periods can have up to 92 days.

```json
{
  "from": "2026-11-16", "to": "2026-11-22", "days": 7,
  "openMinutes": 30450, "bookedMinutes": 780, "occupancyPercent": 2.56,
  "laboratories": [
    { "laboratory": { "id": 2, "code": "ROB-01", "name": "Laboratorio de Robotica" },
      "openMinutes": 5880, "bookedMinutes": 600, "occupancyPercent": 10.20,
      "confirmedReservations": 4, "cancelledReservations": 1, "cancellationRatePercent": 20.00, "averageAttendees": 7.5 }
  ],
  "byHour": [ { "hour": 14, "bookedMinutes": 240 }, { "hour": 15, "bookedMinutes": 240 } ],
  "byWeekday": [ { "dayOfWeek": "TUESDAY", "bookedMinutes": 480 } ]
}
```

## Error responses

Errors follow **Problem Details (RFC 9457)**:

| Status | When |
|---|---|
| 400 | Invalid fields (listed one by one in the `errors` property), malformed JSON, bad query parameters, unsupported sort or page size |
| 403 | Someone other than the requester tries to cancel |
| 404 | Lab or booking not found |
| 409 | Time slot already booked (for a series, the dates are in `conflictingDates`), or duplicated lab code |
| 422 | A business rule was violated (hours, duration, capacity, booking window...); for a series, `occurrences` maps each failing date to its reason |

```json
{
  "type": "about:blank",
  "title": "Business rule violated",
  "status": 422,
  "detail": "Laboratory ROB-01 is open from 08:00 to 22:00.",
  "instance": "/api/reservations"
}
```

## How to run

**Everything with Docker** (API + PostgreSQL):

```bash
docker compose up --build
```

The API starts at http://localhost:8080 with 5 sample labs.

**With Maven** (using the PostgreSQL from Compose):

```bash
docker compose up -d db
./mvnw spring-boot:run
```

Configuration is overridable with the usual Spring environment variables (`SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`) and `APP_TIMEZONE` (the `app.time-zone` property).

## Tests and CI

```bash
./mvnw verify
```

69 test cases:
- **Unit tests** for the booking rules (every invalid period is a parameterized case), the free-slot calculation (gaps, back-to-back and overlapping bookings, bookings outside opening hours), the occupancy math and the paging/sorting whitelist
- **End-to-end integration tests** with MockMvc (HTTP → service → JPA → database): creation, conflicts and back-to-back bookings, 422 rules, 400 validation, cancellation permission, availability, paginated search, rescheduling, all-or-nothing weekly series, free-lab search, lab filters and the occupancy report

Locally the tests use H2 in PostgreSQL mode. On GitHub Actions the same classes run against a **real PostgreSQL 18** service container, including the exclusion constraint; the Surefire reports are uploaded as a build artifact, and a second job builds the Docker image. Dependabot keeps Maven dependencies, GitHub Actions and the Docker base images up to date.

## Project structure

```text
src/main/java/br/dev/kauan/reservalabs
├── common/        Clock configuration, business exceptions, Problem Details handler
├── lab/           Laboratory entity, repository (pessimistic lock, free-lab query), DTOs and controller
├── reservation/   Reservation entity, rules, availability calculator, service, repository, controller
└── report/        Occupancy report (pure calculator, service, controller)
src/main/resources
├── application.properties
└── db/migration/
    ├── common/       V1 tables, V2 sample labs, V4 weekly series and report indexes
    └── postgresql/   V3 exclusion constraint (PostgreSQL only)
src/test/java/...  Unit tests (rules, availability, occupancy, paging) and MockMvc integration tests
```

## License

[MIT](LICENSE)
