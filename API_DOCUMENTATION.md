# API Documentation

All endpoints use JSON unless noted.

## Public

- `GET /api/health` -> `{"status":"ok"}`
- `POST /api/auth/signup`
- `POST /api/auth/login`
- `GET /api/matches`
- `GET /api/matches/{id}`
- `GET /api/matches/{id}/balls?since=0`
- `GET /api/matches/{id}/leaderboard`
- `POST /api/matches/{id}/ask`
- `GET /api/matches/{id}/chat`

## Authenticated

Send `Authorization: Bearer <JWT>`.

- `POST /api/matches/{id}/predictions`
  - `{"innings":1,"over":5,"bucket":"6-10"}`
- `POST /api/matches/{id}/chat`
  - `{"text":"Great match!"}`
- `GET /api/profile`

## Admin

The following require `ROLE_ADMIN`:

- `POST /api/matches/demo/simulate`
- `GET /api/matches/demo/simulate`
- `POST /api/matches/demo/simulate/start`
- `POST /api/matches/demo/simulate/stop`
