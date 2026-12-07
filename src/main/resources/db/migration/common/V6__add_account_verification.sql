ALTER TABLE user_t ADD COLUMN email_verified_at TIMESTAMP WITH TIME ZONE;
ALTER TABLE user_t ADD COLUMN tos_version VARCHAR(64);
ALTER TABLE user_t ADD COLUMN tos_accepted_at TIMESTAMP WITH TIME ZONE;

UPDATE user_t SET email = LOWER(TRIM(email));

UPDATE user_t SET email_verified_at = now();

CREATE TABLE email_verification_token_t (
  id BIGSERIAL PRIMARY KEY,
  user_id BIGINT NOT NULL REFERENCES user_t (id) ON DELETE CASCADE,
  token_hash CHAR(64) NOT NULL UNIQUE,
  created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
  expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX email_verification_token_user_id_idx
  ON email_verification_token_t (user_id);
