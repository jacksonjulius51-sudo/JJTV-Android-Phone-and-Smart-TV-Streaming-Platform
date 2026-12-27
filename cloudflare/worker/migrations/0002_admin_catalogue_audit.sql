-- JJTV Admin Phase 2A: additive channel metadata and audit trail.
-- Apply once to an existing D1 database. Existing channel rows remain unchanged.
ALTER TABLE channels ADD COLUMN country TEXT;

CREATE TABLE IF NOT EXISTS admin_audit_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  action TEXT NOT NULL,
  channel_id INTEGER,
  details TEXT NOT NULL DEFAULT '{}',
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_admin_audit_created
  ON admin_audit_log (created_at DESC);
