# JJTV Admin Phase 3 — Subscriptions and Flutterwave

## Provider choice

Flutterwave is the first payment adapter for JJTV. Its Tanzania pricing page lists international Visa, Mastercard and AMEX card acceptance, with international card collections priced at 4.8% per transaction (excluding VAT and other applicable taxes). Merchant onboarding, KYC approval, account activation and international-card enablement are still required.

Official references:
- https://flutterwave.com/tz/pricing
- https://developer.flutterwave.com/docs/collections-inflow/flutterwave-standard
- https://developer.flutterwave.com/docs/transaction-verification
- https://developer.flutterwave.com/docs/webhooks
- https://developer.flutterwave.com/docs/recurring-payments/payment-plans

## Supported plan currencies

Admin plan pricing supports UGX (Ugandan shilling), KES (Kenyan shilling), TZS (Tanzanian shilling), USD (US dollar), and EUR (euro). Each plan stores its own currency. USD and EUR amounts are stored in minor units (cents); UGX, KES, and TZS are stored in whole currency units. The checkout request converts stored amounts to the major-unit amount expected by Flutterwave, and verification converts back before comparing the paid amount. Flutterwave's current accepted-card-currency list includes these five currencies; merchant account and transaction-specific enablement still apply.

## Worker configuration

Set these as Cloudflare Worker secrets; never put them in the Android app or repository:
- `FLUTTERWAVE_SECRET_KEY`: Flutterwave test secret key for staging; live key only after merchant approval and testing.
- `FLUTTERWAVE_WEBHOOK_HASH`: exact webhook secret hash configured in Flutterwave dashboard.

Configure the Flutterwave webhook URL as:
`https://jjtv-api.jacksonjulius51.workers.dev/api/payments/flutterwave/webhook`

The webhook checks the `verif-hash` header and then independently verifies the transaction against Flutterwave's API before marking a payment successful. Amount, currency, transaction reference and customer email are checked. Webhook events are deduplicated.

## Checkout and recurring billing

The Worker creates a hosted Flutterwave checkout. Card details never pass through JJTV. To enable automatic recurring card billing for a plan, create the recurring payment plan in the Flutterwave dashboard/API and store its numeric provider plan ID in the Admin plan's `providerPlanId` field. Without a provider plan ID, the plan uses one-time checkout and must be renewed manually; JJTV does not silently claim automatic renewal.

## Database

Apply `cloudflare/worker/migrations/0004_subscriptions_payments.sql` to the staging D1 database before testing. This migration is not applied by CI and has not been run against production.

## Important release gates

- No Worker deployment or D1 migration is performed by this PR.
- No live charges until Flutterwave KYC and live-card enablement are approved.
- Test successful, failed, pending, duplicate, wrong-amount, wrong-currency, webhook replay and expiry cases.
- Viewer channel entitlement enforcement is a separate gate: a subscription record alone is not sufficient to protect premium streams. The Viewer/API must verify the signed-in customer entitlement server-side before serving premium playback.
- Admin UI supports plan creation, channel ID assignment, subscriber review, suspension, cancellation, reactivation and manual extension. Prices and durations are configurable; no sample prices are hard-coded.
