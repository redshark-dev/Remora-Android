# Remora for Android

A YouTube client that has to feel perfect, not good enough. Kotlin, Compose, Media3.
Read `docs/architecture.md` before you write code: it holds the goal, the decisions and what we rejected.
If a rule here fights the task, say so and get sign-off before breaking it.

## Decisions

- A decision someone on the team states goes into `docs/architecture.md` with the change. Nobody reverses it without asking.
- When a decision changes, rewrite its text. Never append the new state.
- Whether a library stays a dependency or moves into the repo follows "Own code or dependency" in that file.
- UI follows `docs/design.md`.

## Performance

- Measure on a real phone with a release build. Emulator and debug numbers prove nothing.
- A change to a list, gesture, animation, app start or playback start names its numbers before and after in the PR.
- A slower number needs a reason and sign-off.
- No I/O, parsing or JSON on the main thread.
- Read state that changes every frame in the layout or draw phase, never in composition.
- No animation runs while nobody sees it. Load no more data than the screen shows.

## Code

- Most result with the least code. Prefer deletion over addition; fix the root cause.
- Flat call hierarchy. No wrappers with one caller, no layers for hypothetical needs.
- One decision in one place.
- Decisions are pure functions; I/O sits at the edges and the UI only renders.
- Let types be inferred; annotate boundaries.
- Every way in has a way out: open needs close, hide needs show.
- A failed or hanging request never blocks the next one, and the user sees a clear error.
- Check library APIs against the installed version, not from memory.
- No comments unless the code would confuse someone without one. No dead or commented-out code.
- Files copied from another project keep their copyright notice and name the upstream commit.

## Tests

- Test what can break: parsing, logic, state, races. Not what types guarantee, copy text or wiring.
- Test once, at the lowest layer that sees the fault. A logic bug gets a failing test first.
- No sleeps or retries; wait for the state.
- Tests never call YouTube. They use recorded responses without personal data or tokens.

## Workflow

- Work is an issue. `later` names a condition inside the project, `blocked` waits on something outside.
- `test:device` needs real hardware for its proof: measured numbers, sensors, codecs, sound, background work or a TV. For `test:emulator` the emulator is enough. Neither: a computer is enough.
- `critical-path`: a delay there delays the whole version, so these come first. What an issue waits for stands in its "blocked by" links; everything else in the same milestone can run in parallel.
- Each issue gets its own branch and worktree. Code reaches `main` through a PR with `Closes #<n>`, squash merged once CI is green.
- Branch off `origin/main`, never stack on another open PR. Before opening one, `git diff --stat origin/main...HEAD` lists only files the issue needs.
- Docs and agent rules may go to `main` directly.
- Commit subject: lowercase `area: what it does`.
- `.claude/skills/` has `ship`, `auto-ship` and `review` for everyone on the team.

## Language

Code, commits, issues and docs in English. Numbers as digits. Keep docs short: only what the code cannot show.
