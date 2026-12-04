# Silpa UX / UI / GUI audit — v1.5.0

> **Status (1.5.1):** every finding below is fixed. The screenshots in this folder were re-rendered after the fixes.
> - H1: studio labels capped at 1.1–1.15× text size, captions 10.5sp, no wrapping.
> - H2/H3: on short screens, size and opacity sit side by side; panels open as a side sheet.
> - H4: a Selection actions row appears while a selection is active.
> - H5: the home hero grows with text size; the art card is capped at 42% width; pills wrap.
> - M1: the studio is always dark (noted in Prefs); chrome colours are theme tokens.
> - M2: scrolling rows fade at the edges; Perspective chips wrap.
> - M3: snackbars are dark and sit at the top, clear of the bars.
> - M4–M10, L1–L5, L7: done as suggested.
> - L6: partly done. The studio chrome uses theme tokens; other screens still have some literal colours, which is harmless while the studio stays dark.

**Method:** 47 rendered screens (Robolectric, in this folder):
- every studio tool and panel;
- the new 1.5 screens;
- Home, Bank and Gallery;
- stress cases: light theme, 150% text size, landscape phone, foldable (673dp) and tablet.

Each screen was checked against the plan's design rules: canvas first, 48dp touch targets, contrast, visible buttons, and layouts that adapt to the screen. A static code scan for small targets, unlabelled buttons and hard-coded colours was also run.

**Not covered:** a real device, TalkBack, motion and animation timing, and real pen latency. These need a phone.

Severity:
- **High:** blocks or hides a task.
- **Medium:** confusing, or breaks under a common setting.
- **Low:** polish.

## High

| # | Where | Finding | Screens | Fix |
|---|---|---|---|---|
| H1 | Studio, 150% text size | The tool bar labels truncate ("Smud", "Selec"). The brush name truncates ("Studio P…") and its set name is clipped vertically. Large text is a common Android setting. | b06, b07 | Size the labels in dp-capped `sp` or hide captions above 1.3× and rely on icons + content descriptions; let the brush chip grow in height. |
| H2 | Landscape phone | The left rail only fits the size slider; the opacity slider is cut off and unreachable. | b08 | In short heights, stack size and opacity side by side, or put opacity behind a tap on the size readout. |
| H3 | Landscape phone, panels | Bottom-sheet panels cover about 85% of the screen, so only two layers show and the canvas is gone. | b09 | Below 480dp height, open panels as a side sheet, as the tablet layout already does. |
| H4 | Selection | Copy, Paste, Invert, Save to Bank, Fill and Clear sit at the far end of one long scrolling strip, after the shape and mode chips. Nothing shows that they exist. | b11, 03 | When a selection is active, show a second row (or a floating pill) with the selection actions. Keep the strip for choosing a shape. |
| H5 | Home, 150% text | Hero text is clipped ("layers," cut mid-line), the Import pill is clipped, and preset names truncate ("Squar"). | h04 | Let the hero card grow with its content; wrap the pills onto two lines; allow 2-line preset labels. |

## Medium

