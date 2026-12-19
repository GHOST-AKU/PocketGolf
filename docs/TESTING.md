# Testing and acceptance

Provisional targets from PRD §11, not measured results.

| Metric | Target |
|---|---|
| Comfortable demonstration swings accepted | ≥90% |
| False triggers per armed non-swing window | ≤2% |
| Valid swing to result p95 (excluding animation) | ≤300 ms |
| Median absolute step error | ≤5% on 100/500/1000 counted-step samples |
| Duplicate settlement after restore | Zero in test cases |

Cover at least five Android devices, left/right hands, slow and seated modes. Report denominators, device/carry mode, missingness and latency definition. Do not claim success with insufficient samples.

Automated: state transitions, cancellation, duplicate shot events, sensor gaps, step counter reset/source changes, ledger deduplication, deterministic physics, terrain collision and cup capture. Manual: permission denial/revocation, lock screen, process death, restart, accessibility and comfortable motion. No deliberate dangerous swings. Record actual build/test commands and failures separately from hardware validation.
