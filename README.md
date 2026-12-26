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
- `DATABASE_URL` (for the local H2 fallback: `jdbc:h2:file:./data/krikbuzz;MODE=PostgreSQL`), `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `JWT_SECRET` (at least 32 characters; startup fails when missing)
- Optional: `GEMINI_API_KEY`, `GEMINI_MODEL`, `SPORTMONKS_API_TOKEN`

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
