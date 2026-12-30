# Security Policy

## Supported versions

| Version | Supported |
| ------- | --------- |
| 1.5.x   | ✅        |
| < 1.5   | ❌        |

## Reporting a vulnerability

Please do **not** open a public issue for a security problem. Use GitHub's
private vulnerability reporting for this repository (Security tab →
"Report a vulnerability") so the issue can be fixed before details are
public. Include steps to reproduce and the app version.

## Security model in brief

- API keys are entered in-app only, stored encrypted via the Android
  Keystore, never logged and never included in backups, exports, memory
  or learning data.
- All network traffic is HTTPS (cleartext disabled app-wide). Built-in
  providers are pinned to official hosts; a custom provider key is sent
  only to the exact host the user entered, and redirects are not followed
  when probing it.
- Cloud backup and device transfer are disabled for app data
  (`allowBackup=false`); backup is an explicit, checksum-verified export.
- Password fields are redacted at capture and never acted on. Screen
  frames are captured only inside a user-consented MediaProjection
  session and sent to a vision provider only when the accessibility tree
  is too thin to ground a target; password screens are refused.
- Imported skills and plugins are untrusted: ZIP/GitHub imports are
  inspected (path traversal, archive bombs, executables, licence) and
  quarantined until the user explicitly trusts them. Executable plugin
  code is not run — plugins are declarative only.
- The agent never bypasses Android permissions, MFA, biometrics, CAPTCHA
  or app security, and never sends passwords, OTPs or payment details to
  a model. External sends, posts, payments and deletes require a review
  card first.

Full detail: `docs/SECURITY_MODEL.md` and `docs/ANDROID_PERMISSIONS.md`.
