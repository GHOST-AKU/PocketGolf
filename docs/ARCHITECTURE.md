# Architecture

See PRD §§4–6, 10 for normative details. Android Kotlin + Compose + native Canvas; Room for transactional local storage. iOS SwiftUI/Core Motion later. No required GMS.

- SensorAdapter → SwingDetector → SwingResult → SimulationCore → CourseEngine → RoundRepository.
- StepProvider → StepLedger → WalkLeg → CourseEngine. UI observes immutable state.
- Pure Kotlin simulation and rules; platform adapters own permissions, lifecycle and sensors. Use monotonic timestamps, SI units, relative quaternions, fixed-step simulation and seeded replay.
- Version course JSON, calibration and simulation; atomic shot/penalty/walk-leg writes, idempotent event IDs. Raw motion samples remain in memory by default.
- Minimum SDK, module layout and dependency versions remain open; document choices before implementing.
