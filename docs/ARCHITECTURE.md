# Architecture

See PRD §§4–6, 10 for normative details. Android Kotlin + Compose + native Canvas; Room for transactional local storage. iOS SwiftUI/Core Motion later. No required GMS.

- SensorAdapter → SwingDetector → SwingResult → SimulationCore → CourseEngine → RoundRepository.
- StepProvider → StepLedger → WalkLeg → CourseEngine. UI observes immutable state.
- Pure Kotlin simulation and rules; platform adapters own permissions, lifecycle and sensors. Use monotonic timestamps, SI units, relative quaternions, fixed-step simulation and seeded replay.
- Version course JSON, calibration and simulation; atomic shot/penalty/walk-leg writes, idempotent event IDs. Raw motion samples remain in memory by default.
- Minimum SDK, module layout and dependency versions remain open; document choices before implementing.

## Single-hole prototype decisions

Android 8+ (API 26), compile/target 35, JDK 17, Gradle 8.11.1, AGP 8.9.1, Kotlin/Compose compiler 2.1.10, Compose BOM 2025.04.01, Activity 1.10.1, KSP 2.1.10-1.0.31 and Room 2.7.1. The JVM :core owns recognition, the single-hole model and step reconciliation. :app owns Android IO, Room and Compose. Implement P0 first, then the requested 30 m teaching hole and only its walking and recovery dependencies. For this prototype full-screen play supersedes PRD §9 tabs. Club selection is automatic. No cloud or account.

## Motion revision 0.2

To address repeated calibration failures this revision replaces the PRD §5.2 three-demo gate for the single hole. One explicit arming window establishes a still reference, learns the backswing plane from the arc apex and accepts at most one crossing with follow-through. Legacy profile values are ignored. The baseline and raw stream are transient. No Room schema change.

The Android adapter prefers fused orientation and linear acceleration. Gyro integration and raw accelerometer magnitude relative to gravity are short-window fallbacks. In the address frame the unit virtual shaft points along local −Y. Its velocity is the rotated cross product of device angular velocity and shaft direction. At contact the detector freezes tangential rate, plane, approach direction, relative twist and off-plane miss. The simulation maps those to capped velocity, elevation, heading and a bounded lateral acceleration for the airborne ball. The mapping is a game approximation. Touch assistance is a separate launch model. Both use the same 120 Hz integrator. Motion replay uses physical time bounded to 0.7–4.8 s.
