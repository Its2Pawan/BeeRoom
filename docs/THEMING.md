# Theming BeeRoom

> Status: **tokens defined, editor scaffolded.** Theme tokens live in
> `ui/themes/default.toml` and are mirrored by the Compose theme
> (`android/.../ui/Theme.kt`: AMOLED / DARK / LIGHT). The in-app theme
> editor with live preview is Roadmap Phase 5. Token names below are
> the contract between the TOML files, the Rust settings validator,
> and the Compose UI — rename them in all three places or not at all.

## Design direction

Premium black/white first: true-black AMOLED, soft dark, clean light.
Colour comes from the user's accent, not from BeeRoom chrome. Glass
(frosted, blurred surfaces) for toolbar/sheets over page content;
gradients are opt-in decoration, never required for legibility.
Every theme must keep text contrast ≥ 4.5:1 on its background/surface
— the editor warns (does not silently allow) below that.

## Modes

| Mode | Background | Surface | Character |
|---|---|---|---|
| `amoled` | `#000000` true black | `#0A0A0A` | Battery-friendly on OLED, highest contrast |
| `dark` | `#121212` | `#1C1C1C` | Soft dark for LCD / low-light comfort |
| `light` | `#FFFFFF` | `#F4F4F4` | Clean light; accent defaults to near-black |

Mode is `appearance.theme` in `config/default.toml`; `system`
(follow Android dark mode, mapping to dark/light, never AMOLED) is
planned with the editor.

## Token reference (`ui/themes/default.toml`)

Per mode (`[amoled]`, `[dark]`, `[light]`):

| Token | Meaning |
|---|---|
| `background` | Page-chrome background (toolbar area, start page) |
| `surface` | Cards, sheets, menus |
| `surface_variant` | Raised/secondary surfaces (tab cards, chips) |
| `on_background` / `on_surface` | Primary text/icons on the above |
| `on_background_muted` | Secondary text (URLs, timestamps) |
| `accent` | Interactive highlights, active tab indicator, links in UI |
| `on_accent` | Text/icons on filled accent surfaces |
| `border` | Hairline dividers, card outlines |
| `error` / `success` / `warning` | Semantic status colours |
| `glass_alpha` | Opacity of glass surfaces over page content (0–1) |
| `glass_blur_dp` | Backdrop blur radius for glass surfaces |
| `glass_tint` | Tint colour mixed into glass surfaces |
| `corner_radius_dp` | Card/sheet corner radius |
| `gradient_start` / `gradient_end` / `gradient_angle_deg` | Optional decorative gradient (start page, tab switcher backdrop) |
| `gradient_enabled` | Master switch; off = flat background |

Shared sections:

- `[accent_presets]` — named accent colours the editor offers
  (monochrome default + colour presets). A preset sets `accent` and
  a matching `on_accent`; custom hex is always allowed.
- `[glass]` — global glass behaviour: enabled, blur intensity scale,
  saturation boost, border highlight opacity. Per-mode alpha lives in
  the mode sections; this section is the master control and the
  performance escape hatch (blur is GPU-expensive on low-end phones).
- `[gradients]` — named gradient presets (start/end/angle) for the
  start page and tab switcher.
- `[typography]` / `[shape]` / `[motion]` — font scale hooks, radius
  scale, animation durations. Kept small on purpose.

User overrides live in `config/default.toml` `[appearance]`
(theme, accent, accent preset, glass/gradient switches, toolbar
position, blur intensity) and are validated by the Rust settings
module; unknown keys are preserved on import/export.

## Rules for theme authors

- AMOLED means `#000000` background — not "very dark grey". Surfaces
  may lift slightly (`#0A0A0A`) so cards remain distinguishable.
- Glass surfaces must remain legible over arbitrary web pages:
  keep `glass_alpha` ≥ 0.5 in shipped presets, and never put muted
  text on glass without a scrim.
- Accent is for interaction, not decoration: if everything is accent
  coloured, nothing reads as tappable.
- Gradients never sit behind body text without a scrim/overlay.
- Test every preset in all three modes; a preset that only works in
  AMOLED is not a preset, it is a bug.

## Import / export

Themes export as TOML (same shape as `ui/themes/default.toml` plus a
`[meta]` name/author/version block — planned with the editor).
Import validates every token (hex format, ranges, contrast warning)
through the Rust settings validator before applying; invalid themes
are rejected with the offending token named, never half-applied.
