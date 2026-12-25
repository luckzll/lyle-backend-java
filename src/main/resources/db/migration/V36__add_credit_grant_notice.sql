-- Only future manual credits are announced. Existing notes were written for administrators.
CREATE TABLE credit_grant_notice (
  ledger_entry_id BIGINT NOT NULL PRIMARY KEY,
  account_id BIGINT NOT NULL,
  read_at DATETIME(6) NULL,
  KEY idx_credit_grant_notice_unread (account_id, read_at),
  CONSTRAINT fk_credit_grant_notice_ledger FOREIGN KEY (ledger_entry_id) REFERENCES commercial_ledger_entry(id),
  CONSTRAINT fk_credit_grant_notice_account FOREIGN KEY (account_id) REFERENCES commercial_account(id)
);
