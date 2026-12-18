---
name: code-review
description: Review code changes for material defects or audit repository consistency, specification conformance, and obsolete paths. Use when the user requests a review or audit, or for an independent post-implementation risk review. Do not run automatically on routine local edits.
---

# Code Review

For a repository or revision-range consistency audit, follow [the audit guide](references/repository-consistency.md) for scope and evidence rules, and apply the severity and reporting rules below.

## Mode Selection

- **Mode 1 — Review / Audit (default, read-only):** Do not edit files, commit, or mutate repository state unless the user explicitly asks for fixes or publication.
- **Mode 2 — Applying Review Findings:** Only when the user asks to address findings. Independently verify each finding against the code, specification, and tests before editing; keep repairs scoped to the reviewed change unless the user expands scope.

## When to Request Independent Review

- Request independent review when the user asks for it, when a material change affects architecture, public contracts, permissions, persistent state, concurrency, recovery, or cross-component interactions, or when a specific uncertainty warrants a second assessment.
- Base review depth on risk. Routine documentation, formatting, generated files, mechanical renames, straightforward test edits, and small fixes with focused coverage need targeted verification rather than a full review.
- Start with the diff and the invariants it touches. Follow affected contracts beyond the diff; expand to architectural depth when the design itself is in question.
- Give an independent reviewer the exact diff or files, intended behavior, affected boundaries and invariants, requested depth, and any concrete question to resolve.

## Review Procedure

1. **Establish the basis:** Identify base and candidate before evaluating findings. Use the user's stated base when provided; for a PR, use its target and candidate diff; for uncommitted work, include relevant staged, unstaged, and new files.
2. **Trace contracts beyond the diff:** Read the surrounding implementation, specs, and tests. Trace affected inputs, side effects, permissions, persistence, performance, and observability as applicable.
   - For changes to shared components, utilities, styles, or types, inspect every consumer across the repository, including unchanged callers and sibling apps or packages. Verify defaults, overflow and truncation, layout, and API assumptions at the call sites.
   - For cross-layer or cross-language integrations, read the actual peer implementation. Check frontend error handling, SDK and wire contracts, and third-party behavior against the real producer; verify missing and unreachable cases there.
   - When styles or wrappers target an underlying shared primitive or internal slot (for example `[data-slot=...]`), read the primitive's source definition as well as its callers. Check whether new painting or clipping rules (`mask-image`, `clip-path`, `overflow`, `filter`, `transform`) clip or fade focus rings, shadows, outlines, or positioning owned by the primitive.
3. **Walk the lifecycle:** For changed stateful or async behavior, explicitly check these five slices:
   - **Cold cache / loading:** Mount before async data resolves; check whether a late render swaps the UI mid-input or loses focus or input.
   - **Partial failure:** Let one query or service succeed while another fails; check what remains usable and how the failure is surfaced.
   - **Round trips and toggles:** Trace `A → B → A` during debounce and transitions to and from `undefined` or `readOnly` where applicable.
   - **Cache lifetime and recovery:** Trace inherited `staleTime` and cache policy. Verify stale failures or results can recover through explicit retry or revalidation without input edits or a page refresh.
   - **Concurrency, cancellation, and superseding:** Check out-of-order completion. Superseded or cancelled requests must not overwrite newer state; defaults must fail closed where a safety or permission invariant requires it.
