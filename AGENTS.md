# Working on Time-Travel Whiteboard

## Before starting

- Read `PLAN.md`, `docs/README.md`, and the relevant phase plan. Identify the active milestone, dependencies, acceptance criteria, and next action.
- Inspect the working tree, relevant code, existing tests, and applicable ADRs. Preserve existing edits and stay within the agreed scope.
- Explain the intended increment, why it is needed, and how it will be verified before acting. Use a small whiteboard example when a concept needs explanation.
- Before a design or implementation checkpoint, give the owner a short list of topics to learn for that increment. Explain what each concept solves, why it matters here, and how the work will demonstrate it. Give the owner a chance to ask questions or reason through a trade-off before building.
- When asking the owner to choose among options, put the preferred option first, label it **(Recommended)**, and briefly explain why it fits the project.

## During work

- Follow the shared engineering workflow in `docs/README.md`. Execute authorized work and routine reversible decisions without repeated approval requests.
- Keep one implementation milestone active by default. Record progress, blockers, and material deviations in its phase plan. Update existing authoritative documents instead of creating parallel plans.
- The owner decides material changes to scope, event schemas, ordering, conflict rules, snapshot/fork semantics, reconnect guarantees, and correctness invariants. Present evidence and alternatives before implementing a new decision in these areas.
- For behavior changes, start with a meaningful failing check, make it pass, and refactor with checks green. For documentation or infrastructure, define reproducible verification. Keep changes focused and comments useful.
- Use descriptive `feature/`, `fix/`, or `docs/` branches. Follow existing session authorization for commits and pushes. Keep merge, release, and external publication decisions with the owner.
- Update API annotations, API documentation, and relevant contract checks together when the API changes. Consult `docs/design/` for UI work and follow the applicable Figma workflow for design changes.
- Teach unfamiliar concepts as they come up. Connect them to the code, a small whiteboard example, or a failing check, and explain the evidence behind the fix. Offer an IntelliJ debugger walkthrough when runtime state helps understanding. Pause for practice when the owner requests it.

## At handoff

- Run the relevant README checks and review the diff. Report the observed failure when applicable, verification results, limitations, and how to demonstrate the result.
- Update phase tasks and evidence. Use review until integration, then completed after verified merge. Point to the next actionable milestone.
- Include the relevant Java class or test and IntelliJ run instructions for backend work. Use the Maven Wrapper for CLI and CI checks.
- At meaningful milestone handoffs, give the owner one or two interview questions about the work and the key points to explain. Cover the problem, the chosen design and its trade-off, and the check that proved it works.
- Recommend a coherent commit or PR when appropriate. After merge, retain worthwhile concepts in `docs/learning-notes.md` as a concise interview study guide. Use plain language, project examples, and links to relevant code or tests. For meaningful validated milestones, follow `docs/build-in-public/strategy.md` and record a concise devlog. External publication requires explicit authorization.
