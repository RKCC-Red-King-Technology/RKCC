# RKCC Studio — Permanent Agent & Contributor Rules

All contributors and coding agents working inside `modules/studio/` must strictly follow these rules across every milestone.

## Repository & Scope Safety

1. **Inspect existing code before modifying it.** Never assume file contents, class names, or behaviors without reading the actual files.
2. **Never modify unrelated modules.** Keep `src/java/editor/` and unrelated compiler modules (such as `modules/boolean/`) untouched unless explicitly instructed and approved.
3. **Maintain modular architecture.** Keep JavaFX UI components (`rkcc.studio.ui.*`), application/domain services (`rkcc.studio.workspace`, `rkcc.studio.settings`, `rkcc.studio.commands`), and future integration adapters cleanly separated.
4. **Avoid empty stubs and fake placeholders.** Do not add unimplemented classes or decorative fake UI widgets. Clearly label unimplemented features as `Pending`.

## Engineering Honesty & Verification

5. **Implement real functionality rather than decorative mockups.** Actions exposed to users must either perform real I/O/state changes or be transparently marked as pending.
6. **Never display fake terminal output, fake test results, or fake Git information.** Empty states (such as Recent Projects before opening anything) must be honestly empty.
7. **Compile and test every milestone.** Run `mvn clean verify` inside `modules/studio/` and ensure all tests pass after final edits.
8. **Launch the desktop application after every UI milestone.** Run `mvn javafx:run` and verify startup, layout, resizing, theme rendering, and implemented actions.
9. **Demonstrate implemented functionality and capture real application screenshots** under `modules/studio/docs/screenshots/milestone-XX/` when supported by the environment. Never substitute generated mockups for running application screenshots, and never claim visual verification unless the running window was actually displayed and inspected.
10. **Fix visual defects before committing.** Inspect layout alignment, contrast, clipping, and window resizing before finalizing a milestone.

## Git & Timekeeping Integrity

11. **Follow granular incremental Git commits starting with Milestone 05.** Preserve Milestones 01–04 and all existing commits as-is; never rewrite history. Prefer one independently meaningful file per commit, or group tightly dependent files only when necessary to keep the repository buildable. For each component: inspect dependencies, implement, review diffs (`git diff --check`), run relevant tests, fix defects, explicitly stage relevant files (`git add <file>...`), commit locally with Conventional Commits (`feat`, `fix`, `refactor`, `test`, `docs`, `style`, `perf`, `build`, `chore` with descriptive scopes), and verify the commit before moving to the next component.
12. **Use accurate system timestamps.** Record actual start, end, and elapsed durations in `docs/WORK_LOG.md`.
13. **Never manipulate the system clock or Git timestamps, insert artificial delays, batch commits retrospectively, create empty commits, or inflate commit counts.**
14. **Never misrepresent AI-assisted work as human-only work, and never commit personal extension inventories, private paths, credentials, third-party extension packages, or build outputs.**
15. **Never push automatically.** Only create local commits as instructed; never push to `origin` or `upstream` without explicit user approval.
16. **Stop after completing the assigned milestone.** Wait for user review and approval before starting the next milestone.
