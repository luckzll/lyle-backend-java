-- Additive analytics tables. Existing product-event storage and auth tables stay unchanged.
CREATE TABLE experience_download_event (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NULL,
  visitor_id VARCHAR(64) NULL,
  event_type VARCHAR(64) NOT NULL,
  outcome VARCHAR(32) NOT NULL,
  page VARCHAR(64) NULL,
  utm_source VARCHAR(128) NULL,
  utm_medium VARCHAR(128) NULL,
  utm_campaign VARCHAR(128) NULL,
  utm_content VARCHAR(128) NULL,
  utm_term VARCHAR(128) NULL,
  referrer VARCHAR(512) NULL,
  occurred_at DATETIME(6) NULL,
  excluded_from_stats TINYINT(1) NOT NULL DEFAULT 0,
  python_forwarded TINYINT(1) NOT NULL DEFAULT 0,
  created_at DATETIME(6) NOT NULL,
  KEY idx_download_event_user_type_created (user_id, event_type, created_at),
  KEY idx_download_event_visitor_type_created (visitor_id, event_type, created_at),
  KEY idx_download_event_type_created (event_type, created_at),
  KEY idx_download_event_excluded_created (excluded_from_stats, created_at)
);

CREATE TABLE experience_acquisition_source (
  id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  subject_type VARCHAR(16) NOT NULL,
  subject_id VARCHAR(64) NOT NULL,
  visitor_id VARCHAR(64) NULL,
  utm_source VARCHAR(128) NULL,
  utm_medium VARCHAR(128) NULL,
  utm_campaign VARCHAR(128) NULL,
  utm_content VARCHAR(128) NULL,
  utm_term VARCHAR(128) NULL,
  referrer VARCHAR(512) NULL,
  first_seen_at DATETIME(6) NOT NULL,
  UNIQUE KEY uk_acquisition_subject (subject_type, subject_id),
  KEY idx_acquisition_utm_source (utm_source),
  KEY idx_acquisition_visitor (visitor_id)
);
