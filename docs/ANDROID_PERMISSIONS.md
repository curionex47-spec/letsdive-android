# Android permissions — purpose, behaviour, revocation

Last updated: 2026-12-19 (1.0.0-rc1, Phase 9 audit). Rule (spec §4.2): request only what
an enabled feature needs, explain before asking, re-check grant state
live, and keep the app fully usable when access is denied or revoked.

## Declared in this build

| Permission | Why | How granted | If denied/revoked |
|---|---|---|---|
| `SYSTEM_ALERT_WINDOW` | Draw the tiny floating icon, its compact control surface and the separate cursor layer over other apps (§2.9E/F) | Special app access: owner enables "Display over other apps" for LETSDIVE in Android Settings, reached via `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` after in-app education. No runtime dialog exists for this. | Icon/cursor never appear; Settings shows the waiting state with a route back to Android Settings; every other feature works. If revoked while running, the service detects it (live `Settings.canDrawOverlays` checks) and stops itself. |
| `FOREGROUND_SERVICE` | Host the floating assistant in a user-started foreground service so Android does not kill it while the icon is visible | Manifest declaration; service starts only when the owner enables the icon (or on app launch if they left it enabled and the overlay grant still holds) | n/a (install-time). Stopping from Settings, the panel or the notification ends the service immediately. |
| `FOREGROUND_SERVICE_SPECIAL_USE` | Required type permission for `foregroundServiceType="specialUse"` when targeting Android 14+ / targetSdk 36; no narrower type covers a user-enabled assistant overlay. Subtype explanation is declared in the manifest property. | Manifest declaration | n/a (install-time). |
| `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Required type permission for the `mediaProjection` foreground service that hosts a consented screen-capture session on Android 14+ / targetSdk 36 (§4.2, Phase 4) | Manifest declaration; the service itself starts only after the owner grants Android's per-session screen-capture consent | n/a (install-time). No consent = no service, no capture. |
| `INTERNET` | HTTPS calls to pinned official provider hosts only (`openrouter.ai`; `api.groq.com` adapter present but firewall-blocked until verified), with the owner's own free API key, behind the Zero-Spend Firewall pre-flight on every request (Phase 5). Cleartext disabled app-wide (`usesCleartextTraffic=false` + network security config); redirects with auth headers are refused; Phase 13: one downscaled frame may go to the owner's keyed vision provider while sharing is active and the tree is empty (never password screens, never stored). Semantic screen summaries go to the provider only while an agent task runs. | Manifest declaration; no call happens until the owner saves a key in Provider Center and runs a test/task | Revoke by deleting the key in Provider Center and/or in the provider console; quota exhaustion pauses work — there is no paid fallback. |
| `RECEIVE_BOOT_COMPLETED` | Auto-resume interrupted RUNNING agent/project tasks after reboot or app update (owner directive, Phase 7). Owner-paused/stopped tasks never auto-resume; tasks older than the configurable window (default 24 h) are marked stale and notified. Android 12+ background FGS restrictions may block direct restart — then a high-priority 'Tap to resume task' notification is posted instead. | Manifest declaration; receivers only evaluate the persisted checkpoint and grants | Force-stop blocks this (and every auto-start) until manual launch — Android rule, documented honestly; auto-resume then fires on launch. Disable via auto-resume setting. |
| `USE_FULL_SCREEN_INTENT` | Task-complete call (v2): show the incoming-call style screen when a task finishes, with Answer/Decline/Snooze | Manifest declaration; Android 14+ may require the owner to grant it in Android Settings (in-app Settings links there). LETSDIVE checks `canUseFullScreenIntent()` live. | Silent/head-up banner instead of full-screen; Answer still opens the same conversation. Setting can turn the call off; Quiet mode defaults to silent banner. |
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
or journalled, and password fields are never acted on. Semantic screen
summaries are sent to the owner's verified-free provider only while an
agent task runs; Phase 13 vision-grounding frame exception as above.

Screen capture (Phase 4) uses MediaProjection, which is not a manifest
permission: Android shows its own consent dialog for **every** session
(the token is single-use), the owner chooses what to share, and LETSDIVE
shows education before that dialog explaining exactly what is captured
(downscaled frames), where they go (device memory; one frame may go
to the owner's keyed vision provider while sharing, only when the
screen has no readable controls — Phase 13), and how to stop (in-app
Stop or the ongoing notification's Stop action, in addition to Android's
own indicators). Idle sampling is zero; live sampling is off by default
and rate-capped. Saving one frame to app-private storage is an explicit
owner action, refused automatically when a password field is present,
and deletable in-app. If Android ends the session (revocation,
single-app share ended), LETSDIVE reports EXPIRED honestly and requires
fresh consent; it never restarts capture silently.

Plus the AndroidX signature permission
`app.letsdive.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`, added by
AndroidX libraries; it grants nothing to other apps.

## Deliberately NOT declared yet

- (Phase 11: microphone is declared — see below.)
- Broad storage — the Storage Access Framework document picker grants
  access only to files the owner chooses.

## Microphone (Phase 11)

`RECORD_AUDIO` is declared for voice-in. Education is shown before
Android asks; listening happens only while the owner taps the mic and
speaks (pill or Home), partial words show live, no audio is stored,
and Quiet mode is the default. Revoke any time in Android Settings;
typing keeps working fully.

## Owner controls (all real, all immediate)

- Settings → Floating assistant: enable/disable, global pause, icon
  size (40-64 dp), opacity (35-100%), cursor on/off, global stop.
- Floating panel: Pause/Resume, Open app, Collapse, Demo sequence,
  Freehand draw, Control pill, Test cursor (demo), Stop.
- Control pill: mic (speak a task), Ask composer, Pause/Resume, red
  Stop (removes the pill; bring back via notification/Home/Settings).
- Settings → AI providers: save/delete keys; Settings → Voice: mode +
  Speak replies; Settings → Advanced: checks, timings, what I did.
- Ongoing notification: Pause/Resume, Stop.
- Android Settings → Apps → LETSDIVE → "Display over other apps": revoke
  at any time; LETSDIVE detects the loss and stops the overlay service.
- Settings → Screen observation & diagnostics: start/stop capture
  sessions, capture one frame, toggle adaptive sampling, save/delete a
  saved frame, clear diagnostics.
- Android Settings → Accessibility → LETSDIVE automation: turn off at any
  time; LETSDIVE detects the loss live and stops automating. The action
  journal (Settings → Action journal) shows every attempt, including
  refusals, with risk level and verification result.
- Position: drag the icon; it docks to the nearest edge and the position
  (edge + vertical fraction) persists across rotation and restart.

Phase 9: battery guidance (Settings → Reliability) declares **no**
battery-exemption permission and never requests exemption directly; it
opens Android's battery-optimisation settings list for the owner to
decide. Cloud backup/device transfer are disabled
(`allowBackup=false`); see docs/RELEASE.md.


## Optional Shizuku helper (v1.7.0)

LETSDIVE declares the Shizuku provider
(`rikka.shizuku.ShizukuProvider`, authority
`${applicationId}.shizuku`, protected by
`INTERACT_ACROSS_USERS_FULL`) and package visibility for
`moe.shizuku.privileged.api` so the setup card can tell whether
Shizuku is installed. That is all: no new Android permission is
requested. The helper is **off by default**; it only runs when the
owner installs Shizuku themselves, starts it (wireless debugging),
turns the helper on in LETSDIVE Settings, and grants LETSDIVE in
Shizuku's own dialog. It then exposes fixed primitives only
(tap/long-press/swipe/allowlisted keys/screenshot/app launch) over
AIDL — no shell commands, no text injection, no settings changes,
never on password/OTP/CAPTCHA/security screens. LETSDIVE never
starts Shizuku, grants itself permissions, or enables accessibility.
Turning the helper off, stopping Shizuku, or revoking LETSDIVE in
Shizuku returns tapping to the normal accessibility path silently.

## Guided checklist (v2.0.0 final)
Onboarding checklist detects live grants and deep-links each flow,
plain words, skip-any, degrade gracefully: overlay (pill/cursor),
accessibility (read/tap, passwords never read), notifications
(pause/stop), microphone tap-once talk (typing fallback),
screen capture per-session only, default assistant role (optional,
RoleManager request / default-apps settings), battery unrestricted
(optional, long tasks). Least-privilege: no contacts/SMS/location/
storage/call-log permissions are declared; features needing them
are not present. FOREGROUND_SERVICE_MICROPHONE is declared for
voice while the pill foreground service runs (Android 14+ type).
