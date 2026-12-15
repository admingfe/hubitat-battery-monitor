---
name: reference_hubitat_dark_theme_colours
description: The hub UI has a dark theme that draws app text white; an opaque light background (pastel row, notice box) makes that text unreadable - use translucent rgba tints and the theme's text colour
metadata:
  type: reference
---

Seen 2026-12-14 on firmware 2.5.3.149: the Battery page's problem rows used `#fde8e8` / `#fff4d6` backgrounds. In the dark theme the text is white, so those rows were near-unreadable.

**How to apply:** never set an opaque light `background` in app page HTML. Use a translucent tint (`rgba(229,57,53,0.25)` red, `rgba(245,158,11,0.25)` amber, `rgba(46,125,50,0.2)` green), leave the text colour to the theme, and add a second cue (coloured edge, bold text). Borders: `rgba(128,128,128,0.3)`. A test asserts no `background:#hex` on the main page.

Fixed the same way in the sibling apps on 2026-12-14 (lock manager 0.7.7, shade manager 0.7.4); each app has a source-scan test that fails on `background:#hex`, the old pastel hexes and `color:#b00` (too dark on the dark page; use `#e53935`).
