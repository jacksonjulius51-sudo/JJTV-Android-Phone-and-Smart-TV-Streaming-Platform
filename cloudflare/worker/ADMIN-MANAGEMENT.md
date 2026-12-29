# JJTV Admin channel and subscription API

Apply migration `0003_channel_subscription_management.sql` to the JJTV D1 database before using these endpoints. All endpoints require an active Admin bearer token. Roles permitted to manage catalogue and plans: `super_admin`, `admin`, `catalogue_manager`.

## Channels
- `GET /api/admin/channels`: all channels including inactive, ordered by `sortOrder`.
- `POST /api/admin/channels`: create with `name`, `category`, `streamUrl`; optional `logoUrl`, `language`, `isActive`, `sortOrder`.
- `PATCH /api/admin/channels/:id`: edit metadata, stream URL, activation and order.
- `DELETE /api/admin/channels/:id`: soft-remove (sets inactive; preserves references).
- `POST /api/admin/channels/reorder`: `{"ids":[3,1,2]}`; array order becomes display order.

## Subscription plans
- `GET /api/admin/subscription-plans`: plans with assigned `channelIds`.
- `POST /api/admin/subscription-plans`: `name`, `priceMinor` (integer minor currency units), `currency` (ISO 4217 code), `durationDays`; optional `description`, `isActive`, `sortOrder`.
- `PATCH /api/admin/subscription-plans/:id`: update fields; optionally include `channelIds` to replace the package's channel assignment set.
- `DELETE /api/admin/subscription-plans/:id`: soft-deactivate.
- `POST /api/admin/subscription-plans/reorder`: `{"ids":[2,1]}`.

Amounts are stored as integer minor units to avoid floating-point currency errors. Removal is deliberately soft so existing subscriber/payment references can be retained. Stream URLs are accepted only as HTTP(S); this is URL validation, not a promise that a third-party stream is reachable or authorised. Viewer catalogue output remains active-channel-only.

## Deployment/testing gates
Do not deploy until the migration has been reviewed and applied to the intended D1 database. Exercise list/create/edit/deactivate/reorder and package assignment using a non-production test account and database first. Admin Android screens still need to be connected to these endpoints; this commit supplies the backend/API contract only.