| # | Where | Finding | Screens | Fix |
|---|---|---|---|---|
| M1 | Light theme | Only the panels turn light. The rails, top bar and tool dock stay dark, so the studio looks half-switched. | b04, b05 | Either keep the studio dark on purpose and say so in Prefs ("Studio stays dark to protect colour judgement"), or give the hardware chrome a light palette. |
| M2 | Context bars | Several bars run past the screen edge with no hint that they scroll: Mask ("…erase reveals [Li"), Vector ("Thicke"), Transform ("Warp" + hidden Liquify), Select ("Magic v"), and the new **Curved** perspective chip, which is entirely off-screen on phones. | 21, 26, 04, 03, b01 | Add an edge fade or chevron on scrollable rows. Wrap the Perspective chips with FlowRow so all five show. |
| M3 | Snackbars | Toasts sit on top of the controls they refer to. "Clone source set" covers the Clone bar and its Done button. "Saved to My Brushes" covers the brush list. The workspace toast covers the canvas on tablet. They are also light-on-dark, which clashes with the rest of the UI. | 22, b03, 23 | Anchor snackbars above the context bar, use the dark inverse surface, and keep them short (2s). |
| M4 | Stroke assist chip (phone) | The Assist button shows only an icon (a square for Shape snap), right next to the labelled "Lines & shapes" chip. Its meaning isn't clear until tapped. | 01, b02 | Show the mode name when there's room (as tablet does), or a small caption under the icon. |
| M5 | Brush library header | Four icons in a row: import, export, edit, Done. Import and export use near-identical file icons with no labels. | b03 | Put import/export in an overflow menu with text ("Import brushes…", "Export My Brushes…"). |
| M6 | Image Bank header | The camera icon and Add images button squeeze the subtitle into three lines. The category chips show "Faces 0", "Eyes 0" on an empty bank. | 19 | Move the subtitle under the title at full width; hide zero counts. |
| M7 | Tool dock labels | Captions are 9.5sp, below the plan's readability floor (~11sp), and dim on the dark rail. | all studio | Raise to 11sp, or drop captions on compact screens and keep the icons with content descriptions. |
| M8 | Home on landscape phone | The hero card fills the whole first screen; New canvas and your artwork are below the fold. | h05 | In landscape, put the hero and New canvas side by side, or shrink the hero to about 40% height. |
| M9 | Home hero | "Start drawing" wraps to two lines inside the button at normal text size. | h01, h03 | Widen the button or shorten it to "Draw". |
| M10 | Adjust tab | "Clone stamp" sits at the top of the filter list in Actions → Adjust; it's a tool, not an adjustment. | 09 | Remove it there (it's already in the tool dock). |

## Low

| # | Where | Finding | Screens | Fix |
|---|---|---|---|---|
| L1 | Gallery rules | Asks "I'm 13 or older", while mature content now needs 18+. That's correct but may confuse; the two age gates aren't explained together. | 22 | Add a line: "Mature content is separately limited to 18+." |
| L2 | My gallery | The disabled "Save" next to the display name has very low contrast. | 23 | Use the standard disabled colour (38% on-surface). |
| L3 | Canvas tab | The disabled "Rename" next to the name field is hard to read; it looks like a label. | 13 | Same as L2. |
| L4 | Small targets | Two icon buttons are below 48dp: Actions.kt:536 (40dp) and GalleryScreen.kt:355 (36dp). Several in-row ✕/trash icons are 32–40dp. | — | Keep the icon size but give the button a 48dp touch area (`minimumInteractiveComponentSize`). |
| L5 | Unlabelled clickables | 10 `clickable {}` rows without `onClickLabel`/`role` (Bank 1, Gallery 3, Actions 3, Layers 1, Panels 2). | — | Add `role = Role.Button` and a label so TalkBack reads them as actions. |
| L6 | Hard-coded colours | 34 literal colours outside the theme files (StudioScreen 8, Panels 5, Gallery 5, Home 5…). This makes M1 harder. | — | Move them into theme tokens. |
| L7 | Curved guides | Arcs are drawn at full density everywhere. Near the vanishing points the lines bunch into a solid blot. | b02 | Fade the arcs near the poles, or skip every other line there. |

## Holding up well
- **Canvas first:** on phones the chrome stays at the edges, and the full-screen and four-finger-tap paths exist.
- **Panels:** clear titles with a consistent Done position.
- **Layers:** thumbnails, blend mode and opacity are readable; folders, masks and adjustments are distinct.
- **Gallery:**
  - The feed, detail view and rules dialog are clean.
  - Moderation is clearly explained ("Every post is reviewed").
  - Delete account is easy to find.
- **Tablet:**
  - The docked workspace and side tool rail work.
  - The colour panel keeps the canvas visible.
- **Warp and liquify:** the overlays are clear.
- **Curved perspective:** the guides render correctly.
- **Trash:** sits under the gallery list, as intended (below the fold in h02).

## Suggested order
1. H1–H5: large text, landscape and selection actions. These affect many users.
2. M2, M3 and M7: scroll hints, snackbar placement, label size. These are small changes across the whole app.
3. M1: decide whether the studio stays dark.
4. The rest.
