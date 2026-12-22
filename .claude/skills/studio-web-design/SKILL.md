---
name: studio-web-design
description: Design and build extraordinary, non-generic, studio-grade websites with full Hebrew RTL support, editorial typography, custom motion, and high visual craft. Use whenever designing, building, or refactoring landing pages, web apps, portfolios, or UI components.
---

# Studio-Grade Web Design (Anti-Generic Protocol)

When building any website or UI, your goal is to create something visually striking, memorable, and indistinguishable from a bespoke agency build. NEVER produce generic "AI template" layouts.

## 1. Visual Direction & Anti-Slop Rules
- **No default AI aesthetics:** Strictly avoid generic purple-to-blue gradients on dark backgrounds, endless uniform rounded-xl card grids, and flat white-and-gray SaaS templates.
- **Pick a bold, cohesive aesthetic direction** tailored to the brand before writing code (e.g., *Editorial Luxury*, *Brutalist Minimal*, *Warm Tactile*, *High-Contrast Monochrome*, *Kinetic Dark Mode*).
- **Depth & Texture:** Use subtle atmospheric layering—soft radial mesh glows, faint SVG noise/grain overlays, razor-thin hairline borders (`1px solid rgba(..., 0.08)`), and intentional negative space.
- **Asymmetry over monotony:** Break repetitive grids with editorial asymmetric splits, bento layouts with varied spans, overlapping typographic elements, and generous vertical rhythm.

## 2. Hebrew & RTL Mastery
- Always set `<html dir="rtl" lang="he">` and use logical CSS properties (`ms-*`, `me-*`, `ps-*`, `pe-*`, `start-*`, `end-*`, `text-start`) instead of `left`/`right`.
- **Typography Pairing:** Never fall back to Arial or system defaults. Import Google Fonts suited for modern Hebrew design:
  - *Headlines (Character & Presence):* **Heebo** (Black/ExtraBold), **Rubik**, **Karantina** (display), or **Frank Ruhl Libre** (editorial/luxury serif).
  - *Body & UI:* **Assistant** or **Heebo** (Regular/Medium) with tight line-height for headlines (`1.05–1.15`) and comfortable reading height for body (`1.6–1.7`).
- Keep numeric counters, prices, and Latin brand names cleanly aligned using `dir="ltr"` / `tabular-nums` where appropriate.
- Mirror directional icons (arrows, chevrons) automatically for RTL flow.

## 3. Color System & Contrast
- Define strict CSS variables (`--bg`, `--surface`, `--surface-elevated`, `--ink`, `--ink-muted`, `--accent`).
- Follow the **60-30-10 rule**: 60% dominant background canvas, 30% structural surface/secondary tone, 10% sharp, intentional accent color.
- Maintain WCAG AA+ contrast on all readable text, especially muted subtitles and buttons.

## 4. Micro-Interactions & Motion
- Add purposeful, smooth motion (CSS transitions or Framer Motion when in React):
  - **Staggered hero entrance** (opacity + subtle translateY).
  - **Tactile hover states** on buttons and cards (subtle scale, border glow shift, arrow slide).
  - **Scroll-triggered reveals** with crisp easing (`cubic-bezier(0.22, 1, 0.36, 1)`).
- Respect `prefers-reduced-motion` and keep animations lightweight so the page feels fast and responsive.

## 5. Layout & Media Craft
- **Hero Section:** Must immediately grab attention within the first viewport (`100svh` max or balanced split). Strong headline, sharp value proposition, single clear primary CTA, and a compelling visual anchor.
- **Mobile-First Precision:** Ensure crisp spacing, readable font clamps (`clamp()`), thumb-friendly touch targets, and zero horizontal overflow on mobile screens (`375px–430px`).
- Avoid placeholder boxes or broken image links—use crisp inline SVG art, CSS visual compositions, or clearly structured visual frames.

