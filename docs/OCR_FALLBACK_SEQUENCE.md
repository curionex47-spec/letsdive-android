# OCR Fallback Sequence

ML Kit on-device (not bundled) → on-device OCR (not bundled) →
local document parsers (working) → OCR.space (REST adapter built,
free-with-limits) → Google Vision (registry-only).
Private documents stay local unless the owner authorises cloud OCR
(toggle in Provider Center, default OFF).
