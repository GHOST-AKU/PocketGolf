# Architecture

See PRD §§4–6, 10 for normative details. Android Kotlin + Compose + native Canvas; Room for transactional local storage. iOS SwiftUI/Core Motion later. No required GMS.

- SensorAdapter → SwingDetector → SwingResult → SimulationCore → CourseEngine → RoundRepository.
- StepProvider → StepLedger → WalkLeg → CourseEngine. UI observes immutable state.
- Pure Kotlin simulation and rules; platform adapters own permissions, lifecycle and sensors. Use monotonic timestamps, SI units, relative quaternions, fixed-step simulation and seeded replay.
- Version course JSON, calibration and simulation; atomic shot/penalty/walk-leg writes, idempotent event IDs. Raw motion samples remain in memory by default.
- Minimum SDK, module layout and dependency versions remain open; document choices before implementing.

## Single-hole prototype decisions

Android 8+ (API 26), compile/target 35, JDK 17, Gradle 8.11.1, AGP 8.9.1, Kotlin/Compose compiler 2.1.10, Compose BOM 2025.04.01, Activity 1.10.1, KSP 2.1.10-1.0.31 and Room 2.7.1. The JVM :core owns recognition, the single-hole model and step reconciliation. :app owns Android IO, Room and Compose. Implement P0 first, then the requested 30 m teaching hole and only its walking and recovery dependencies. For this prototype full-screen play supersedes PRD §9 tabs. Club selection is automatic. No cloud or account.
