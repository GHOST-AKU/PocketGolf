# Architecture

See PRD §§4–6, 10 for normative details. Android Kotlin + Compose + native Canvas; Room for transactional local storage. iOS SwiftUI/Core Motion later. No required GMS.

- SensorAdapter → SwingDetector → SwingResult → SimulationCore → CourseEngine → RoundRepository.
- StepProvider → StepLedger → WalkLeg → CourseEngine. UI observes immutable state.
- Pure Kotlin simulation and rules; platform adapters own permissions, lifecycle and sensors. Use monotonic timestamps, SI units, relative quaternions, fixed-step simulation and seeded replay.
- Version course JSON, calibration and simulation; atomic shot/penalty/walk-leg writes, idempotent event IDs. Raw motion samples remain in memory by default.
- Minimum SDK, module layout and dependency versions remain open; document choices before implementing.

## Single-hole prototype decisions

Android 8+ (API 26), compile 36, target 35, JDK 17, Gradle 8.11.1, AGP 8.9.1, Kotlin/Compose compiler 2.1.10, Compose BOM 2025.04.01, Activity 1.10.1, KSP 2.1.10-1.0.31 and Room 2.7.1. The JVM :core owns recognition, the single-hole model and step reconciliation. :app owns Android IO, Room and Compose. Implement P0 first, then the requested 30 m teaching hole and only its walking and recovery dependencies. For this prototype full-screen play supersedes PRD §9 tabs. Club selection is automatic. No cloud or account.

## Motion revision 0.2

To address repeated calibration failures this revision replaces the PRD §5.2 three-demo gate for the single hole. One explicit arming window establishes a still reference, learns the backswing plane from the arc apex and accepts at most one crossing with follow-through. Legacy profile values are ignored. The baseline and raw stream are transient. No Room schema change.

The Android adapter prefers fused orientation and linear acceleration. Gyro integration and raw accelerometer magnitude relative to gravity are short-window fallbacks. In the address frame the unit virtual shaft points along local −Y. Its velocity is the rotated cross product of device angular velocity and shaft direction. At contact the detector freezes tangential rate, plane, approach direction, relative twist and off-plane miss. The simulation maps those to capped velocity, elevation, heading and a bounded lateral acceleration for the airborne ball. The mapping is a game approximation. Touch assistance is a separate launch model. Both use the same 120 Hz integrator. Motion replay uses physical time bounded to 0.7–4.8 s.

## Bay beta 0.3

The three-hole course is authored in Kotlin in `Course.kt`. Distances are local metres. Smooth interpolated cuts set the fairway widths. Shared polygon outlines define greens, water and bunkers for both the renderer and simulation. A visibility graph routes walking segments around lake banks. Progress and the map marker use the same polyline. Wind and grade are fixed per hole. The first hole keeps a calm approach and a gentle green break.

Six club profiles specify virtual speed, loft, directional sensitivity and lie efficiency. A 25 m chip club preserves the initial lesson alongside the five proposed clubs. The motion model smooths the backswing axis, tolerates a momentary reversal, and uses a triangular time window extending 45 ms to each side of the contact sample. The arm and follow-through gates remain mandatory. Game feedback describes the virtual arc. It does not infer joint or body motion. Only touch assistance and the dashed preview use the distance-based speed suggestion.

Simulation uses fixed 1/120 s steps with relative-wind quadratic drag, bounded curvature and a plane-relative height. At ground crossing interpolate the contact point, resolve normal and tangential velocities using the lie, then transition to rolling under slope and rolling resistance. Cup capture checks segment proximity and speed. This is an intentionally forgiving virtual cup. Trees are decorative. Penalties replay the shot from the last safe position with one extra stroke. Practice uses identical physics and bypasses Room and step service activation.

Room schema 2 migrates the old slot to the first hole. Each new hole has a new id. Step credit, penalties and hole transitions remain guarded by id and shot count. Current-round scores and cumulative steps survive restart. Course order is fixed. The full-screen atlas previews each hole. Club selection, temporary aim and practice review are session-only. Hardware acceptance remains outstanding.

## Swing timing and teaching in 0.4

The previous detector rejected an entire swing on a single angular speed above 5.5 rad/s or acceleration above 18 m/s². The replacement looks for a growing arc across samples, a reversal, a return through the address plane, and travel beyond it. It can reverse and cross in one sample interval. The intersection time and pose are interpolated. Shaft velocity is averaged around that instant, with faster filtering at high rates. A complete return can validate after 45 ms. The tempo ratio is descriptive. Sensor clipping, missing data, non-finite inputs and extreme shock are still invalid. The club speed cap is unchanged.

The interactive lessons mirror body movement for the selected hand. Their joint positions are authored demonstrations. The phone measures orientation and angular velocity only. The downswing readout measures the time between the furthest backswing sample and the estimated virtual contact. Practice remains optional. Recognition tests in TempoTest are deterministic synthetic regressions, with separate sensor and UI integration tests. See DEVICE_TEST.zh-CN.md for the device protocol.

## Gravity-relative swing and ball simulation in 0.5

This section supersedes the device axis, club selection and distance assistance described above. At address, transform gravity into the current device frame using fused orientation or the resting accelerometer. Track the rotation of this reference vector. Project the outbound arc onto the plane perpendicular to gravity to learn the return direction. A partial return can restart the backswing. Estimate glancing contact from the lateral deviation at the interpolated crossing. A different return plane affects transfer and spin. This model requires a rotational arc and cannot recover pure hand translation.

A regular shot latches once. Practice keeps the same reference and can use a follow-through as the next takeaway. Each crossing has its own contact window. The last practice result stays in memory for replay. Neither the step ledger nor the active ball is changed. The full acquisition window is bounded at 22 seconds and can end earlier on inactivity or invalid sensor data.

The selected club is stored locally against the current hole id. Range influences suggestions only. The launch function accepts the club, lie, swing and input mode. A touch tap and the guide use the club's fixed reference fraction. Virtual impact pace, arc, misalignment, eccentricity and lie determine capped launch speed. Loft and estimated spin depend on the club and swing. These are game parameters and have not been calibrated against a launch monitor.

The 120 Hz trajectory uses midpoint integration, quadratic drag relative to wind, decaying spin and Magnus lift. Ground impacts resolve normal restitution and tangential slip with a friction limit. Rolling accounts for slope and the surface. See the 0.9 capture rules below. A fast putt can overrun the hole. The course uses constant wind and simplified grade. PhysicsTest covers range independence and cup overrun. FreeGripTest covers mounting invariance, changes of plane, repeated takeaways and alternating passes.

## Green play in 0.9

The player should be able to learn a repeatable stroke while still enjoying a close miss. Launch remains independent of pin distance. The first three holes have constant slopes. Holes 4–18 each specify a ridge or swale by orientation, signed grade amplitude and span in metres. The mesh and rolling solver sample the negative gradient of the same height profile. Airborne collision still uses the base plane.

1. On the green, compare time over the cup chord against free fall through one ball radius. A centre pass gives approximately 1.64 m/s of natural capture speed, with less time for glancing hits. This approximates a real cup. The rim animation is authored.
2. On closest approach or at rest, a separate assist accepts a miss of up to 16 cm from centre at low speed, tapering to 3 cm at 2.65 m/s. It cannot turn a rolling ball, rescue a receding ball or affect a flight. Faster edge contacts can deflect. The thresholds are game tuning values.
3. Both outcomes count the same. A white ripple marks natural capture and a closing blue ring marks assistance. Practice replays an assisted stroke from its original round, aim, club and swing with assistance disabled to estimate the remaining distance. This comparison does not advance the round or spend steps.
