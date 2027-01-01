## Project Overview

Raven is an audiobook player and e-book reader. The KMP branch includes Android and Apple sources. The main branch preserves the earlier Android player.

## Architecture

The project architecture and gradle module structure is defined in [the Architecture Docs](docs/architecture.md)

## Commands

- Assemble the app: `./gradlew :app:assemblePlayDebug`
- Run all tests `./gradlew voiceUnitTest`
- Run tests of a module: `./gradlew :<moduleName>:testDebugUnitTest`
- Create and register a new gradle module: `./scripts/new_module.main.kts :features:<name>`

## Testing Conventions

- For Compose view state tests, use Molecule + Turbine. Minimal pattern:
  ```kotlin
  backgroundScope.launchMolecule(RecompositionMode.Immediate) {
    viewModel.viewState()
  }.test {
    awaitItem()
  }
  ```
- Prefer lightweight in-memory fakes (e.g., `MemoryFeatureFlag`, `MemoryDataStore`) over mocks when available

## Information Lookup

- Project Dependencies are declared in `gradle/libs.versions.toml`
- Get an overview of all current modules from the `settings.gradle.kts` file

## Code Style

* Ignore formatting, this is done by ktlint
* Prefer small functions and clear identifiers
* Minimal inline comments

## Minimal Code Documentation

* **Self‑Describing Code**
  * Clear, concise names; one purpose per function/variable.
* **Comment Only “Why”**
  * Don’t explain “what” or “how.” Refactor if unclear.
  * Use comments solely for rationale, workarounds, non‑obvious side‑effects.
* **KDoc Sparingly**
  * Public API: only when names and signatures don’t fully convey behavior or contracts.
* **Tests as Documentation**
  * Write descriptive tests illustrating usage and edge cases.
* **Continuous Pruning**
  * Remove or update any comments that outlive their usefulness.

## Library privacy

Use generated, synthetic fixtures in an isolated library for development and testing. Never capture a personal library in screenshots or recordings. Keep personal book files, names, covers, paths, excerpts, derived audio and other identifying references out of examples, test data, logs, Git history and issue or PR content. Run the public-file check before publishing.
