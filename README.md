# Car Dealership Recommendation System

A Java-based car recommendation engine that ranks vehicles against user preferences using weighted scoring. Built in four phases: recommendation engine, SQL database, JDBC integration, and REST API.

## Requirements

- Java 17+
- Maven 3.8+
- PostgreSQL 16+ (for JDBC mode)

## Quick Start

### Run tests

```bash
mvn test
```

The database tests (`JdbcCarRepositoryTest`, `RepositoryParityTest`, `SchemaTest`, `SeedConsistencyTest`, `JoinPracticeTest`, and the `etl` loader, importer, and publisher tests) run against a local PostgreSQL server, using `DB_URL`, `DB_USER`, and `DB_PASSWORD` (same defaults as the app). They create and drop their own databases (every name ends in `_test`), build them with the real migrations, and never touch your data. Without a reachable server they are skipped, not failed. Docker is not needed.

### Database schema (migrations)

The schema is built and changed only by versioned migrations in `src/main/resources/db/migration` (Flyway; see [ARCHITECTURE.md](ARCHITECTURE.md#migrations-flyway)). For the database named by `DB_URL`:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"    # apply pending migrations
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="info"       # list migrations and their state
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="validate"   # check only
```

The app and the import commands never migrate; they refuse to start until the schema is up to date.

To rebuild a local database that holds only reloadable data (back it up first with `pg_dump -Fc`):

```bash
psql -U postgres -h localhost -d postgres -c "DROP DATABASE car_dealership" -c "CREATE DATABASE car_dealership"
mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"
psql -U postgres -h localhost -d car_dealership -f src/main/resources/db/load_seed.sql
```

### Importing real vehicle data (Stage 5)

The real catalogue is entered by hand in `data/curated/cars.csv` (see [data/curated/README.md](data/curated/README.md)) and loaded with:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.ImportMain -Dexec.args="data/curated/cars.csv"
```

Options: `--skip-nhtsa` loads the curated file only; `--refresh` ignores saved NHTSA responses. It prints a report: cars loaded (new or updated), rejected rows with reasons, NHTSA counts written, NHTSA requests that failed (nothing is stored for those), and missing data such as cars not yet assessed.

Reliability and aftermarket scores come only from approved, human-reviewed assessments ([CURATION.md](CURATION.md)). Record one with a copy of [sql/record_assessment.sql](sql/record_assessment.sql), then publish it:

```bash
mvn -q compile exec:java -Dexec.mainClass=com.dealership.etl.PublishAssessmentMain -Dexec.args="<assessment id>"
```

Seed data lives in one place, `src/main/resources/db/cars.csv`: the in-memory repository reads it, and `load_seed.sql` loads it into PostgreSQL. `SeedConsistencyTest` checks both give the same cars.

Practice queries on the schema (JOINs, GROUP BY, window functions, and more) are in [sql/join_practice.sql](sql/join_practice.sql). The database design is described in [ARCHITECTURE.md](ARCHITECTURE.md#database-postgresql).

See also [ROADMAP.md](ROADMAP.md), [PROGRESS.md](PROGRESS.md), [ARCHITECTURE.md](ARCHITECTURE.md), [SCORING.md](SCORING.md) (how match percentages are calculated), [DATA_SOURCES.md](DATA_SOURCES.md) (where vehicle data comes from), and [CURATION.md](CURATION.md) (how reliability and aftermarket scores are reviewed).

### CLI demo (Phase 1)

```bash
mvn exec:java -Dexec.mainClass="com.dealership.Main"
```

To run the same demo on PostgreSQL (see JDBC Mode below for loading the database), set `REPOSITORY_TYPE=jdbc` first.
In PowerShell: `$env:REPOSITORY_TYPE = "jdbc"`. The recommendations are identical in both modes.

### REST API (Phase 4)

```bash
mvn spring-boot:run
```

The API starts on `http://localhost:8080` using in-memory seed data by default.

### POST /api/recommendations

```json
{
  "budgetMin": 20000,
  "budgetMax": 40000,
  "vehicleTypes": ["SEDAN", "SUV"],
  "minMpg": 25,
  "minPassengers": 4,
  "condition": "EITHER",
  "preferredDrivetrains": ["FWD", "AWD"],
  "primaryUseCase": "DAILY_DRIVING"
}
```

### GET /api/cars/{id}

Returns details for a single car by ID.

## JDBC Mode

1. Create an empty PostgreSQL database named `car_dealership`
2. From the project root, build the schema with the migrations and load the seed catalogue (`cars.csv`):
   ```bash
   mvn -q compile exec:java -Dexec.mainClass=com.dealership.config.DatabaseMain -Dexec.args="migrate"
   psql -U postgres -h localhost -d car_dealership -f src/main/resources/db/load_seed.sql
   ```
3. Set environment variables and start:

```bash
set REPOSITORY_TYPE=jdbc
set DB_URL=jdbc:postgresql://localhost:5432/car_dealership
set DB_USER=postgres
set DB_PASSWORD=postgres
mvn spring-boot:run
```

## Architecture

```
UserPreferences → CarFilter (hard filters) → RecommendationScorer (weighted scoring) → Ranked results
```

Scoring weights (configurable via `ScoringWeights`):

| Criterion | Weight |
|---|---|
| Budget fit | 20% |
| Fuel economy | 15% |
| Performance | 15% |
| Drivetrain/transmission | 10% |
| Use case suitability | 25% |
| Reliability | 10% |
| Aftermarket support | 5% |

Reliability score: 0 = least reliable, 100 = most reliable.

## Project Structure

```
src/main/java/com/dealership/
├── model/          # Car, enums, CarRecommendation
├── preference/     # UserPreferences, VehicleUseCase
├── filter/         # CarFilter (hard constraints)
├── scoring/        # RecommendationScorer, ScoringWeights
├── usecase/        # UseCaseScorer (per use-case rules)
├── repository/     # CarRepository, InMemory, JDBC
├── service/        # RecommendationEngine
├── config/         # DatabaseConfig, AppConfig
├── api/            # REST controller and DTOs
└── Main.java       # CLI demo
```

## Phases

1. **Java recommendation engine** — weighted scoring with in-memory data
2. **SQL database** — normalized schema for makes, models, years, trims, specs, pricing
3. **JDBC** — `JdbcCarRepository` with HikariCP connection pooling
4. **REST API** — Spring Boot endpoints for recommendations
