# CREATZ NEXT — Rust Migration

CREATZ NEXT is moving toward a Rust-first architecture while retaining Android platform adapters until parity is proven.

## Current foundations

- `rust/creatz-core`: platform-independent project models, validation, CRUD, and atomic project-file persistence.
- `rust/creatz-audio`: bounded 32-slice RMS analysis and JNI entry point.
- Android Gradle packages the Rust `arm64-v8a` shared library through `cargo-ndk`.
- Project libraries are loaded and saved by Rust in the app-private `files/creatz_next/projects.json` file; the old SharedPreferences JSON is retained as a migration/recovery mirror.
- Kotlin owns UI and Android lifecycle; Media3 remains the playback host for now.

## Migration sequence

1. Rust workspace, domain tests, and CI.
2. Rust audio DSP + JNI packaging (current stage; JNI wrapper is available but PCM playback path is not switched yet).
3. Compare Rust and Kotlin visualizer outputs, benchmark allocations/CPU, then switch the PCM processor behind a safe fallback.
4. Port Key/BPM analysis and validate against the existing BeatWeave result contract.
5. Port remaining business logic and remove Kotlin duplicates only after parity tests.

## Project storage status

- Rust reads and normalizes the project JSON with a 4 MiB input limit.
- Saves use a same-directory temporary file, `sync_all`, and atomic rename so a failed write does not replace the previous valid library.
- A missing Rust file triggers a one-time import from the legacy SharedPreferences value.
- Kotlin retains a compatibility mirror and falls back to it when the native library or Rust file storage is unavailable. The authority marker is only enabled after a successful Rust save.
- Unit tests cover legacy ID normalization, read/write round trips, missing files, and preservation of the previous file after malformed input.

## Constraints

- Do not modify or merge into CREATZ Main.
- Preserve playback, project data, and user-facing behavior.
- No paid services or API keys.
- Keep audio buffers bounded; target 4 GB RAM Android devices.
- Android builds require Rust stable, the `aarch64-linux-android` target, Android NDK, and `cargo-ndk`.
