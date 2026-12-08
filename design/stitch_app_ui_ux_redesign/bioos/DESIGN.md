---
name: BioOS
colors:
  surface: '#10141a'
  surface-dim: '#10141a'
  surface-bright: '#353940'
  surface-container-lowest: '#0a0e14'
  surface-container-low: '#181c22'
  surface-container: '#1c2026'
  surface-container-high: '#262a31'
  surface-container-highest: '#31353c'
  on-surface: '#dfe2eb'
  on-surface-variant: '#bbcac2'
  inverse-surface: '#dfe2eb'
  inverse-on-surface: '#2d3137'
  outline: '#86948d'
  outline-variant: '#3c4a44'
  surface-tint: '#4eddb3'
  primary: '#62efc4'
  on-primary: '#00382a'
  primary-container: '#3fd2a9'
  on-primary-container: '#005642'
  inverse-primary: '#006c53'
  secondary: '#a5c8ff'
  on-secondary: '#00315e'
  secondary-container: '#03569c'
  on-secondary-container: '#aaccff'
  tertiary: '#ffd185'
  on-tertiary: '#422c00'
  tertiary-container: '#edb245'
  on-tertiary-container: '#654600'
  error: '#ffb4ab'
  on-error: '#690005'
  error-container: '#93000a'
  on-error-container: '#ffdad6'
  primary-fixed: '#6ffacf'
  primary-fixed-dim: '#4eddb3'
  on-primary-fixed: '#002117'
  on-primary-fixed-variant: '#00513e'
  secondary-fixed: '#d4e3ff'
  secondary-fixed-dim: '#a5c8ff'
  on-secondary-fixed: '#001c3a'
  on-secondary-fixed-variant: '#004785'
  tertiary-fixed: '#ffdeab'
  tertiary-fixed-dim: '#f9bc4e'
  on-tertiary-fixed: '#271900'
  on-tertiary-fixed-variant: '#5f4100'
  background: '#10141a'
  on-background: '#dfe2eb'
  surface-variant: '#31353c'
typography:
  headline-lg:
    fontFamily: Inter
    fontSize: 32px
    fontWeight: '700'
    lineHeight: 38px
    letterSpacing: -0.02em
  headline-lg-mobile:
    fontFamily: Inter
    fontSize: 26px
    fontWeight: '700'
    lineHeight: 32px
    letterSpacing: -0.02em
  headline-md:
    fontFamily: Inter
    fontSize: 20px
    fontWeight: '600'
    lineHeight: 26px
    letterSpacing: -0.01em
  headline-sm:
    fontFamily: Inter
    fontSize: 16px
    fontWeight: '600'
    lineHeight: 22px
    letterSpacing: 0em
  metric-display:
    fontFamily: Inter
    fontSize: 40px
    fontWeight: '700'
    lineHeight: 44px
    letterSpacing: -0.03em
  metric-lg:
    fontFamily: Inter
    fontSize: 28px
    fontWeight: '700'
    lineHeight: 32px
    letterSpacing: -0.02em
  metric-md:
    fontFamily: Inter
    fontSize: 20px
    fontWeight: '600'
    lineHeight: 24px
    letterSpacing: -0.01em
  body-lg:
    fontFamily: Inter
    fontSize: 15px
    fontWeight: '400'
    lineHeight: 22px
    letterSpacing: 0em
  body-md:
    fontFamily: Inter
    fontSize: 13px
    fontWeight: '400'
    lineHeight: 18px
    letterSpacing: 0em
  label-lg:
    fontFamily: Inter
    fontSize: 14px
    fontWeight: '600'
    lineHeight: 18px
    letterSpacing: 0.01em
  label-md:
    fontFamily: Inter
    fontSize: 12px
    fontWeight: '500'
    lineHeight: 16px
    letterSpacing: 0.02em
  label-sm:
    fontFamily: Inter
    fontSize: 10px
    fontWeight: '600'
    lineHeight: 12px
    letterSpacing: 0.04em
rounded:
  sm: 0.25rem
  DEFAULT: 0.5rem
  md: 0.75rem
  lg: 1rem
  xl: 1.5rem
  full: 9999px
