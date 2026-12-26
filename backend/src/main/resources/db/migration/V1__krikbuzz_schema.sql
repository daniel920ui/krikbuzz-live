CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS matches (
    id VARCHAR(255) PRIMARY KEY,
    team_a VARCHAR(255) NOT NULL,
    team_b VARCHAR(255) NOT NULL,
    status VARCHAR(50) NOT NULL,
    current_innings INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS innings (
    id UUID PRIMARY KEY,
    match_id VARCHAR(255) NOT NULL REFERENCES matches(id),
    innings_number INTEGER NOT NULL,
    batting_team VARCHAR(255) NOT NULL,
    total_runs INTEGER NOT NULL,
    wickets INTEGER NOT NULL,
    legal_balls INTEGER NOT NULL,
    status VARCHAR(50) NOT NULL,
    UNIQUE(match_id, innings_number)
);

CREATE TABLE IF NOT EXISTS balls (
    id UUID PRIMARY KEY,
    match_id VARCHAR(255) NOT NULL REFERENCES matches(id),
    innings_id UUID NOT NULL REFERENCES innings(id),
    seq INTEGER NOT NULL,
    over_number INTEGER NOT NULL,
    ball_number INTEGER NOT NULL,
    batsman_runs INTEGER NOT NULL,
    extras INTEGER NOT NULL,
    total_runs INTEGER NOT NULL,
    is_wicket BOOLEAN NOT NULL,
    is_legal BOOLEAN NOT NULL,
    batsman VARCHAR(255) NOT NULL,
    bowler VARCHAR(255) NOT NULL,
    ai_commentary TEXT,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE(match_id, seq)
);
CREATE INDEX IF NOT EXISTS idx_balls_match_seq ON balls(match_id, seq);

CREATE TABLE IF NOT EXISTS predictions (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    match_id VARCHAR(255) NOT NULL REFERENCES matches(id),
    innings INTEGER NOT NULL,
    over_number INTEGER NOT NULL,
    bucket VARCHAR(20) NOT NULL,
    points INTEGER,
    scored BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_prediction UNIQUE(user_id, match_id, innings, over_number)
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    match_id VARCHAR(255) NOT NULL REFERENCES matches(id),
    message VARCHAR(500) NOT NULL,
    moderation_status VARCHAR(50) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE IF NOT EXISTS prediction_scores (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    match_id VARCHAR(255) NOT NULL REFERENCES matches(id),
    total_points INTEGER NOT NULL,
    correct_predictions INTEGER NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    UNIQUE(user_id, match_id)
);
