# Whiteboard design roadmap

Use [Product Discovery](00-product-discovery.md) and the [project brief](../project-brief.md) for product scope. The [Phase 5 UI design plan](../phase-5/ui-design-plan.md) describes the whiteboard fixture, interaction states, and review tasks. The [Phase 5 implementation plan](../phase-5/plan.md) governs the engineering sequence and approval gates.

## Progress

| Milestone | Status | Review evidence |
| --- | --- | --- |
| 00 · Product discovery | Reviewed | [Discovery report](00-product-discovery.md) and [devlog](../devlog/2026-12-03-product-discovery.md) in `0638473`. |
| 01 · Figma workspace and MCP setup | Complete | Codex created a native test frame, and the owner edited its label and confirmed the frame resized. [Setup devlog](../devlog/2026-12-03-figma-setup.md) |
| 02 · UI exploration and visual direction | Complete | The owner approved [Canvas first](02-visual-direction.md#023--review-the-direction) for wireframing. |
| 03 · Low-fidelity wireframing | Complete | Owner-approved desktop and narrow [wireframes](03-wireframing.md), with final-design copy feedback recorded. |
| 04 · Design system and reusable components | Complete | [Verified foundations, controls, and patterns](04-design-system.md) in Light and Dark. |
| 05 · High-fidelity Figma designs | Complete | [Editable workspace and state frames](05-high-fidelity.md) checked at desktop and narrow sizes in Light and Dark. |
| 06 · Prototyping and design review | Complete | [Native prototype flows](06-prototype.md) and verified route graph. Presenter playback remains unverified. |
| 07 · Design-to-code handoff | Complete | [Layout, controls, browser and API handoff](07-design-to-code.md) reviewed against four MCP renders. |
| 08 · Frontend implementation | Board read contract verified | The [snapshot and board read checks](../phase-5/plan.md#current-checkpoint) passed. React, TypeScript, Vite, and Konva are approved. Review the first browser check before construction. |
| 09 · Visual QA and testing | Queued | Compare the browser with approved Figma frames and verify interaction, responsive layout, and keyboard access. |

## Current checkpoint

**01.1 · Verify the Figma connection** (3 December 2026). Passed. After the owner switched to Education, the Codex plugin's `whoami` reported tier `student`, seat `View`, and team role `admin`. [Figma plugin setup](https://developers.figma.com/docs/figma-mcp-server/remote-server-installation/#codex) · [Figma access and seat details](https://developers.figma.com/docs/figma-mcp-server/rate-limits-access/)

**01.2 · Set up the design file.** Passed. The owner created the Time-Travel Whiteboard Design file in Figma after MCP creation returned `Invalid planKey` for the Education team. Codex read Page 1, and the owner confirmed browser edit access. Record the file link here once the owner approves storing it in the repository.

**01.3 · Verify file access.** Passed. Codex created **MCP setup check** on Page 1 and read back the horizontal Auto Layout frame and its native **Live** text child. The owner edited the label and confirmed the frame widened to fit it.

**02.1–02.2 · Choose a direction and build the study.** The owner selected Canvas first. Codex built and checked the editable [historical replay study](02-visual-direction.md#022--build-the-figma-study).

**02.3 · Review the direction.** Passed. The owner approved [Canvas first](02-visual-direction.md#023--review-the-direction). Use its review questions in the wireframe walkthrough.

**03.1 · Choose a history layout to wireframe.** Passed. The owner approved the [history panel wireframes](03-wireframing.md#031--choose-a-history-layout-to-wireframe) at desktop and narrow sizes.

**03.2 · Wireframe the editor, viewer, and fork flow.** The [desktop and narrow wireframes](03-wireframing.md#032--wireframe-the-editor-viewer-and-fork-flow) passed the layer and preview checks. The owner approved proceeding to feedback.

**03.3 · Wireframe feedback and review.** Passed. The owner approved the [save and connection wireframes](03-wireframing.md#033--wireframe-feedback-and-review) and asked for fewer persistent explanations in the final design. [Wireframing devlog](../devlog/2026-12-03-wireframing.md)

**04.1 · Choose the design system foundation.** The owner requested a system reusable across future projects with Light and Dark modes. The [foundation decision](04-design-system.md#041--choose-the-foundation) uses shared primitives, semantic modes, and Lucide for standard icons. The next checkpoint builds and verifies those variables in Figma.

**04.2 · Build and verify the variables.** The [Light and Dark foundations](04-design-system.md#042--build-and-verify-the-variables) passed the Figma mode switch, alias isolation, binding, preview, and contrast checks. The owner approved proceeding to components.

**04.3 · Build the component dependencies.** Passed. The owner approved the [control sets and themed instances](04-design-system.md#043--build-the-component-dependencies) after the layer, property, sizing, and preview checks.

**04.4 · Compose and review.** Passed under the owner's delegated review. The [History and fork patterns](04-design-system.md#044--compose-and-review) passed the nested instance, theme propagation, layout, and preview checks at desktop and narrow sizes.

**05.1 · High-fidelity workspace.** Passed. [Workspace, replay, fork, save, and connection frames](05-high-fidelity.md) passed layer, control, layout, and render checks.

**06.1 · Connect prototype flows.** Passed. [Ten prototype starting points and 36 route checks](06-prototype.md) preserve role, mode, and board identity. Presenter browser access was declined.

**07.1 · Design-to-code handoff.** Passed under delegated review. The [handoff](07-design-to-code.md) records reference frames, state and API contracts, and browser verification. This is the stop point for design work. The owner will review the implementation plan before engineering resumes. Phase 5 snapshot replay verification is the prerequisite for the browser build.
