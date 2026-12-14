# FunBankApp — Personal Finance API

The REST API behind **FinBud**, a full-stack personal-finance app. It manages users, accounts, transactions, budgets, goals and debts, and provides spending analytics and data exports.

**Front end:** [finbudbobby](https://github.com/jarom-bradshaw/finbudbobby) (React) · **Live demo:** [finbudddie.netlify.app](https://finbudddie.netlify.app)

> The API isn't hosted right now, so the live demo runs the front end on sample data in the browser. To try the real API, run it locally (see [Getting started](#getting-started)).

## Features

- **Accounts:** create and manage multiple accounts; deposits, withdrawals and transfers with ownership and balance checks
- **Transactions:** record, categorize, edit and delete; spending by category, monthly breakdowns and trends
- **Budgets and goals:** category budgets and savings goals with progress tracking
- **Debt management:** debts, payments, reminders, and snowball and avalanche payoff strategies with side-by-side comparison
- **Dashboard and analytics:** net worth, account summaries and financial reports
- **Exports:** transactions, budgets, goals and debts as CSV, JSON, Excel or PDF, run as export jobs you can poll for status and then download
- **Chat endpoint:** a placeholder financial-assistant endpoint, ready for an LLM integration

## Tech stack

| Area | Technology |
|---|---|
| Language / framework | Java 21, Spring Boot 3, Spring MVC |
| Data access | Spring JDBC (`JdbcTemplate`) with hand-written, parameterized SQL |
| Database | MySQL in production; H2 in-memory by default for local runs and tests |
| Security | Spring Security, stateless JWT login (jjwt), BCrypt password hashing, rate limiting on login and register |
| API docs | OpenAPI 3 / Swagger UI (springdoc) |
| Testing | JUnit 5, Mockito, Spring Security Test, MockMvc |
| Build / CI | Gradle, GitHub Actions (build and full test suite on every push and pull request) |
| Deployment | Heroku-ready (`Procfile`, manual deploy workflow); not currently hosted |

## Architecture

```
controller/   REST endpoints (Spring MVC @RestController), request validation, OpenAPI annotations
service/      Business logic: ownership checks, balance updates, analytics, exports
repository/   Data access: interface + JdbcTemplate implementation per aggregate
model/        Domain objects mapped from SQL rows
dto/          Request/response types, shared ApiResponse<T> envelope
security/     JWT filter, token service, rate-limit filter, security config
exception/    Global exception handler mapping errors to HTTP status codes
config/       CORS, JWT properties, OpenAPI config
```

Requests go controller → service → repository. Controllers stay thin, services own the rules, and repositories contain only SQL.

**Data integrity:** every endpoint that touches an account checks that the logged-in user owns it. Balance changes are single atomic SQL statements (`UPDATE ... SET balance = balance - ? WHERE id = ? AND balance >= ?`), so two simultaneous withdrawals can't overdraw an account. Transfers run inside one database transaction, so a failed deposit also undoes the withdrawal.

## Getting started

**Requirements:** Java 21. No database is needed for a local run, because the app starts on an in-memory H2 database and creates the schema from `src/main/resources/schema.sql`.

```powershell
.\gradlew.bat bootRun        # Windows
./gradlew bootRun            # macOS / Linux
```

The API runs at `http://localhost:8080`.

- Swagger UI: http://localhost:8080/swagger-ui.html
- OpenAPI JSON: http://localhost:8080/v3/api-docs
- Health check: http://localhost:8080/api/health

### Using MySQL

Set these environment variables before starting:

| Variable | Example | Default |
|---|---|---|
| `DB_URL` | `jdbc:mysql://localhost:3306/funbankappv1` | H2 in-memory |
| `DB_USERNAME` | `funbank` | `sa` |
| `DB_PASSWORD` | *(your password)* | `password` |
| `DB_DRIVER` | `com.mysql.cj.jdbc.Driver` | H2 driver |
| `JWT_SECRET` | Base64-encoded 256-bit key | development-only key; **always override in production** |
| `JWT_EXPIRATION` | `86400000` (24 h, in ms) | `86400000` |
| `PORT` | `8080` | `8080` |

### Running the tests

```powershell
.\gradlew.bat test
```

## Authentication

1. `POST /api/auth/register` or `POST /api/auth/login` returns a JWT.
2. Send it on every other request: `Authorization: Bearer <token>`.

Login and register are limited to 5 requests per minute per IP address.

```powershell
$body  = @{ email = 'demo@example.com'; password = 'DemoPass123!' } | ConvertTo-Json
$login = Invoke-RestMethod -Method Post http://localhost:8080/api/auth/login -ContentType 'application/json' -Body $body
$auth  = @{ Authorization = "Bearer $($login.data.token)" }
Invoke-RestMethod http://localhost:8080/api/accounts -Headers $auth
```

## API overview

Successful responses use one envelope: `{ "status": "SUCCESS", "message": "...", "data": ..., "timestamp": "..." }`. Errors return `"status": "ERROR"` with an `error` message, or `error`, `message` and a numeric `status` from the global exception handler. Swagger UI lists every endpoint with its request and response schemas.

| Area | Base route | Highlights |
|---|---|---|
| Auth | `/api/auth` | `POST /register`, `POST /login`, `GET /validate` |
| Users | `/api/users` | `GET`, `PUT`, `PATCH /profile`; `DELETE /account` |
| Accounts | `/api/accounts` | CRUD; `POST /deposit`, `/withdraw`, `/transfer` |
| Transactions | `/api/transactions` | CRUD; `GET /spending`, `/summary`, `/trends`, `/monthly` |
| Categories | `/api/categories` | CRUD; `GET /by-type/{type}`, `/system` |
| Budgets | `/api/budgets` | CRUD; `GET /summary` |
| Goals | `/api/goals` | CRUD; `GET /summary` |
| Debts | `/api/debts` | CRUD; payments, `GET /payoff-timeline`, `/analysis` |
| Debt strategies | `/api/debt-strategies` | `GET /generate/snowball`, `/generate/avalanche`, `/compare` |
| Debt reminders | `/api/debt-reminders` | CRUD; `GET /upcoming`, `POST /{id}/snooze` |
| Dashboard | `/api/dashboard` | `GET`, `GET /summary` |
| Analytics | `/api/analytics`, `/api/financial-analysis` | spending, income by category, trends, reports |
| Exports | `/api/export` | `POST /transactions`, `/budgets`, `/debts`, `/goals`, `/all`; job status and download under `/jobs/{jobId}` |
| Chat | `/api/ai-chat` | `POST /chat`, `GET /status` |
| Health | `/api/health` | public |

### Errors

| Status | When |
|---|---|
| 400 | Invalid input, or a business rule failed (e.g. insufficient funds) |
| 401 | Missing, invalid or expired token |
| 403 | The resource belongs to another user |
| 404 | The resource or endpoint doesn't exist |
| 405 | Wrong HTTP method for the endpoint |
| 500 | Unexpected server error (details are logged, not returned) |

## Project docs

- [`docs/requirements.md`](docs/requirements.md): requirements
- [`docs/epis/stories/features/`](docs/epis/stories/features): user stories
- [`docs/features/`](docs/features): feature design notes (accounts, authentication, transactions)
- [`docs/project-structure.md`](docs/project-structure.md): project layout

## Roadmap

- Connect the chat endpoint to an LLM
- Bank-account linking (e.g. Plaid)
- Pagination on list endpoints
- Database migrations with Flyway
