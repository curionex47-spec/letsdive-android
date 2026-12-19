# Android permissions — purpose, behaviour, revocation

Last updated: 2026-12-19 (Phase 2). Rule (spec §4.2): request only what
an enabled feature needs, explain before asking, re-check grant state
live, and keep the app fully usable when access is denied or revoked.

## Declared in this build

| Permission | Why | How granted | If denied/revoked |
|---|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Draw the tiny floating icon, its compact control surface and the separate cursor layer over other apps (§2.9E/F) | Special app access: owner enables "Display over other apps" for LETSDIVE in Android Settings, reached via `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` after in-app education. No runtime dialog exists for this. | Icon/cursor never appear; Settings shows the waiting state with a route back to Android Settings; every other feature works. If revoked while running, the service detects it (live `Settings.canDrawOverlays` checks) and stops itself. |
| `FOREGROUND_SERVICE` | Host the floating assistant in a user-started foreground service so Android does not kill it while the icon is visible | Manifest declaration; service starts only when the owner enables the icon (or on app launch if they left it enabled and the overlay grant still holds) | n/a (install-time). Stopping from Settings, the panel or the notification ends the service immediately. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Required type permission for `foregroundServiceType="specialUse"` when targeting Android 14+ / targetSdk 36; no narrower type covers a user-enabled assistant overlay. Subtype explanation is declared in the manifest property. | Manifest declaration | n/a (install-time). |
| `POST_NOTIFICATIONS` | Show the ongoing foreground-service notification with Pause/Resume and Stop while the icon is on screen | Runtime request (Android 13+) at the moment the owner enables the icon, with the reason stated in Settings copy | Icon still works; Android may hide the ongoing notification from the drawer (it remains in the foreground-service task manager). Pause/Stop stay available in the panel and Settings. |

Plus the AndroidX signature permission
`app.letsdive.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, added by
AndroidX libraries; it grants nothing to other apps.

## Deliberately NOT declared yet

- `INTERNET` — no network calls in this build; providers arrive in
  Phase 5 with the Zero-Spend Firewall in front of them.
- Accessibility service — Phase 3, with its own education and disclosure.
  Until then LETSDIVE cannot read or tap other apps, and says so in-app.
- MediaProjection / screen capture — Phase 4, per-session Android consent.
- Microphone — voice is optional and later; silent mode is the default.
- Broad storage — the Storage Access Framework document picker grants
  access only to files the owner chooses.

## Owner controls (all real, all immediate)

- Settings → Floating assistant: enable/disable, global pause, icon
  size (40-64 dp), opacity (35-100%), cursor on/off, global stop.
- Floating panel: Pause/Resume, Open app, Collapse, Test cursor (demo),
  Stop.
- Ongoing notification: Pause/Resume, Stop.
- Android Settings → Apps → LETSDIVE → "Display over other apps": revoke
  at any time; LETSDIVE detects the loss and stops the overlay service.
- Position: drag the icon; it docks to the nearest edge and the position
  (edge + vertical fraction) persists across rotation and restart.
