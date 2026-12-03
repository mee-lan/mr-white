# Whiteboard design roadmap

Use [Product Discovery](00-product-discovery.md) and the [project brief](../project-brief.md) for product scope. The [Phase 5 UI design plan](../phase-5/ui-design-plan.md) describes the whiteboard fixture, interaction states, and review tasks. The [Phase 5 implementation plan](../phase-5/plan.md) governs the engineering sequence and approval gates.

## Progress

| Milestone | Status | Review evidence |
| --- | --- | --- |
| 00 · Product discovery | Reviewed | [Discovery report](00-product-discovery.md) and [devlog](../devlog/2026-12-03-product-discovery.md) in `0638473`. |
| 01 · Figma workspace and MCP setup | In progress | The intended workspace is confirmed, and the owner can inspect and edit a test layer through the Figma workflow. |
| 02 · UI exploration and visual direction | Queued | Review visual alternatives using the same draw, rewind, and fork story and record the direction chosen. |
| 03 · Low-fidelity wireframing | Queued | Review editor and viewer flows at desktop and narrow sizes with the shared fixture. |
| 04 · Design system and reusable components | Queued | Verify named variables, Auto Layout, reusable components, and variants in Figma. |
| 05 · High-fidelity Figma designs | Queued | Inspect editable native layers for the approved workspace, playback, fork, save, and connection states. |
| 06 · Prototyping and design review | Queued | Walk through editor and viewer tasks, capture findings, and review revisions. |
| 07 · Design-to-code handoff | Queued | Link approved frames, components, variables, interaction notes, and open API decisions. |
| 08 · Frontend implementation | Queued | Follow the engineering plan and verify the approved browser behavior against the API. |
| 09 · Visual QA and testing | Queued | Compare the browser with approved Figma frames and verify interaction, responsive layout, and keyboard access. |

## Current checkpoint

**01.1 · Verify the Figma connection** (3 December 2026). Passed. After the owner switched to Education, the Codex plugin's `whoami` reported tier `student`, seat `View`, and team role `admin`. File-level edit access is pending verification. [Figma plugin setup](https://developers.figma.com/docs/figma-mcp-server/remote-server-installation/#codex) · [Figma access and seat details](https://developers.figma.com/docs/figma-mcp-server/rate-limits-access/)

**01.2 · Set up the design file.** Next, pending owner review of 01.1. Choose the file destination and confirm the owner can reopen one Time-Travel Whiteboard Figma Design file with edit access. Record its link here once the owner approves storing it in the repository.

**01.3 · Verify file access.** In the approved file, read a test frame and make a small native-layer edit. Have the owner inspect the Layers panel and verify the change in Figma. Review the milestone before starting visual exploration.
