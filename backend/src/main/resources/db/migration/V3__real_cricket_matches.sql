CREATE TABLE real_cricket_matches (
    provider VARCHAR(32) NOT NULL,
    provider_match_id BIGINT NOT NULL CHECK (provider_match_id > 0),
    last_synced_at TIMESTAMP WITH TIME ZONE NOT NULL,
    PRIMARY KEY (provider, provider_match_id)
);
