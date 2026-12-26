# Architecture

The application uses a layered Spring Boot backend and a Next.js App Router frontend.

- Controllers validate HTTP input and expose the API contract.
- Services implement authentication, match calculation, predictions, chat, AI, and simulation behavior.
- JPA repositories provide persistent storage.
- PostgreSQL is the production database; H2 is the local fallback.
- A raw WebSocket endpoint at `/ws` provides replay and live match delivery.
- A scheduled simulator persists each delivery first, then broadcasts it.
- Gemini is optional and is used asynchronously. Database-backed fallback commentary is retained when Gemini is unavailable.

## WebSocket replay

Clients connect with `/ws?matchId=demo&since=N`. Under a shared broadcast lock, the server replays persisted balls with sequence greater than `N`, then registers the session live. Ball generation uses the same lock, preventing replay/live overlap. Sequence numbers are database-unique.

## Scale strategy

The current design supports small concurrent deployments. For larger scale, add Redis Pub/Sub for cross-instance ball fan-out, a load balancer with WebSocket affinity, horizontally scaled stateless backend instances, managed PostgreSQL connection pooling, a message queue for expensive AI/work jobs, and caching for match summaries. Capacity for 100,000 concurrent users requires load testing and is not claimed here.
