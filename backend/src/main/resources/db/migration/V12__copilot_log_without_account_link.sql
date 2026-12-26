DO $$
BEGIN
  IF EXISTS (
    SELECT 1
    FROM copilot_log
    WHERE tool_name NOT IN (
      'search_listings', 'get_listing', 'get_reliability', 'compare_listings', 'UNKNOWN'
    )
  ) THEN
    RAISE EXCEPTION 'Cannot constrain copilot_log.tool_name: unsupported values exist';
  END IF;

  IF EXISTS (
    SELECT 1
    FROM copilot_log
    WHERE status NOT IN ('SUCCESS', 'NOT_FOUND', 'REJECTED', 'ERROR')
  ) THEN
    RAISE EXCEPTION 'Cannot constrain copilot_log.status: unsupported values exist';
  END IF;
END $$;

ALTER TABLE copilot_log
  DROP COLUMN user_id;

ALTER TABLE copilot_log
  ADD CONSTRAINT chk_copilot_log_tool_name
  CHECK (tool_name IN (
    'search_listings', 'get_listing', 'get_reliability', 'compare_listings', 'UNKNOWN'
  ));

ALTER TABLE copilot_log
  ADD CONSTRAINT chk_copilot_log_status
  CHECK (status IN ('SUCCESS', 'NOT_FOUND', 'REJECTED', 'ERROR'));