# Krikbuzz Live

Krikbuzz Live is a full-stack real-time cricket match centre. It includes a Spring Boot/PostgreSQL backend, a Next.js TypeScript frontend, JWT authentication, live WebSocket delivery, prediction scoring, fan chat, moderation, and grounded match questions.

## Run locally

### Backend

Requires Java 21+ and Maven.

```powershell
cd backend
mvn spring-boot:run
```

The backend runs at `http://localhost:8080` using an H2 file database unless PostgreSQL is supplied. Configure the following environment variables before starting (see `DEPLOYMENT.md`):
- `DATABASE_URL` - accepts a JDBC URL (`jdbc:postgresql://localhost:5432/krikbuzz`, or the local H2 fallback `jdbc:h2:file:./data/krikbuzz;MODE=PostgreSQL`) **or** a URL-style PostgreSQL string (`postgresql://user:password@host:5432/krikbuzz?sslmode=require`). URL-style values are normalized to a JDBC URL at startup; credentials embedded in the URL are used when `DATABASE_USERNAME`/`DATABASE_PASSWORD` are not set.
- `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `JWT_SECRET` (at least 32 characters; startup fails when missing)
- Optional: `GEMINI_API_KEY`, `GEMINI_MODEL`, `SPORTMONKS_API_TOKEN`
- Local PostgreSQL database: `krikbuzz` (user `krikbuzz`); run with `SPRING_PROFILES_ACTIVE=postgres`.

Demo admin:
- Set `DEMO_ADMIN_EMAIL` and `DEMO_ADMIN_PASSWORD` before starting the backend.
- The demo account is created with a bcrypt-hashed password and the ADMIN role.

### Frontend

Requires Node.js 20+.

```powershell
cd frontend
npm install
npm run dev
```

Open `http://localhost:3000`.

Set `NEXT_PUBLIC_API_BASE_URL` to the deployed backend URL when required.


## Test Login

No fixed public test credentials are provided.
Users can register through the application and log in with their own account.

## AI Usage Log

AI assistance was used during development for debugging,
code review, documentation, and implementation guidance.
All project code and features should be reviewed and understood
by the project author.
