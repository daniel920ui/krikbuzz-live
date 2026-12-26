# Deployment

## Environment variables

- `DATABASE_URL`
- `DATABASE_USERNAME`
- `DATABASE_PASSWORD`
- `JWT_SECRET`
- `GEMINI_API_KEY`
- `FRONTEND_URL`
- `BACKEND_URL`
- `PORT`
- `NEXT_PUBLIC_API_BASE_URL`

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