spacing:
  gutter: 0.75rem
  margin: 1.25rem
  space-xs: 0.25rem
  space-sm: 0.5rem
  space-md: 0.75rem
  space-lg: 1rem
  space-xl: 1.25rem
---

## Brand & Style

The design system embodies a calm, confident, and data-first instrumentation layer for an individual athlete tracking strength training, nutrition, physiological recovery, and biometric trends. The experience prioritizes absolute signal over noise: zero decorative gradients, no glassmorphism or frosted blurs, and no emotional gamification. 

Visual principles:
- **Instrumentation Precision**: Interfaces behave like technical readouts and precision measurement tools. Data integrity and state clarity always precede ornament.
- **Dark-Only Immersion**: Exclusively calibrated for OLED and deep-dark performance (`#0D1117`), reducing sensory fatigue during early morning weigh-ins, late-night nutrition logging, and gym sessions.
- **Ergonomic Thumb-Zone Architecture**: Built for one-handed operation under physical exhaustion. Primary call-to-action touchpoints are locked to the lower screen hemisphere with robust physical heights (56–64px) and minimum 48px touch bounding boxes.
- **Direct, Impersonal Polish Language**: Interface copy adheres strictly to neutral, imperative, and objective Polish phrasing (e.g., „Zapisz serię”, „Dodaj posiłek”, „Zatwierdź wagę”, „Brak danych biometrycznych”), completely avoiding conversational filler or patronizing congratulations.

## Colors

The color architecture is built around absolute functional assignment, high legibility against dark slate baselines, and instant semantic recognition.

### Color Tokens & Roles

- **Canvas & Surfaces**:
  - `Background` (`#0D1117`): System root base canvas.
  - `Surface` (`#161B22`): Standard card backings, container blocks, list modules.
  - `Surface Raised` (`#1F2630`): Elevated surfaces, bottom sheets, active modals, and tapped states.
  - `Outline / Hairline Border` (`#2B3440`): 1px structural stroke separating surfaces without elevation drops.
  - `Outline Subtle` (`#1B222C`): Sub-element interior dividers and segmented table rows.

- **Typography & Content**:
  - `Text Primary` (`#E6EAF0`): Primary metrics, headlines, high-priority biometric numbers.
  - `Text Secondary` (`#A3AEBB`): Metadata, units (kg, kcal, bpm), timestamps, input labels.
  - `Text Tertiary` (`#626E7E`): Disabled controls, placeholder strings, inactive icons.

- **Semantic & Metric Domains**:
  - **Accent / Primary Action / Good**:
    - `Accent` (`#3FD2A9`): Primary interactive target, target achieved, optimal recovery status.
    - `OnAccent` (`#06241C`): Contrast text/icon atop `#3FD2A9`.
    - `AccentContainer` (`#10241F`): Tinted background for positive delta pills and active indicators.
    - `AccentOutline` (`#1F5A4A`): Bounding stroke for positive status tags and active inputs.
  - **Data Blue (Metabolic & Protein)**:
    - `Data Blue` (`#7AB2FF`): Protein macros, Zone 2 cardiovascular exertion, Open Food Facts verified data tags.
    - `DataBlueContainer` (`#14243B`): Data blue container backgrounds.
    - `DataBlueOutline` (`#234B7E`): Structural strokes on metric cards tracking hydration and protein.
  - **Warning / Estimate / Pending**:
    - `Warn` (`#F5B94B`): Estimated nutritional values, subjective RPE inputs needing validation, pending confirmations.
    - `WarnContainer` (`#281E0B`): Container fill for caution states.
    - `WarnOutline` (`#5A4417`): Hairline outline for unverified log entries.
  - **Danger / Critical Missing / Strain Cap**:
    - `Danger` (`#FF8A80`): Deficits, missed mandatory logs, heart rate upper safety threshold exceedance.
    - `DangerContainer` (`#2D1413`): Critical state banner fills.
    - `DangerOutline` (`#5A2A28`): High-friction border alerts.

### Scrim & Overlay Rules
No backdrop blur filters or chromatic glass effects may be used. Pinned top app bars and bottom actions use a solid surface fill with a subtle vertical alpha gradient (`#0D1117` at 100% to `#0D1117` at 0% over 16px) exclusively behind pinned bars to dissolve incoming scrolled elements.

