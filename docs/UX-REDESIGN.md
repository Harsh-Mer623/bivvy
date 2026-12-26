# Bivvy — UX redesign spec (v2)

Written as product owner. Source of truth for every screen. If a screen disagrees with this file, the screen is wrong.

## 1. Who and why

**User:** someone who runs an AI model on their own phone because they want privacy and no subscription. Technical enough to download a model, not necessarily technical enough to know what "MCP" means.

**Their three anxieties** (the UI must answer each one without being asked):
1. *Is it working?* → always show the model name and a state: Ready / Loading / No model.
2. *Is my data staying here?* → "On this device" is shown in the chat header and the empty state.
3. *What is it allowed to do?* → permissions are plain-language prompts, and one list in Settings shows and revokes them.

**Jobs to be done, in order of frequency:** (1) ask a question / get help, (2) have the phone do something (alarm, calendar, notes, connected tools), (3) install or switch a model, (4) tune behaviour and privacy.

## 2. What was wrong with v1 (do not repeat)

- Violet→cyan gradient on buttons, nav, avatars, borders + an animated aurora background = generic "AI template" look, and low text contrast over the glow.
- Two levels of tabs ("You" → Soul / Memory / Settings).
- Jargon: "Soul", "MCP servers".
- No first-run path; nothing said which model was loaded.
- Decorative motion everywhere (orb loops, shimmer, aurora), so nothing stood out when motion mattered.

## 3. Information architecture

Bottom `NavigationBar`, 4 destinations (Material 3, standard component, no custom pill):

| Tab | Label | Contains |
|---|---|---|
| 1 | **Chat** | the conversation; header with model chip + "New chat" |
| 2 | **Tools** | connected tool servers (shown to users as "Connections"), add flow, built-in abilities summary |
| 3 | **Models** | models on this phone; catalog to download |
| 4 | **Settings** | a plain list that **drills into pages** (push, with back arrow): Personality, Memory, Behaviour, Permissions, About |

Back from any non-Chat tab goes to Chat. Settings sub-pages go back to the Settings list first.

**Naming:** "Soul" → **Personality**. "MCP server" → **Connection** (the technical name stays in small secondary text, e.g. "MCP server · 12 tools").

## 4. Visual language

- **Calm and quiet.** Neutral surfaces. One accent (signal orange, taken from the logo) for: the primary button, selected nav indicator tint, the send button. Nothing else is coloured, except success (green), warning (yellow) and error (pink-red).
- **No gradients.** No glow, no glass, no aurora, no blur.
- **Depth through tone**, not shadow: background < card (`surfaceContainer`) < raised (`surfaceContainerHigh`).
- **Light and dark are both first-class**; follow the system. Test both.
- **Type:** Literata (bundled variable fonts, `res/font/literata*.ttf`). Sizes: 28 / 22 / 20 / 16 / 14 / 12; titles and status lines italic.
- **Look:** "paper notebook": black ink on white (dark: soft white on black), no accent colour, thin and dotted rules instead of cards, words instead of switches and pills. It replaces the palette described elsewhere in this file.
- **Shape:** cards 20dp, inputs/buttons fully rounded (pill) or 16dp, dialogs 28dp, small tiles 12dp.
- **Spacing:** 4/8 grid via `AppSpacing`. Screen side padding 16dp. Gap between sections 24dp. Gap inside a group 8dp.
- **Icons:** Material Icons *Outlined*, one family, sizes 20 (inline) / 24 (standard). No emoji as icons.
- **Touch:** every tappable ≥ 48dp. Whole rows are tappable, not just their small control.
- **Contrast:** all text ≥ 4.5:1 in both themes. Secondary text uses `onSurfaceVariant`, never lower-alpha tricks.

### Colour tokens (see `Color.kt`)

| Role | Dark | Light |
|---|---|---|
| background | #14162A | #FBF6EF |
| surfaceContainer (cards) | #1E2138 | #F0E9DF |
| surfaceContainerHigh | #262942 | #E9E1D6 |
| onSurface | #F3EEE8 | #1B1E33 |
| onSurfaceVariant | #A9ABBE | #4E5068 |
| primary (accent) | #FF7A3D | #C2490F |
| onPrimary | #2B1409 | #FFFFFF |
| success | #5FD39A | #1E7A4F |
| warning | #F5CF5B | #8A5A00 |
| error | #FF6F81 | #B3123A |

