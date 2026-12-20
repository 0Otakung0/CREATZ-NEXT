# CREATZ NEXT — Rust Migration Plan

## Target architecture

CREATZ NEXT is moving to a Rust-first architecture. Rust will own platform-independent application logic and performance-sensitive DSP. Android remains a thin platform host during migration.

- `rust/creatz-core`: domain models and validation, with no Android dependencies.
- Planned `rust/creatz-audio`: PCM analysis, visualizer signal processing, and later key/tempo analysis.
- Planned JNI boundary: a narrow, versioned interface between Rust and Android.
- Kotlin/Jetpack Compose: UI and Android lifecycle integration.
- Media3: playback/session integration remains in the Android layer until a replacement is proven stable.

## Migration sequence

1. Establish Rust workspace, tests, and CI (current step).
2. Port project/domain models and validation; compare behavior against Kotlin tests.
3. Port audio-level analysis and visualizer signal processing, preserving PCM passthrough and playback behavior.
4. Add Android NDK/JNI packaging and test on arm64 devices.
5. Port Key/BPM analysis behind the same result contract and benchmark accuracy, CPU, memory, and latency.
6. Remove superseded Kotlin business logic only after parity tests pass.

## Constraints

- Do not modify the CREATZ Main repository or merge between repositories.
- Preserve current app playback and existing user data formats.
- No paid services or API keys.
- Keep allocations bounded and avoid unbounded audio buffers; target low-memory Android devices (4 GB RAM).
- A Rust module passing unit tests does not mean the Android app is already fully rewritten. Each migration stage must build and be validated before replacing the old implementation.