## Typography

The typography is built around high legibility, strict structural hierarchies, and quantitative alignment using **Inter**.

### Tabular Numbers Enforcement
All numeric values—weights, reps, RPE, macronutrients (g), caloric intake (kcal), heart rate (bpm), HRV (ms), and timestamps—must strictly enable OpenType tabular figures (`tnum`) and slashed zero (`zero`). This prevents layout jitter during real-time data streaming, timers, and columned tables.

### Type Roles in Production
- **`metric-display` & `metric-lg`**: Primary data points (e.g., daily total calories, current set barbell weight). Always paired with an adjacent or superscripted `label-md` for physical units (e.g., "kg", "kcal").
- **`headline-lg-mobile` / `headline-md`**: Screen and section headers. Kept concise, noun-driven, and sentence-cased.
- **`body-lg` / `body-md`**: Contextual readouts, ingredient lists, exercise notes.
- **`label-sm`**: All-caps tracking tags, status micro-badges, and bottom bar navigation labels.

## Layout & Spacing

Designed for a native Android portrait viewport (baseline reference: 390x844 dp) within Jetpack Compose Material 3.

### Grid & Canvas Dimensions
- **Screen Margins**: Fixed `20px` (`1.25rem` / `margin`) horizontal screen-edge padding on mobile portrait. Content modules never touch the viewport borders.
- **Card-to-Card Gap**: `10px` to `12px` (`0.75rem` / `gutter`) vertical spacing between modular metric cards.
- **Internal Card Padding**: `12px` to `16px` (`space-md` to `space-lg`) uniform padding inside card components. Dense sub-cards (e.g., barbell set rows) compress to `10px` vertical, `12px` horizontal.
- **List Item Spacing**: Vertical spacing between sub-list items inside cards is strictly `8px` (`space-sm`).

### Ergonomic Anchors & Heights
- **System Bottom Navigation Bar**: Fixed `84px` height including bottom inset padding, hosting exactly 5 tabs: **Dziś**, **Dieta**, **Kuchnia**, **Trening**, **Postępy**.
- **Primary CTA Thumb Zone**: Fixed bottom actions or docked control buttons have a height of `56px` to `64px` and span the full canvas width minus horizontal margins (`calc(100% - 40px)`).
- **Minimum Touch Boundaries**: Any clickable icon, stepper, log checkmark, or table row must occupy a minimum bounding box of `48x48px`, regardless of visual icon size.

## Elevation & Depth

This design system rejects simulated atmospheric drop shadows in favor of a crisp **tactile surface-tier architecture** with hairline borders.

### Surface Hierarchy
1. **Level 0 (Canvas Base)**: `#0D1117` — The absolute foundation. Scroll views and collection backgrounds live here.
2. **Level 1 (Card & Module Surface)**: `#161B22` with a `1px` solid hairline stroke of `#2B3440`. All core information modules, charts, and input groups sit on this plane.
3. **Level 2 (Raised & Interactive Surface)**: `#1F2630` with a `1px` solid hairline stroke of `#2B3440`. Used for bottom sheets, modal overlays, active workout set rows, and active dropdown dialogs.
4. **Active Selection Tiers**:
   - Good / Success active: Fill `#10241F`, stroke `1px` `#1F5A4A`.
   - Alert / Estimative active: Fill `#281E0B`, stroke `1px` `#5A4417`.
   - Danger active: Fill `#2D1413`, stroke `1px` `#5A2A28`.

### Shadow Specification
Shadows are omitted entirely except on floating elevated elements (such as quick-action speed dials or dragging workout set rows), where an ambient, tint-less drop shadow is used:
- Ambient: `box-shadow: 0px 8px 24px rgba(0, 0, 0, 0.45);`

## Shapes

The geometric framework balances technical rigor with comfortable physical interaction. Corner curves are standardized across structural tiers:

