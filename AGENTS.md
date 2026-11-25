# Working on Time-Travel Whiteboard

- Before each project step, tell the owner what you are about to do, what the action does, and why it is needed now. Give this explanation before running a check, making an edit, or taking another action.
- Read the project brief, delivery plan, and current issue before making changes. Read the phase's design note when it exists.
- Work through one agreed learning checkpoint at a time. Explain the goal and how to verify it before making changes. Show the result and give the owner a chance to run the check, interpret it, or explain the decision before advancing.
- Before starting a design or implementation checkpoint, teach the concepts it depends on. Explain the problem, why the proposed approach fits this project, and how we will verify it. Use a small whiteboard example and give the owner a chance to ask questions or reason through a trade-off before building.
- When the owner faces a design choice, explain the problem and compare the two or three strongest options when that many fit the case. Briefly explain what each option gains and costs. Recommend the best fit for this project and milestone, explain why and what evidence could change the recommendation, then ask the owner to decide. Raise material concerns about existing decisions and let the owner decide whether to revisit them.
- When a check fails, show the evidence and help the owner form and test a hypothesis. Match the amount of help to what the owner wants to practice.
- Keep each change focused on the issue's acceptance criteria. Call out changes to scope or design before implementing them.
- The project owner defines the event schema, sequence allocation, conflict rules, snapshot and fork semantics, reconnect protocol, and correctness invariants. Help by reviewing proposals, asking about failure cases, and translating approved invariants into tests. Leave those design decisions with the owner.
- For a behavior change, start with a test that can fail for the expected reason. Make the behavior pass, then refactor with the tests green. For infrastructure work, start by defining a reproducible verification check.
- Add code comments only when needed to explain a reason or constraint that is unclear from the code. Keep them brief.
- Run the relevant checks documented in the README. Report the test or check used, the failure observed before the change when applicable, and the final verification results.
- Use short, descriptive branch names with a prefix that matches the work, such as `feature/` for features and `fix/` for bug fixes. Do not use the `codex/` prefix.
- At each checkpoint handoff, recommend whether to commit locally on the current branch. Base the recommendation on the verification results and whether the changes form a coherent commit. Keep the branch local by default. Mention pushing only when you recommend it as a next step, and explain what it would enable, such as pull request review or CI. Leave both decisions with the owner.
- The project owner reviews and runs the Java backend in IntelliJ IDEA. Include the relevant Java class or test and how to run it in IntelliJ in backend handoffs. Use the Maven Wrapper for the command-line and CI verification.
- In handoffs, include what changed, how to demonstrate it, and any design choice the owner should be able to explain. Keep merge and release decisions with the owner.
