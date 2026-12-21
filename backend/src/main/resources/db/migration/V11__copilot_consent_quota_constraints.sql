DO $$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM copilot_consent
    WHERE conversation_id IS NULL AND revoked_at IS NULL
    GROUP BY user_id, scope
    HAVING count(*) > 1
  ) THEN
    RAISE EXCEPTION 'Cannot enforce unique active account-level Copilot consent: duplicate rows exist';
  END IF;

  IF EXISTS (
    SELECT 1
    FROM copilot_usage
    WHERE request_count < 0 OR request_count > 20
  ) THEN
    RAISE EXCEPTION 'Cannot enforce Copilot usage limit: request_count is outside 0..20';
  END IF;

  IF EXISTS (
    SELECT 1
    FROM copilot_usage
    WHERE window_start <> (
      date_trunc('day', window_start AT TIME ZONE 'UTC') AT TIME ZONE 'UTC'
    )
  ) THEN
    RAISE EXCEPTION 'Cannot enforce UTC Copilot quota windows: non-midnight window_start exists';
  END IF;
END $$;

CREATE UNIQUE INDEX uq_copilot_consent_active_account_scope
  ON copilot_consent(user_id, scope)
  WHERE conversation_id IS NULL AND revoked_at IS NULL;

ALTER TABLE copilot_usage
  ADD CONSTRAINT chk_copilot_usage_request_count
  CHECK (request_count BETWEEN 0 AND 20);

ALTER TABLE copilot_usage
  ADD CONSTRAINT chk_copilot_usage_window_start_utc_midnight
  CHECK (
    window_start = (
      date_trunc('day', window_start AT TIME ZONE 'UTC') AT TIME ZONE 'UTC'
    )
  );