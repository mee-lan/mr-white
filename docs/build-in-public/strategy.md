# Build in Public strategy

I’m documenting how I build Time-Travel Whiteboard as a final-year computer engineering student. The goal is to give software engineering and internship reviewers evidence they can understand and inspect. Each update should explain one decision, failure, or result in my own voice. Share backend and system design work as it lands, and cover distributed systems and cloud delivery as those milestones are verified.

## Where to write

| File or folder | Purpose |
| --- | --- |
| [Engineering devlog](../devlog/README.md) | One short engineering record per meaningful validated milestone. Start with the milestone template and link to existing evidence. |
| `strategy.md` | Use this guide to decide what to share, turn evidence into a draft, and get approval. |
| [Content tracker](content-tracker.md) | Keep the sharing decision, evidence, draft and asset links, review state, and any published URL in one place. |
| [Milestone template](templates/milestone.md) | Capture the result, decisions, lessons, challenges, and checks at handoff. |
| [Technical learning template](templates/technical-learning.md) | Turn one corrected assumption or technical insight into a concrete example and a draft. |
| [Weekly recap template](templates/weekly-recap.md) | Connect related validated work when a week has a coherent story. |
| [Drafts](drafts/README.md) | Keep candidate X copy and visual suggestions for owner review. |

Link to ADRs for architecture decisions, the delivery plan for upcoming work, and [learning notes](../learning-notes.md) for concepts worth keeping. The devlog ties those sources to a specific checkpoint and its evidence.

## At a validated milestone handoff

1. Record what was implemented and what the owner can demonstrate. Cite the issue, merge or local revision, and relevant decisions. Include the trade-off, a concept the owner wants to remember, and any significant bug or challenge and its fix.
2. Record the test or reproduction steps, the observed result, and what the check covers. Include the expected failure when one was observed. Note whether a check was run locally, reported by a PR, or still pending. Label branch-only work, merged work, and deployed releases accurately.
3. Ask whether the result gives readers a distinct story. A new behavior, a design trade-off, a useful failure, or a stronger correctness check can earn a post. Group routine fixes and minor changes into a larger milestone or mark the checkpoint `Devlog only`.
4. For a shareable milestone, draft one X post and suggest a visual that shows the behavior or insight. Link both from the tracker and add the evidence. If there is a separate technical lesson, give it its own angle. Use the weekly recap when related checkpoints tell a story together.
5. Review the wording and the final asset with the owner. Confirm that first-person observations reflect the owner's experience. Get the owner's explicit approval before any post, scheduling action, or other external publication. Record a confirmed publication URL in the tracker after it goes live.

## What to share

Cover product milestones, backend engineering, system design, distributed systems, engineering challenges, testing and infrastructure, and technical concepts learned during development. Pick the category that best fits the insight and keep the cadence driven by verified work.

- Write in the first person with a specific observation and a plain explanation. Use the language you would use with another engineering student. Avoid hype, generic marketing, technology lists, and invented anecdotes or measurements.
- Say what the code does and where it runs today. Call out future work explicitly when it helps orient the reader. Use the test, PR, or measured result to support the claim.
- Aim for one standard X post of 280 characters when practical. Check the final copy in the composer if it includes links or emoji. Use a thread only when readers need several steps to follow the evidence. Use hashtags sparingly.
- Choose a terminal capture, diagram, code snippet, screenshot, GIF, or recording suited to the verified behavior. Label diagrams as illustrations and use an API demo for API-only features. Add short alt text for a visual.
- Before sharing, inspect the text and every frame for credentials, authorization headers, session cookies, CSRF tokens, private links and identifiers, local file paths, and personal information. Use synthetic data and cropped or redacted output. Check that any link you intend to share is publicly accessible.
