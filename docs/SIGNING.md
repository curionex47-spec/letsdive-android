# LETSDIVE stable signing (Phase 13.3)

## Why updates used to conflict

Every APK before this phase was signed with Android's ephemeral debug
key, which was regenerated between build environments. Verified
certificate SHA-256 fingerprints differed per version (1.1 `2072b3f4…`,
1.2 `c32c260b…`, 1.3 `3d89a506…`, 1.4.0/1.4.2 `5cbdf9f4…`). Android
refuses to install an update whose certificate differs from the
installed app — that is the "conflicting" error, and no app code can
bypass it.

## The fix: one permanent key

From **v1.4.2-phase13 (versionCode 17)** onward, BOTH debug and release
builds are signed with one persistent keystore:

- Certificate DN: `CN=LETSDIVE, O=LETSDIVE, C=IN`
- **Certificate SHA-256:
  `c7e67f52de31d140e6030d96dd2a9bc43e06ba8ddfe2de9c330cd75175d286f8`**
  (public fingerprint — safe to share; verify any LETSDIVE APK with
  `apksigner verify --print-certs <apk>`)
- RSA 4096, validity 10,000 days.

Every future build signed with this key installs **over** the previous
one with no conflict and no data loss (tasks, keys, settings, memory
survive; Room migrations are additive).

## One-time step for the owner (unavoidable)

The currently installed build has a different (debug) certificate, so
this first stable-signed build cannot update over it. Android rule, no
workaround:

1. In the old app: Memory tab → Export backup (keep the file safe).
   API keys are never in backups — you will re-enter them.
2. Uninstall the old LETSDIVE.
3. Install v1.4.2-phase13 (versionCode 17) or later.
4. Restore the backup if wanted; re-enter provider keys (Test first,
   then Save).
5. From now on, every update installs over the top. Never uninstall
   again for an update.

## Where the key lives (never in git)

- Keystore: `~/workspace/letsdive-signing/letsdive-release.keystore`
  (outside this repository, mode 600)
- Passwords: `~/workspace/letsdive-signing/signing.properties`
  (mode 600, never printed or committed)
- `.gitignore` also covers `*.keystore`, `*.jks`, `keystore.properties`.

`app/build.gradle.kts` resolves the properties file from
`-PletsdiveSigningProperties=<path>`, else env
`LETSDIVE_SIGNING_PROPERTIES`, else `../letsdive-signing/signing.properties`
relative to the project root.

**Build guard:** `assembleRelease` FAILS if the signing properties are
missing (no silent unsigned/differently-signed release). Debug builds
warn loudly and fall back to the ephemeral debug key — such APKs will
not update over stable-signed installs, so never ship one to the owner.

## Backup the keystore — losing it loses the update path

If the keystore or its password is lost, no future build can ever
update over installs signed with it; users would have to uninstall
(data loss) again. Back up `letsdive-signing/` offline in two places.
Never commit it, never send it in chat, never put it in the repo.

## CI note

GitHub Actions (once the owner adds the workflow) must receive the
keystore + passwords as encrypted repository secrets, decoded at build
time into a path passed via `LETSDIVE_SIGNING_PROPERTIES`. Never commit
the keystore or passwords to the repository, even privately.
