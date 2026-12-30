# Contributing to Axiom

Thank you for your interest in improving Axiom! This project is licensed under **GNU AGPL v3.0 or later** (`AGPL-3.0-or-later`). By submitting a contribution, you agree that it will be distributed under the same license and that existing copyright, third-party license, and attribution notices must remain intact.

Please also review our [Code of Conduct](CODE_OF_CONDUCT.md) and [Security Policy](SECURITY.md).

## Scope and focus

To make the best use of review time:

- **Welcome:** small, reproducible bug fixes, stability/performance improvements, automated tests, accessibility improvements, and accurate documentation.
- **Discuss before coding:** large new features, architectural changes, database migrations, new reader engines, or external service integrations. Open a [feature request](.github/ISSUE_TEMPLATE/feature_request.md) first to agree on design and scope.
- **Keep PRs small and focused:** each pull request should solve a single problem. Avoid mixing mass reformatting or unrelated refactors with functional changes.

## Branches and commits

1. Create a descriptive branch from `main`:
   - `feat/<short-description>`
   - `fix/<short-description>`
   - `docs/<short-description>`
   - `refactor/<short-description>`
   - `test/<short-description>`
2. Write clear, imperative commit messages (*Conventional Commits* style is recommended, e.g., `fix(reader): preserve zoom anchor on double page`).
3. **Never** commit `local.properties`, keys, tokens, `google-services.json`, personal data, books, databases, private screenshots, APKs, or build artifacts.
4. Do not push release tags (`v*`) from a PR.

## Requirements and checks before opening a PR

Local build requirements:

- **JDK 25** (CI uses Temurin 25).
- **Android SDK** Platform `37.0` and Build Tools `36.0.0`.
- **Android NDK** `27.0.12077973` and **CMake** `3.22.1`.
- Included **Gradle Wrapper** (`9.7.1`); no global Gradle installation needed.

Configure the SDK path in `local.properties` (ignored by Git) or via Android Studio SDK Manager.

Run the checks relevant to your change from the repository root:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleDebugAndroidTest
```

On Windows, use `gradlew.bat`.

### Instrumented tests on a device or emulator

Explicitly select and authorize the serial number (`SERIAL`) of the device you intend to use. Do **not** target unknown devices or run `connected...` / `install...` Gradle tasks, as they may install onto the wrong device:

```bash
adb -s SERIAL install app/build/outputs/apk/debug/app-debug.apk
adb -s SERIAL install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -s SERIAL shell am instrument -w org.readera.openreadera.test/androidx.test.runner.AndroidJUnitRunner
```

Area-specific requirements:

- **Persistence / Room:** keep or update schemas in `app/schemas/` and add non-destructive migration tests.
- **Native code (C++/JNI/`libmobi`):** verify compatibility with NDK `27.0.12077973` / CMake `3.22.1` and conversion tests.
- **UI (Compose):** attach synthetic before-and-after screenshots (no private books, accounts, or notification bars containing personal data).
- **Licenses:** do not remove or modify notices for `libmobi`, `miniz`, or the Google Translate attribution badge.

## Use of AI tools

Using AI assistants as an aid is allowed, but the PR author is **fully responsible** for the submitted code:

- Briefly note in the PR description if AI assistance was used.
- Review, understand, and manually test every generated line before submitting.
- Do not submit large, unverified AI-generated PRs.

## Pull request process

1. Fill out the PR template explaining **what** changed, **why**, **how it was tested**, and any **known risks or limitations**.
2. Link the related issue (`Closes #123` where applicable).
3. Include a summary of the checks you ran and explain any skipped tests.
4. Wait for **CI to pass** and maintainer review before merging.

## Security and privacy reports

Do not post vulnerabilities, credentials, books, private screenshots, or databases in public issues or PRs. Follow the private reporting process in [SECURITY.md](SECURITY.md).