4. **Check coupling and scope guards:** Flag branches keyed to external error text, CSS selectors that rely on a sibling's internal DOM order, and dynamic lookup or i18n keys that bypass static checks. Verify that local identifiers match only within their group or namespace and that path comparisons use canonical paths when symlink aliases affect identity.
5. **Sweep observable invariants and leftovers:**
   - **Accessibility:** Check actual announcement and keyboard behavior, not just attributes. Look for duplicate alerts or content missed when `role="alert"` is added after mount, hidden or clipped focus indicators (including inset rings or shadows under masks or overflow), unintended focus traps, tab order when all controls in a group are disabled, and focus loss or focus stealing across async transitions. Controls that become temporarily unavailable while pending drop focus when switched to native `disabled` or remounted under a conditional wrapper; restoring focus later from a global fallback such as `document.activeElement === document.body` steals focus if the user moved to another control that then blurred or unmounted. Prefer keeping the control focusable with `aria-disabled`, `aria-busy`, and an activation guard.
   - **Invariant symmetry:** Whenever the diff introduces a safeguard or workaround on one changed surface (such as moving `:focus-visible` outside a mask, guarding an early return, or cancelling stale work), enumerate every sibling surface modified by the same change and verify whether the same invariant applies there too.
   - **Design system:** Verify semantic error foreground tokens against the applicable WCAG AA contrast criterion on their rendered backgrounds; accent or border tokens do not establish text contrast. Keep responsive breakpoints in the owning styling layer.
   - **Closure and tests:** Check for unreachable branches, orphaned i18n keys, and unused props or CSS. Cover pure business rules and edge combinations exhaustively with fast unit tests; use UI and integration tests for core flows and boundary regressions.
6. **Falsify before reporting:** Try to disprove each suspect against actual definitions, callers, guards, contracts, and tests. Drop candidates that the code disproves or the evidence cannot support. Stop once the affected paths and invariants are covered.

## What Qualifies as a Finding

- In a change review, report issues the change introduces, makes materially worse, or must address to deliver the requested behavior. Raise an existing defect only when the change worsens it or starts relying on the broken behavior.
- In a full audit, established defects in the requested scope qualify even when they predate the target revision.
- Every finding needs an exact `file:line`, a concrete trigger sequence or state path, an observable consequence tied to the reviewed change or audit scope, and the smallest coherent fix. Keep speculative risks, style preferences, cosmetic nitpicks, and unrelated refactors out of findings.

## Severity Levels

| Priority | Use when |
| --- | --- |
| P1 | Merge blocker: a security boundary violation, data loss or corruption, or a broken critical workflow or invariant. |
| P2 | Demonstrable non-blocking functional defect, such as a cross-consumer regression, stale cache or broken recovery, or an accessibility failure. |
| P3 | Concrete coupling, hygiene, or test weakness with a demonstrable maintenance cost or regression risk. |

- Use P1 only when the evidence establishes the blocking consequence.
- A missing test warrants a finding only when you can name a specific concrete regression risk.

## Output Format

Report findings in severity order (`P1` -> `P3`). Keep praise, narration, and generic advice out of the output.

```markdown
## Review Basis
- Base / Candidate: <ref or scope>

## Findings
- **[P1] <Short title>** — `<path>:<line>`
  - **Trigger:** <Concrete sequence of inputs or states that reaches the defect>
  - **Impact:** <Observable effect and its connection to the change or audit scope>
  - **Minimal fix:** <Smallest coherent remedy>

## Audited & Confirmed Clean
- <Critical boundary or invariant verified directly in code and the evidence that confirms it. Omit if none were confirmed.>

## Discussion Needed
- <Material unresolved decision on behavior, scope, architecture, or merge readiness; state available evidence and what depends on it. Omit section if none.>

## Verification Gaps
- <Only mention unverified checks that materially affect confidence. Omit section if none.>
```

- With zero findings, report `No actionable findings.` alongside the review basis, confirmed boundaries, and any material verification gaps. Name only paths actually verified; do not infer broader coverage.

## Applying Review Findings (Mode 2)

- Treat incoming review feedback as evidence to verify, not blind instructions. Confirm each finding against code, specs, and tests before changing code; explain disagreements when they materially affect correctness or scope. When a finding suggests multiple remedies, choose the one that preserves the root invariant rather than patching its downstream symptom.
- Reopen review before publishing whenever post-review fixes introduce or alter control flow, async/stateful behavior, or test assertions. Do not bundle unreviewed fixes directly into PR publication.
