# Design

Our own look: calm, high contrast, no filler. The video is the subject and everything else gets out of its way.
It must not look like a Google app. It still behaves like Android: back gesture, system font size, TalkBack.

This is the direction. Exact values are settled with the first screens (#8).

## Principles

- **Text:** cut every sentence nobody would miss. Labels are nouns, buttons are verbs.
- **Grouping:** by space and alignment, not by cards, boxes or divider lines.
- **Colour:** neutral greys and 1 accent that marks 1 thing at a time. Red only for errors.
- **Type:** few sizes with clear steps, 2 weights, tabular numbers.
- **Shape:** grey fills without borders, small radii, no pills. Inner radius = outer radius minus padding.
- **Icons:** 1 set in 1 stroke style. Never unicode symbols as icons.
- **Feedback:** at the place it concerns, no toasts. Undo instead of "Are you sure?".
- **Motion:** what a finger moves follows it exactly and keeps its speed on release. Everything else is short. Respect the system setting that turns animations off.
- **Touch:** every target is at least 48 dp.
