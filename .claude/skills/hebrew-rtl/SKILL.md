---
name: hebrew-rtl
description: Use when building or styling any Hebrew web page, component, or email (HTML/CSS/JSX). Enforces correct RTL layout, logical CSS properties, Hebrew fonts, flipped directional icons, and bidi isolation for numbers, prices, and URLs.
---

# Hebrew & RTL Rules

- Always set `<html lang="he" dir="rtl">`.
- Use CSS logical properties only (`margin-inline-start`, `padding-inline-end`, `text-align: start`, `inset-inline-start`) — never hardcoded `left` / `right`.
- Use Hebrew-first Google Fonts: **Heebo**, **Assistant**, **Rubik**, or **Frank Ruhl Libre** (for editorial/display headings). Never rely on Inter, Roboto, or Arial for Hebrew text.
- Flip directional icons/arrows (e.g., chevrons, back/next) to match RTL flow.
- Keep phone numbers, prices, URLs, and Latin brand names wrapped in `dir="ltr"` / `unicode-bidi: isolate` when mixed inside Hebrew sentences.
- Skip `text-transform: uppercase` and heavy letter-spacing on Hebrew text.
