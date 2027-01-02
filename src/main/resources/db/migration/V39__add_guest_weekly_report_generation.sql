-- Additive guest weekly-report quota and generation records.
-- Notes and generated report bodies are intentionally not stored.
CREATE TABLE guest_weekly_report_quota (
  visitor_id VARCHAR(64) NOT NULL PRIMARY KEY,
  status VARCHAR(16) NOT NULL,
  reserved_at DATETIME(6) NOT NULL,
  succeeded_at DATETIME(6) NULL,
  updated_at DATETIME(6) NOT NULL,
  KEY idx_guest_weekly_quota_status (status, reserved_at)
);

CREATE TABLE guest_weekly_report_generation (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  visitor_id VARCHAR(64) NOT NULL,
  outcome VARCHAR(16) NOT NULL,
  guest_free TINYINT(1) NOT NULL DEFAULT 1,
  input_length INT NOT NULL,
  error_code VARCHAR(64) NULL,
  python_forwarded TINYINT(1) NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL,
  KEY idx_guest_weekly_generation_visitor_created (visitor_id, created_at),
  KEY idx_guest_weekly_generation_outcome_created (outcome, created_at),
  KEY idx_guest_weekly_generation_guest_free_created (guest_free, created_at)
);
