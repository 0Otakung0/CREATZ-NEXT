# CREATZ Next

CREATZ Next is the isolated development line for the next generation of the CREATZ Android music workspace.

## Separation rules

- Main remains the stable line; Next work stays on `next/*` branches.
- Never push to or modify `main` directly.
- Never merge Next into Main (or Main into Next) without explicit approval.
- Do not rewrite or replace Main's existing implementation as part of Next work.
- Keep the app offline-first. No paid services, API keys, or required cloud accounts.
- Never commit users' private audio, lyrics, artwork, or other personal library content.

## Starting point

The foundation branch is based on the current Demo 0.1 application snapshot (`work/demo-0.1`) so the Next line has a runnable Android shell. This is a branch starting point only; it does not merge or alter Main.

## Next architecture

New code is introduced under `com.creatz.next` and kept independent from the existing `com.creatz.music` implementation until each feature is reviewed and tested.

Initial layers:
- `domain`: platform-independent project, track, demo, and validation rules.
- `data`: local persistence and media-reference adapters.
- `ui`: Compose screens and reusable components.
- `playback`: playback/session coordination.
- `analysis`: offline key/BPM analysis interfaces and implementations.

## Local project persistence

`NextProjectStore` stores the Next release library in the dedicated Android preference file `creatz_next_projects_v1`, under the `release_library` key. It serializes release metadata, track details, lyrics, demo references, and artwork references into a versioned JSON document.

- The store never reads or writes Main's legacy `creatz/projects` preference.
- The full library is validated before a save is committed.
- A malformed or unsupported stored document returns a failure; it is not silently replaced with an empty library.
- Audio and artwork bytes are not copied into the database. Only app-managed content references are stored.
- Call `load()` and `save()` off the main thread because saving uses a synchronous commit for a clear success/failure result.

## Quality gates

- Keep domain logic free of Android dependencies.
- Preserve existing project data; migrations must be backward-compatible and tested.
- Validate build and tests in GitHub Actions before proposing integration.
- Treat estimates such as detected key/BPM as estimates and expose confidence to users.