- **Metric Cards & Modules**: `16px` to `20px` corner radius (`rounded-lg` to `rounded-xl`).
- **Primary Buttons & Action Bars**: `16px` to `20px` matching card geometry for cohesive stacking.
- **Input Fields & Text Areas**: `12px` to `16px`.
- **Standard Chips & Badges**: `12px` fixed corner radius.
- **Filter Pills & Floating Action Buttons (FAB)**: Full circular pill radius (`999px`).
- **Segmented Control Containers**: `12px` outer container, `8px` inner active thumb.

## Components

### 1. Buttons & Triggers
- **Primary CTA Button**:
  - Height: `56px` (or `60px` in pinned footer).
  - Background: `#3FD2A9` (`Accent`).
  - Text: `15px` SemiBold, `#06241C` (`OnAccent`).
  - Shape: Corner radius `16px`.
  - Border: None.
  - Active Press: Surface shifts to `#36B893`.
- **Secondary / Action Button**:
  - Height: `48px` to `52px`.
  - Background: `#161B22` (`Surface`).
  - Text: `14px` Medium, `#E6EAF0` (`Text Primary`).
  - Border: `1px` solid `#2B3440`.
  - Active Press: Background `#1F2630`.
- **Destructive Button**:
  - Background: `#2D1413` (`DangerContainer`).
  - Text: `14px` SemiBold, `#FF8A80` (`Danger`).
  - Border: `1px` solid `#5A2A28` (`DangerOutline`).

### 2. Cards & Data Blocks
- Container: Background `#161B22`, border `1px` `#2B3440`, corner radius `16px`, internal padding `16px`.
- Header Slot: Title in `headline-sm` (`#E6EAF0`), auxiliary metadata/timestamp in `label-md` (`#A3AEBB`).
- Value Row: Metric numbers rendered in `metric-display` with `tnum` enabled, units inline in `body-md` (`#A3AEBB`).

### 3. Chips & Filter Pills
- **Filter Pill**:
  - Height: `36px`, touch target padded to `48px`.
  - Radius: `999px` (Pill).
  - Unselected: Fill `#161B22`, border `1px` `#2B3440`, text `#A3AEBB`.
  - Selected: Fill `#10241F`, border `1px` `#1F5A4A`, text `#3FD2A9`.
- **Tag / Status Badge**:
  - Height: `24px`.
  - Radius: `12px`.
  - Padding: `0 8px`.
  - Variants:
    - *Białko / Trening*: Fill `#14243B`, border `#234B7E`, text `#7AB2FF`.
    - *Zatwierdzone*: Fill `#10241F`, border `#1F5A4A`, text `#3FD2A9`.
    - *Szacunek*: Fill `#281E0B`, border `#5A4417`, text `#F5B94B`.

### 4. Input Fields & Loggers
- Height: `52px`.
- Background: `#161B22`.
- Border: `1px` `#2B3440`. Focus state: `1px` `#3FD2A9`.
- Typography: Input text in `body-lg` (`#E6EAF0`), numeric inputs strictly formatted with `tnum`.
- Trailing Unit: Pinned right-side unit badge (e.g. `kg`, `kcal`, `powt.`) rendered in `label-md` (`#A3AEBB`).

### 5. Checkboxes & Radio Controls
- Minimum touch target: `48x48px`. Visual glyph size: `22x22px`.
- Checkbox: Radius `6px`. Unchecked border `1.5px` `#2B3440`, fill transparent. Checked fill `#3FD2A9`, icon `#06241C`.
- Radio: Circular. Unselected border `1.5px` `#2B3440`. Selected border `6px` solid `#3FD2A9`, fill `#0D1117`.

### 6. Lists & Workout Set Rows
- List item height: `56px` minimum.
- Border: Bottom hairline divider `1px` `#1B222C`.
- Completed Set Row: Background shifts to `#10241F` with a left border highlight of `3px` solid `#3FD2A9`. Tabular metrics aligned right.

### 7. Bottom Navigation Bar
- Height: `84px` (including bottom navigation bar system inset).
- Background: `#161B22` with a `1px` top border of `#2B3440`.
- Tabs (5): **Dziś**, **Dieta**, **Kuchnia**, **Trening**, **Postępy**.
- Icon: `24x24px`. Inactive text/icon: `#A3AEBB`. Active text/icon: `#3FD2A9`.
- Label: `label-sm` (`10px`), uppercase letter-spacing `0.04em`.