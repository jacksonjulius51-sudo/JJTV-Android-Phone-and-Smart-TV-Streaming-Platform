# JJTV Admin — Foundation

This is a separate Android application module, not a screen inside JJTV Viewer.

- Gradle module: `:admin`
- Android application ID: `com.jjtv.admin`
- Display name: JJTV Admin
- Viewer module remains `:app` with application ID `com.jjtv.stream`.
- Admin visual direction: dark premium surfaces with blue and gold accents.

## Initial control-centre sections

- Dashboard overview
- Channel catalogue and stream-health review
- Subscription plans, trials and renewals
- Payments, refunds and provider status
- Multicurrency settings and regional pricing
- User and device access management
- Notifications and announcements
- Business reports and analytics
- Staff permissions, security and audit history
- System settings, maintenance mode and backup controls

## Important implementation status

This commit creates the independent Android Admin module and a navigable UI foundation only. Dashboard metrics are placeholders. No authentication provider, backend API, payment gateway, currency-rate feed, channel mutation, user-management operation, notification delivery, or backup/restore action is connected. Those operations must be implemented against authenticated server-side APIs with role checks and audit logging before production use.

The Viewer module and original Viewer APK are not modified by this feature branch.
