ALTER TABLE user_t ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0;

CREATE TABLE password_reset_token_t (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES user_t (id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX password_reset_token_user_id_idx
  ON password_reset_token_t (user_id);
