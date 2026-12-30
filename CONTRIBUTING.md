# Contributing to LETSDIVE

Thanks for your interest. LETSDIVE is a young project, and careful,
evidence-based contributions are very welcome.

## Ground rules

- **No fake functionality.** If a feature cannot work yet, it must say so
  plainly in the UI and in the docs. Placeholder skills, invented provider
  quotas and silent no-ops will not be merged.
- **Zero-spend by design.** Auto-routing may only use verified-free models.
  Never add a paid or unverified route to automatic fallback.
- **Keys stay on the device.** API keys are entered in the app, stored in
  the Android Keystore, and never logged, committed or sent anywhere except
  the provider host the user configured.
- **Safety gates are not optional.** Review cards before external
  sends/payments/deletes, password-field redaction, and the refusal /
  cancellation rules must not be weakened.
- **Honest status.** Mark device-only behaviour as NOT RUN until it has
  actually run on a device. Passing unit tests is not a device pass.

## Development setup

Requirements: JDK 17, Android SDK platform 36, build-tools 35.0.0.

```bash
./gradlew testDebugUnitTest lintDebug assembleDebug
```

Release builds require the project's stable signing key (see
`docs/SIGNING.md`); contributors should build the debug variant, which
falls back to a local debug key when signing properties are absent. Such
APKs will not update over official releases — that is expected.

## Pull requests

1. Keep changes focused; one concern per PR.
2. Add or update unit tests for logic changes. The suite must stay green
   and lint must stay at zero errors.
3. Update `CHANGELOG.md` and any affected docs in the same PR.
4. Describe what you verified, and what remains NOT RUN (device, live
   provider calls), in the PR description.

## Reporting bugs

Use the issue templates. A short screen recording of the exact failure is
worth more than a long description — it shows timing, the cursor, and what
the agent actually did.
