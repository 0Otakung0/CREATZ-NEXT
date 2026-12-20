# CREATZ NEXT — Rust Migration

CREATZ NEXT is moving toward a Rust-first architecture while retaining Android platform adapters until parity is proven.

## Current foundations

- `rust/creatz-core`: platform-independent project models and validation.
- `rust/creatz-audio`: bounded 32-slice RMS analysis and JNI entry point.
- Android Gradle packages the Rust `arm64-v8a` shared library through `cargo-ndk`.
- Kotlin owns UI and Android lifecycle; Media3 remains the playback host for now.

## Migration sequence

1. Rust workspace, domain tests, and CI.
2. Rust audio DSP + JNI packaging (current stage; JNI wrapper is available but PCM playback path is not switched yet).
3. Compare Rust and Kotlin visualizer outputs, benchmark allocations/CPU, then switch the PCM processor behind a safe fallback.
4. Port Key/BPM analysis and validate against the existing BeatWeave result contract.
5. Port remaining business logic and remove Kotlin duplicates only after parity tests.

## Constraints

- Do not modify or merge into CREATZ Main.
- Preserve playback, project data, and user-facing behavior.
- No paid services or API keys.
- Keep audio buffers bounded; target 4 GB RAM Android devices.
- Android builds require Rust stable, the `aarch64-linux-android` target, Android NDK, and `cargo-ndk`.
