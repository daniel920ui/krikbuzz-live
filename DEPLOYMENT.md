# Deployment

## Environment variables

- `DATABASE_URL` - JDBC URL (`jdbc:postgresql://host:5432/krikbuzz`) or URL-style PostgreSQL string (`postgresql://user:password@host:5432/krikbuzz?sslmode=require`). URL-style values are normalized to a JDBC URL at startup; embedded credentials are used when `DATABASE_USERNAME`/`DATABASE_PASSWORD` are unset. For local H2: `jdbc:h2:file:./data/krikbuzz;MODE=PostgreSQL`.
- `DATABASE_USERNAME`
- `DATABASE_PASSWORD`
- `JWT_SECRET`
- `GEMINI_API_KEY`
- `FRONTEND_URL`
- `BACKEND_URL`
- `PORT`
- `NEXT_PUBLIC_API_BASE_URL`

Local PostgreSQL (Windows, PostgreSQL 19): database `krikbuzz`, user `krikbuzz`, host `localhost:5432`.

On startup Flyway validates migration checksums and applies pending versioned migrations. If an already-applied migration has changed, startup fails with a checksum mismatch; the app does not run `flyway repair` automatically. Restore the original migration or create a reviewed forward migration, and investigate the staging database history before considering any manual Flyway history operation. A non-empty schema without `flyway_schema_history` also requires an explicitly reviewed baseline; the app does not baseline it automatically.

The `postgres` profile sets `app.simulator.enabled=false`. Keep this default for production: the simulator can seed the demo match and advance match state. Set `APP_SIMULATOR_ENABLED=true` only for an environment where demo simulation is intentional.

## Backend

Build and deploy with:

```powershell
cd backend
mvn clean package
java -jar target/krikbuzz-live-0.0.1-SNAPSHOT.jar
```

Use an environment with Java 21+, PostgreSQL, and `SPRING_PROFILES_ACTIVE=postgres`. Configure CORS and WebSocket origins with `FRONTEND_URL`.

## Frontend

Deploy `frontend` to Vercel and set `NEXT_PUBLIC_API_BASE_URL` to the backend public origin.

## Free-tier limitations

Free database or application tiers may suspend idle services, reduce memory, and provide limited WebSocket duration. Gemini and hosting quotas are optional limitations. The demo should be kept awake using the scheduled application process and repeated health checks without attempting to claim untested 100,000-user capacity.
