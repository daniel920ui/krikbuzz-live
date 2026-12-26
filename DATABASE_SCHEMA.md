# Database Schema

Tables:

- `users`: UUID id, name, unique email, password hash, role, created timestamp.
- `matches`: string id, team names, status, current innings, created timestamp.
- `innings`: UUID id, match foreign key, innings number, batting team, runs, wickets, legal balls, status.
- `balls`: UUID id, match and innings foreign keys, unique match sequence, over/ball numbers, runs, extras, wicket and legal flags, batsman, bowler, AI commentary, created timestamp.
- `predictions`: UUID id, user/match foreign keys, innings, over, bucket, points, created timestamp. Unique by user, match, innings, and over.
- `chat_messages`: UUID id, user/match foreign keys, message, moderation status, created timestamp.
- `prediction_scores`: UUID id, user/match foreign keys, total points, correct predictions, updated timestamp.

H2 is used locally through `spring.jpa.hibernate.ddl-auto=update`. Production should use PostgreSQL with migrations and `spring.jpa.hibernate.ddl-auto=validate`.
