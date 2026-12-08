# Prompt główny dla Google Stitch (wklej całość)

**Project type:** native Android mobile app (portrait, 390×844 dp reference, one-handed use, right thumb). **Theme:** dark only. **Language of all UI copy:** Polish (keep the Polish strings I provide; do not translate).

**What the app is.** BioOS is a personal, offline-first training + nutrition + recovery tracker for ONE user (a man building lean mass, optional cutting, endurance). It combines a strength-training plan (sets/reps/weights, progression), a food and macro diary (calories, protein/fat/carbs, micronutrients, barcode and label scanning, a voice/chat “Kitchen” that builds a meal draft), recovery (morning HRV from a Polar H9 chest strap over Bluetooth, sleep, readiness 1–10), cardio with GPS and heart-rate zones, body measurements and a weekly check-in that adjusts calories/volume by rules. It is a tool used daily, often quickly and with sweaty hands in a gym or kitchen — **speed and legibility beat decoration**.

**Design goals.**
1. Calm, confident, data-first. Few colors, strong hierarchy, generous spacing, no visual noise.
2. One-handed: primary actions live in the bottom third (thumb zone); main action button 64 px tall; every touch target ≥ 48 px.
3. “Every number has a reason”: numbers are big and tabular; supporting text explains where they come from.
4. Honest states: missing data is shown as “—” (never 0); estimates and unconfirmed values carry a yellow “!”; errors are red with a reason and a next step. Nothing important is conveyed by color alone (add icon/label).
5. Consistency across ~20 screens: same cards, same chips, same buttons, same paddings.

**Visual direction.** Dark navy-black canvas (#0D1117), slightly lighter cards (#161B22) with 1 px hairline borders (#2B3440), mint-green accent (#3FD2A9) used sparingly for primary actions, selected states and “good”; amber (#F5B94B) for “to confirm / estimate / choose”; soft red (#FF8A80) for danger/missing; soft blue (#7AB2FF) only for protein data. Typeface **Inter** (400/500/600/700) with tabular numerals for all numbers. Rounded geometry (cards 16–20 px, chips 12 px, big buttons 16–20 px, pills 999 px). No gradients on surfaces (a single subtle gradient only to fade content behind a bottom action bar), no glassmorphism, no emoji, no stock illustrations; icons are 24 px outline, 2 px stroke.

**Navigation.** Bottom bar with 5 tabs: Dziś, Dieta, Kuchnia, Trening, Postępy (icon + label, 84 px tall). Settings = gear icon on the Dziś header. Secondary navigation inside a tab = segmented control under the header (e.g. Trening: “Siła | Cardio i GPS”; Postępy: “Ciało | Check-in | Trener AI”; Dieta: “Dziennik | Produkty i dania”). Primary screen action = one large floating button or a pinned bottom action bar, never both competing.

**Start with ONE screen — “Dziś” (today):** header (date, step count chip, H9 connection chip, settings), calorie ring with macro bars, “Poranek” card (weight, sleep hours, readiness 1–10 slider with “nie wybrano” until touched, decision of the day), HRV entry card, today’s training card with a “Zacznij” button, and a “Serie” (streaks) card with rank badges (Brąz/Srebro/Złoto/Platyna/Diament), “do następnej” and shield state. Use the attached screenshot as the *current* state and improve hierarchy, spacing and ergonomics without changing content or removing any element. Then wait for my approval before the next screens.

**Hard constraints.** Design must be implementable in Jetpack Compose Material 3 (standard components: cards, chips, segmented buttons, sliders, bottom sheets, FAB, top bar) — avoid effects that are not feasible natively. Do not invent nutrition, health or training numbers; use clearly fake placeholder data. Copy must be impersonal in Polish (“Zapisano”, not “Zapisałem”), no medical claims. See the attached design-system and content-rules documents for exact tokens and rules.