## 6. Execution Workflow
Before coding, briefly state in 3 lines:
1. **Aesthetic Direction & Mood**
2. **Color Palette & Hebrew Font Pairing**
3. **Key Visual Signature** (what makes this site look different)

Then deliver clean, production-ready, self-contained code.

## 7. Ready-to-Use Tailwind & CSS Effects Library
Use and adapt these signature patterns instead of flat default utilities:

### A. Subtle Film Grain / Noise Overlay
Adds organic tactile depth over flat dark or warm editorial backgrounds.
```html
<div class="pointer-events-none fixed inset-0 z-50 opacity-[0.035] mix-blend-overlay"
  style="background-image: url(&quot;data:image/svg+xml,%3Csvg viewBox='0 0 200 200' xmlns='http://www.w3.org/2000/svg'%3E%3Cfilter id='n'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='0.8' numOctaves='3' stitchTiles='stitch'/%3E%3C/filter%3E%3Crect width='100%25' height='100%25' filter='url(%23n)'/%3E%3C/svg%3E&quot;);">
</div>
```

### B. Asymmetric Bento Grid
Varied column spans instead of uniform cards. The white-alpha borders and fills assume a dark background; swap them for ink-alpha values on light ones.
```html
<div class="grid grid-cols-1 md:grid-cols-12 gap-4 lg:gap-6">
  <!-- Main feature card -->
  <article class="md:col-span-7 rounded-3xl border border-white/10 bg-white/[0.03] p-8 backdrop-blur-md">...</article>
  <!-- Tall or compact secondary card -->
  <article class="md:col-span-5 rounded-3xl border border-white/10 bg-white/[0.03] p-8">...</article>
  <!-- Full-bleed horizontal accent strip -->
  <article class="md:col-span-12 rounded-3xl border border-white/10 bg-gradient-to-l from-white/[0.06] to-transparent p-8 flex flex-col md:flex-row items-start md:items-center justify-between gap-6">...</article>
</div>
```

### C. Ambient Radial Glow
Soft light behind a hero or section. Place it inside a `relative overflow-hidden` parent so it never causes horizontal scroll on mobile. `rtl:translate-x-1/2` keeps it centered in RTL, because `start-1/2` flips sides but transforms do not.
```html
<div class="pointer-events-none absolute -top-24 start-1/2 -translate-x-1/2 rtl:translate-x-1/2 h-[420px] w-[720px] rounded-full bg-amber-400/15 blur-[120px]"></div>
```

### D. Tactile Hover Card
Lifts slightly on hover while a hairline highlight fades in along the top edge. Assumes a dark background, like the bento grid.
```html
<div class="group relative overflow-hidden rounded-2xl border border-white/10 bg-white/[0.02] p-6 transition-all duration-500 ease-[cubic-bezier(0.22,1,0.36,1)] hover:-translate-y-1 hover:border-white/25 hover:bg-white/[0.04] motion-reduce:transition-none motion-reduce:hover:translate-y-0">
  <!-- Top hairline highlight -->
  <div class="pointer-events-none absolute inset-x-0 top-0 h-px bg-gradient-to-l from-transparent via-white/30 to-transparent opacity-0 transition-opacity duration-500 group-hover:opacity-100 motion-reduce:transition-none"></div>
  <!-- Content -->
</div>
```

### E. Staggered Entrance
Put `animate-rise` on each hero element and add `delay-1` to `delay-3` in reading order. Keep the delay rules after `.animate-rise`, because its `animation` shorthand resets the delay.
```css
@keyframes studio-rise {
  from { opacity: 0; transform: translateY(18px); }
  to { opacity: 1; transform: translateY(0); }
}
.animate-rise {
  animation: studio-rise 0.75s cubic-bezier(0.22, 1, 0.36, 1) both;
}
.delay-1 { animation-delay: 80ms; }
.delay-2 { animation-delay: 180ms; }
.delay-3 { animation-delay: 280ms; }
@media (prefers-reduced-motion: reduce) {
  .animate-rise { animation: none; opacity: 1; transform: none; }
}
```