The palette comes from the Bivvy logo (night indigo #1B1E33, signal orange #FF7A3D, cream #FFF1E0), not the other way round. Light-theme orange is darkened because white on #FF7A3D is only ~2.6:1.

Text and icons drawn on tinted status fills (`StatusPill`, `InlineNotice`) use `AppExtras.successText / warningText / errorText` (light: #166B43 / #7A5000 / #A10F33) so they reach 4.5:1; the base hues are for dots, fills and large shapes.

## 5. Motion rules

Motion only when it **explains something**. Everything honours `LocalReducedMotion` (becomes instant/cross-fade).

| Where | What | Timing |
|---|---|---|
| Tab change | cross-fade (no slide) | 150–200ms |
| New chat message | fade + 12dp rise | spring, once |
| Streaming reply | text appears as it arrives; one blinking caret | — |
| Thinking | 3 dots pulsing in sequence | loop only while thinking |
| Press | scale 0.97 on cards/rows via `pressScale` | spring |
| Expand/collapse | `animateContentSize` | spring |
| Dialogs/sheets | system defaults | — |

Not allowed: looping decoration while idle, parallax, stagger on long lists, animating width/height of layout in lists with `animateItem` off.

## 6. Screen specs

### Chat
- **Top bar:** left = model chip (status dot + short model name; tapping goes to Models tab). Right = "New chat" icon button (only when there are messages). Under the name, small text "On this device".
- **Empty (model ready):** centered mark, title "What can I help with?", subtitle "Private. Runs on this phone." Then 4 suggestion **rows** (outlined, icon + text) that send on tap.
- **No model:** centered card — "Choose a model to get started", one sentence why ("It's a file that lives on your phone"), primary button **Get a model** (→ Models tab), secondary text button **Import a file**.
- **Loading model:** inline progress + "Loading <name>…" (indeterminate), composer disabled.
- **Model error:** notice with the message and two actions (Choose another model / Retry-less: go to Models).
- **Messages:** user = right-aligned bubble (`secondaryContainer`-like tonal, 20dp, max 85% width). Assistant = **no bubble**, full width, left aligned, 16sp / 24sp, selectable. Tool-use shown as a compact row ("Used set_alarm") under the reply is fine but optional.
- **Rendered "screens" (interactive cards from tools)** keep working; restyle with neutral cards.
- **Composer:** `surfaceContainerHigh` rounded 28dp, multiline up to 5 lines, placeholder "Message", trailing circular button: send (accent fill) / stop (neutral fill with square icon) / disabled when empty.
- **Jump to latest** small neutral FAB when scrolled away.
- Long-press a message: copy (existing behaviour).
- Turn errors: inline notice above composer, dismissible.

### Tools ("Connections")
- Header: title "Tools", subtitle "Connect apps and services your assistant can use."
- Section **Connected** (rows in one group): leading icon tile, name, one-line status ("Connected · 12 tools" / "Reconnecting (attempt 2 of 8)" / "Can't connect" with Retry), trailing switch. Tap row to expand tool names + Remove (confirm dialog).
- Section **Built in** (collapsed summary row): "Alarms, calendar, notes, web search…" — read-only info so users know the baseline abilities.
- Section **Add a connection**: curated list rows (name + description + Add), then "Add by URL or paste config" row opening a bottom sheet.
- Empty state if nothing connected: short explanation + the curated list is the content.

### Models
- Section **On this phone**: each model a row/card: name, size, "In use" tag if loaded, primary **Use** button (disabled with reason if unsupported), overflow/delete with confirm.
- Section **Get a model**: catalog entries as expandable cards (name, one-line description, size hint). Expanding lists files with Download buttons. First entry is tagged **Recommended**.
- Active download: sticky card at top with percentage, bytes, determinate bar (solid accent), Cancel.
- Hugging Face token under an "Advanced" row, collapsed.

### Settings (list → pages)
Home list, grouped:
- **Assistant:** Personality, Memory (with count)
- **Behaviour:** Web access (switch), Background check-ins (switch + active hours when on), Conversation length (segmented)
- **Privacy:** Permissions (count of always-allowed tools)
- **About:** short text: version, "Everything runs on this device".

Pages (each has a top app bar with back arrow):
- **Personality:** preset list (radio-style cards: name + one line), "Customise" expands a text field, Save button.
- **Memory:** search, list of memories (swipe not required; delete icon with undo-free confirm for "Forget all"), empty state.
- **Permissions:** list of always-allowed tools with Revoke.

### Dialogs (tool approval, model request, server question)
One shared shell (`TrustDialog`): small tonal icon tile, title, one plain sentence, optional detail block (monospace, max 6 lines), then buttons **stacked, full width**: primary = the safe/expected action, secondary = tonal, tertiary = text. Destructive actions never styled as primary.

## 7. Definition of done

- No `Brush`/gradient anywhere in `ui/`.
- Light and dark both checked; all screens use `MaterialTheme.colorScheme` roles only (no raw hex outside `Color.kt`).
- Every tappable ≥ 48dp, all icon-only buttons have `contentDescription`.
- Reduced motion honoured.
- App icon is the Bivvy creature (orange hood on night indigo); the palette derives from it.
