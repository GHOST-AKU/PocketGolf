# PocketGolf — agent instructions

- Read `docs/PRD.md`, `docs/ARCHITECTURE.md`, `docs/ROADMAP.md` and `docs/TESTING.md` before implementation. PRD is the proposed current baseline; older design documents are historical context. Flag conflicts and unresolved decisions rather than silently combining them.
- Native Android Kotlin/Compose first; iOS SwiftUI later. Offline-first, lightweight, no required GMS, account, GPS, server, Flutter or Chromium. Do not add heavy engines without approval.
- Safety: comfortable small movements, capped power, explicit arming, touch alternative; never reward force. No fabricated step counts or claims of real club measurement.
- Start with P0 sensor testbench; do not implement all phases at once. Keep pure logic testable, use monotonic timestamps and SI units, transactional/idempotent persistence. Inspect existing files before changing them.
- Run available build/lint/tests and report exact results; distinguish synthetic tests from real-device evidence. Record assumptions and blockers in PR descriptions. Never claim hardware validation without measurements.
