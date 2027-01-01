# CarMatch Roadmap

The codebase already contains a working engine, SQL schema, JDBC layer, and Spring Boot API
(see the audit summary in [PROGRESS.md](PROGRESS.md)). The roadmap therefore focuses on
**understanding, correcting, and extending** existing code rather than writing it from scratch.

Rule: work happens in the plain-Java core (model, filter, scoring, service) through JUnit and
`Main` first. The Spring layer (`api/`, `config/AppConfig`) is left alone until Stage 6.

| Stage | Focus | Key outcomes |
|---|---|---|
| 0 | Setup | JDK 17 + Maven on PATH, `mvn test` baseline recorded, pending edits committed, project docs created |
| 1 | Recommendation engine | Single effective-price rule; mandatory requirements separated from weighted preferences; user importance weights (0–10); per-criterion score breakdown; recommendation explanations; exact-value unit tests; documented scoring methodology |
| 2 | SQL and database design | Rerunnable schema; constraints (unique trims, enum CHECKs, model-year range); single source of seed data; JOIN practice on the existing schema |
| 3 | JDBC | Walk through `JdbcCarRepository`; consistent car IDs; push hard filters into parameterized SQL |
| 4 | Backend architecture | Input validation (e.g. budgetMin ≤ budgetMax); exception handling (400 vs 500); service-layer tests |
| 5 | Vehicle data import (ETL) | Research data sources (e.g. fueleconomy.gov, NHTSA vPIC, commercial APIs) and their terms; decide how to source or replace fields with no free source (reliability, aftermarket support, used value); importer that fetches → transforms to our schema → loads into PostgreSQL on a schedule/on demand (never per user request); `CarSeedData` kept as fixed test data |
| 6 | REST API (Spring Boot) | Explain the existing Spring code: dependency injection, `@Bean`, controllers, DTOs, MockMvc tests |
| 7 | Users and saved data | User, preference-profile, and saved-vehicle tables; transactions; login (hashed passwords, sessions) before any user-data endpoint (owner, 2027-01-01). (Versioned schema migrations with Flyway were brought forward to Stage 5 by the owner's decision, before human-reviewed assessments are entered.) |
| 8 | Frontend | No frontend exists yet; build questionnaire, results, comparison, and detail pages |
| 9 | Refinement | Performance, methodology improvements, deployment |
