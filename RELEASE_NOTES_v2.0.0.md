# LETSDIVE v2.0.0 — Glass, Command Mode, Task-Complete Call

You give the assignment once. LETSDIVE owns the process — and now
it calls you when it's done, so you can ask what happened.

## What's new

- **Task-complete call.** When a task finishes — or honestly
  cannot — LETSDIVE rings like an incoming call: full-screen
  where Android allows it, a banner where it doesn't. **Answer**
  to talk about what it did and didn't do, grounded in the real
  task summary, steps and journal — nothing invented, and it says
  so when something isn't recorded. Voice uses Deepgram when
  connected, falls back to this phone, and you can barge in by
  speaking; typing always works. **Decline**, or **Snooze**
  5 minutes. In Quiet mode you get a silent banner instead by
  default; Settings lets you turn the call off, or ring even in
  Quiet mode. Stopping a task yourself never rings.
- **Intelligent command mode.** Commands are routed on the phone
  first: stop, pause, progress and clear open/search/play shapes
  act instantly with no AI wait; only open-ended work waits for a
  model. The measured routing time is shown, and the pill and
  Home show command-mode state. The screen just read is reused
  only for a split second when nothing changed — stale screens
  are always re-read before a tap.
- **Frosted glass, smooth motion.** Translucent glass over a calm
  colour mesh, spring motion on every surface, reduced-motion
  respected, and a static fallback that keeps low-RAM and older
  phones smooth. Light theme included.
- **Shortcut arc.** Tap the mode word on the pill: Ask screen,
  Talk, Type, Progress and Hide fan out as frosted chips.
- **Steadier taps.** Stale, covered or ambiguous targets are
  refused or re-read instead of guess-tapped; pressing Stop
  cancels anything queued behind it.
- **Phone check + Used today.** Live checks for the permissions
  LETSDIVE needs, and a real usage ledger for today — reported
  and estimated numbers labelled, cost never invented.
- **4 seeing routes, auto-switching.** Accessibility tree normally;
  when a step needs a real look, live vision on the background
  virtual screen turns on by itself, then back to the tree — no
  manual screen sharing, no interruption, repeatable. Optional
  Shizuku helper powers the virtual screen; auto fallback + retry
  across provider, voice, seeing route and tap method.
- **Mic: tap once.** Listening stays open for the whole command,
  with the repeated mic-opening beep fixed.
- **Permissions checklist.** Guided, live-detected, deep-linked,
  plain words, graceful if you refuse any row.
- Everything from v1.7.0 stays: seamless tap ladder, No-Cursor /
  Cursor modes, optional Shizuku helper (off by default), model
  team, Deepgram Quiet/Voice, no request limiter, zero-spend.

## Install

Download the APK below (Android 8.0+, signed with the same
permanent key). Updates over the previous version in place; data
and keys preserved. For the full-screen task call, Android 14+
may ask you to allow full-screen notifications for LETSDIVE —
Settings in the app links to the right Android screen; without
it you still get a banner.

## Verification

525 unit tests passing, lint 0 errors, signed release APK (2,048,908 bytes, SHA-256 `1300844b788f4537770cd0c51fde5ef639bb107c09dd3d8b776ffabd4cf60532`, certificate `c7e67f52…f8` — same permanent key, updates in place). Device behaviour — including the task-complete call ringing, the glass UI feel, and the YouTube Search retest, virtual background screen and mic fix — is NOT RUN yet and is validated by the owner on real hardware; please report issues.

MIT licensed. Third-party attribution is in NOTICE.
