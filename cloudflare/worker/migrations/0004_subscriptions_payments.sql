-- JJTV Admin Phase 3: subscriptions and payment ledger.
-- Apply only after review; this migration is not executed by CI and is not deployed.
PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS subscription_plans (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL,
  description TEXT,
  amount_minor INTEGER NOT NULL CHECK (amount_minor >= 0),
  currency TEXT NOT NULL DEFAULT 'TZS',
  interval_unit TEXT NOT NULL CHECK (interval_unit IN ('day','week','month','year')),
  interval_count INTEGER NOT NULL DEFAULT 1 CHECK (interval_count > 0 AND interval_count <= 365),
  is_active INTEGER NOT NULL DEFAULT 0 CHECK (is_active IN (0,1)),
  provider TEXT NOT NULL DEFAULT 'flutterwave',
  provider_plan_id TEXT,
  created_by INTEGER REFERENCES admin_users(id),
  updated_by INTEGER REFERENCES admin_users(id),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_subscription_plans_active ON subscription_plans(is_active, amount_minor);

CREATE TABLE IF NOT EXISTS subscription_plan_channels (
  plan_id INTEGER NOT NULL REFERENCES subscription_plans(id) ON DELETE CASCADE,
  channel_id INTEGER NOT NULL REFERENCES channels(id) ON DELETE CASCADE,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY(plan_id, channel_id)
);
CREATE INDEX IF NOT EXISTS idx_plan_channels_channel ON subscription_plan_channels(channel_id);

CREATE TABLE IF NOT EXISTS subscriptions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  customer_ref TEXT NOT NULL,
  customer_email TEXT NOT NULL COLLATE NOCASE,
  customer_name TEXT,
  plan_id INTEGER NOT NULL REFERENCES subscription_plans(id),
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','active','past_due','cancelled','expired','suspended')),
  starts_at INTEGER,
  expires_at INTEGER,
  provider_subscription_id TEXT,
  cancel_at_period_end INTEGER NOT NULL DEFAULT 0 CHECK (cancel_at_period_end IN (0,1)),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_subscriptions_customer ON subscriptions(customer_ref, status, expires_at);
CREATE INDEX IF NOT EXISTS idx_subscriptions_expiry ON subscriptions(status, expires_at);
CREATE INDEX IF NOT EXISTS idx_subscriptions_email ON subscriptions(customer_email, status);

CREATE TABLE IF NOT EXISTS payment_transactions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  subscription_id INTEGER REFERENCES subscriptions(id),
  plan_id INTEGER NOT NULL REFERENCES subscription_plans(id),
  customer_ref TEXT NOT NULL,
  customer_email TEXT NOT NULL COLLATE NOCASE,
  provider TEXT NOT NULL DEFAULT 'flutterwave',
  tx_ref TEXT NOT NULL UNIQUE,
  provider_transaction_id TEXT UNIQUE,
  amount_minor INTEGER NOT NULL CHECK (amount_minor > 0),
  currency TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending' CHECK (status IN ('pending','successful','failed','cancelled','refunded')),
  checkout_url TEXT,
  verified_at INTEGER,
  raw_verified_payload TEXT,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_payment_transactions_customer ON payment_transactions(customer_ref, created_at DESC);

CREATE TABLE IF NOT EXISTS payment_webhook_events (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  provider TEXT NOT NULL,
  event_key TEXT NOT NULL,
  event_type TEXT NOT NULL,
  payload_hash TEXT NOT NULL,
  processed_at INTEGER,
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE(provider, event_key)
);
CREATE INDEX IF NOT EXISTS idx_payment_webhook_events_created ON payment_webhook_events(created_at DESC);

CREATE TABLE IF NOT EXISTS subscription_audit_log (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  subscription_id INTEGER REFERENCES subscriptions(id),
  payment_transaction_id INTEGER REFERENCES payment_transactions(id),
  actor_admin_id INTEGER REFERENCES admin_users(id),
  action TEXT NOT NULL,
  details TEXT NOT NULL DEFAULT '{}',
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_subscription_audit_created ON subscription_audit_log(created_at DESC);
