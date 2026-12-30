-- JJTV Admin Phase 4: deterministic catalogue and subscription-plan ordering.
-- Additive only; existing rows remain available and receive stable initial ordering.
ALTER TABLE channels ADD COLUMN display_order INTEGER NOT NULL DEFAULT 0;
ALTER TABLE subscription_plans ADD COLUMN display_order INTEGER NOT NULL DEFAULT 0;

UPDATE channels SET display_order = id WHERE display_order = 0;
UPDATE subscription_plans SET display_order = id WHERE display_order = 0;

CREATE INDEX IF NOT EXISTS idx_channels_display_order ON channels(display_order, name);
CREATE INDEX IF NOT EXISTS idx_subscription_plans_display_order ON subscription_plans(display_order, amount_minor);
