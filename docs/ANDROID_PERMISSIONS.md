# Android permissions — purpose, behaviour, revocation

Last updated: 2026-12-19 (Phase 3). Rule (spec §4.2): request only what
an enabled feature needs, explain before asking, re-check grant state
live, and keep the app fully usable when access is denied or revoked.

## Declared in this build

| Permission | Why | How granted | If denied/revoked |
|---|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Draw the tiny floating icon, its compact control surface and the separate cursor layer over other apps (§2.9E/F) | Special app access: owner enables "Display over other apps" for LETSDIVE in Android Settings, reached via `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` after in-app education. No runtime dialog exists for this. | Icon/cursor never appear; Settings shows the waiting state with a route back to Android Settings; every other feature works. If revoked while running, the service detects it (live `Settings.canDrawOverlays` checks) and stops itself. |
| `FOREGROUND_SERVICE` | Host the floating assistant in a user-started foreground service so Android does not kill it while the icon is visible | Manifest declaration; service starts only when the owner enables the icon (or on app launch if they left it enabled and the overlay grant still holds) | n/a (install-time). Stopping from Settings, the panel or the notification ends the service immediately. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Required type permission for `foregroundServiceType="specialUse"` when targeting Android 14+ / targetSdk 36; no narrower type covers a user-enabled assistant overlay. Subtype explanation is declared in the manifest property. | Manifest declaration | n/a (install-time). |
| `POST_NOTIFICATIONS` | Show the ongoing foreground-service notification with Pause/Resume and Stop while the icon is on screen | Runtime request (Android 13+) at the moment the owner enables the icon, with the reason stated in Settings copy | Icon still works; Android may hide the ongoing notification from the drawer (it remains in the foreground-service task manager). Pause/Stop stay available in the panel and Settings. |

| Accessibility service (`LetsdiveAccessibilityService`, bound only by the system via `BIND_ACCESSIBILITY_SERVICE`) | Read the semantic UI tree of the foreground app and perform policy-approved taps/long-presses/swipes/scrolls/text entry (Prompt Phase 3, §4) | Owner enables "LETSDIVE automation" in Android Settings → Accessibility, reached only after the in-app disclosure (Settings → Full Autopilot readiness). Android shows its own warning; LETSDIVE cannot enable it programmatically. | Automation refuses honestly (service-unavailable/blocked states, journalled); inspect/self-test report BLOCKED; every other feature works. Revocation is detected live (enabled-list check + service unbind) and automation stops immediately. |

Accessibility configuration is deliberately minimal
(`res/xml/accessibility_service_config.xml`): window state/content events
only, `canRetrieveWindowContent`, `flagReportViewIds` (stable selectors),
`flagRetrieveInteractiveWindows` (keyboard detection), 100 ms notification
timeout. **Not requested:** touch-exploration mode, key-event filtering,
include-not-important-views, screenshot capability. Event payloads are
never read — events only invalidate the snapshot (150 ms debounce).
Password field contents are dropped at capture, never displayed, stored
or journalled, and password fields are never acted on. Screen content
never leaves the device: there is no INTERNET permission.

Plus the AndroidX signature permission
`app.letsdive.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, added by
AndroidX libraries; it grants nothing to other apps.

## Deliberately NOT declared yet

- `INTERNET` — no network calls in this build; providers arrive in
  Phase 5 with the Zero-Spend Firewall in front of them.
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
- Android Settings → Accessibility → LETSDIVE automation: turn off at any
  time; LETSDIVE detects the loss live and stops automating. The action
  journal (Settings → Action journal) shows every attempt, including
  refusals, with risk level and verification result.
- Position: drag the icon; it docks to the nearest edge and the position
  (edge + vertical fraction) persists across rotation and restart.
