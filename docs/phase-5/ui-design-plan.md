# Phase 5 UI design plan

Design the first browser whiteboard after the snapshot checkpoint and before the single-instance browser build. The deliverable is an editable Figma file, a clickable walkthrough, and enough behavior notes to make the implementation choices together. React is the current preference for that later discussion.

## Recommended tools and workflow

| Tool | How we’ll use it | Why it fits |
| --- | --- | --- |
| Paper or a grayscale Figma frame | Sketch two placements for the history controls. Test both against the same draw, rewind, and fork story before choosing one. | Layout is cheap to change while we’re learning what the screen needs. |
| Figma Design, edited manually | Build the chosen workspace and its states. Use Auto Layout for the interface around the canvas, reusable components for repeated controls, and Prototype connections for the walkthrough. | One board has several important states. Designing them together makes it easier to see where controls and status messages should stay consistent. |
| Figma MCP in Codex, optional | Read a specific approved frame, inspect its styles and screenshot, and turn the result into a handoff checklist. Try it on one frame before using it across the file. | Structured layout and values can save transcription work once the design is stable. The designer still decides what should happen when a save fails, a view is historical, or an update is missed. |
| Browser DevTools, after implementation | Reproduce approved states in the browser and inspect layout, zoom, keyboard focus, and network failures. | A browser check reveals behavior that a linked Figma prototype can only represent. |

Use one Figma Design file and one visual direction after the wireframe review. A separate FigJam board or an AI-generated mockup can help if we need to explore more directions, but they add a second artifact to maintain. For this scope, the manual pass is small enough for us to review every decision together. [Figma Auto Layout guide](https://help.figma.com/hc/en-us/articles/360040451373-Guide-to-auto-layout-in-Figma) · [Figma’s explanation of MCP and the agent](https://developers.figma.com/docs/figma-mcp-server/mcp-vs-agent/)

## Pass 1 — Design the interaction in grayscale

1. Create a Figma Design draft called **Time-Travel Whiteboard**. On one page, create sections named **Flows and wireframes**, **Workspace**, and **Handoff**. Make a starting desktop frame at about `1440 × 900` and use `390 × 844` as a narrow-layout check. These are review sizes. The design should adapt between them.
2. Draw the canvas as the largest region. Add a compact header with the board identity, mode, and History control. Review a [collapsible right-side History panel](../design/03-wireframing.md#031--choose-a-history-layout-to-wireframe) that docks at desktop widths and overlays the right edge at the narrow size. Keep the bottom area available for live editor drawing controls.
3. Use a shared fixture in every frame. Version `0` is empty, `1` adds a blue L, `2` adds a red line across it, and `3` adds a green circle. Follow the flow from live at `3` to historical at `2`, then fork and add one stroke to the child. Add the viewer’s version of the same journey.
4. Review the wireframes before styling. Ask someone to point out whether they are live, rewind to `2`, explain which board a new stroke would affect, and return to live without guidance. Choose the layout that makes those answers clearest and record why.

## Pass 2 — Build the workspace and its states

1. Use a vertical Auto Layout frame for the workspace, with a header, a flexible canvas region, and contextual drawing controls. Group version selection and the editor's fork action in the History panel. Stack header controls at the narrow size and check that the mode, selected version, and return-to-live action stay legible when the panel closes. Use the same scene across both sizes so the canvas behavior can be discussed directly.
2. Set up a small visual foundation in the file. Use one text family, a short spacing scale, and named styles for surfaces, text, borders, actions, focus, and status. Keep the interface understated so the strokes and the active history position stand out. Use text or an icon with text for `Live`, `Viewing version 2`, and `Reconnecting` so the meaning survives without color.
3. Make components for repeated buttons, history controls, and status messages. Add only the variants visible in the flow, including an obvious keyboard focus state and disabled states where needed. Annotate the expected tab order and slider arrow-key behavior. Figma is where we review these expectations. The built browser UI is where we test keyboard access and status announcements. [Figma component variants](https://help.figma.com/hc/en-us/articles/360061175334-Create-interactive-components-with-variants) · [W3C slider keyboard pattern](https://www.w3.org/WAI/ARIA/apg/patterns/slider/)

Start with the states below. Reuse the same workspace frame and add variants or annotated copies as needed. Show separately which version is displayed, whether the user can edit, and whether the app is up to date.

| State | What the design should show |
| --- | --- |
| **Loading, empty, and unavailable** | A clear loading or failure message. An empty editor board offers a next action. An empty viewer board describes what they can see. Keep these distinct from history at version `0`. |
| **Live editor** | Save progress and a clear failure state with a retry action. Keep an unconfirmed stroke distinguishable from a saved one. A retry after an uncertain result represents the same intended save. |
| **Live viewer** | A visible read-only state with working history controls. The viewer can follow the board and has no save or fork action. The server continues to enforce permissions. |
| **Historical view** | The selected version, a return-to-live action, and an editor’s fork action. While a collaborator saves `3`, the historical view at `2` stays at `2`. Show the new board head when it is known. |
| **Fork** | The source board and chosen version before confirmation. After success, show the child workspace and its source so a new stroke clearly belongs to the fork. Include failure feedback that preserves the selected version. |
| **Reconnecting** | Keep the last rendered board visible and indicate that it may be stale. Show when catch-up completes. Discuss what happens to an in-flight save separately from what the user sees when only live updates are interrupted. |

### Final-design copy and disclosure

Let the drawing, control grouping, familiar icons, and visible state changes carry the interface. Keep persistent copy concise. Show the board identity, displayed version and mode, read-only status, and any save or connection issue that needs attention. Keep recovery actions easy to find.

Move supporting explanations, shortcuts, and secondary details to tooltips on hover and keyboard focus. Provide a tap-accessible disclosure for the same information on touch devices. Give each icon-only control an accessible name. In design review, verify that the main tasks are understandable with the details closed and that the extra information can be reached with a pointer, keyboard, and touch.

## Pass 3 — Prototype, review, and hand off

1. In Figma’s **Prototype** tab, connect the live frame to the historical frame with a sample history interaction. Connect **Return to live** back to the live frame. Connect **Fork this version** to its confirmation and then to the child frame. Create a second flow starting at the viewer frame. Use simple transitions and fixture frames to represent sample slider positions. [Figma prototyping guide](https://help.figma.com/hc/en-us/articles/360040314193-Guide-to-prototyping-in-Figma)
2. Run the prototype once as Maya the editor and once as Lee the viewer. Ask where they would draw, what they expect to happen to the green circle when they rewind, and how they know they’re on a fork. Also walk through a save failure and a reconnect using the documented states. Capture feedback in Figma comments or on a short handoff note. Make one revision pass and repeat any task that was unclear.
3. Leave the implementation handoff with links to the approved desktop and narrow frames, the prototype starting points, the state table, and the token and component names used in the file. Separately list the API questions surfaced by the design. In particular, verify how the browser learns the committed head, how it determines the viewer role, and how it pairs the displayed board with a sequence cursor when live updates arrive. [Phase 5 implementation plan](plan.md)

### Optional MCP handoff

1. When there’s an approved frame to inspect, connect the Figma plugin in Codex and sign in with an account that can access that design file. The official remote server setup is the alternative if we choose to configure MCP directly. Figma lists tool access and limits by plan and seat. [Codex setup in Figma’s remote MCP guide](https://developers.figma.com/docs/figma-mcp-server/remote-server-installation/#codex) · [Figma access and limits](https://developers.figma.com/docs/figma-mcp-server/rate-limits-access/)
2. Right-click the approved desktop frame in Figma and choose **Copy link to selection**. Share that frame link in Codex. Ask for the layout, style values, components, and screenshot for that selection. Compare the result against one visible spacing value and one named component in Figma before using it for the rest of the handoff. [Figma MCP tools and prompts](https://developers.figma.com/docs/figma-mcp-server/tools-and-prompts/)
3. Use a prompt like the one below. If MCP setup or access gets in the way, use the selected frame links, exported PNGs, and the written behavior notes as the handoff.

> Read this Figma frame [paste selection link] and create a handoff checklist. Identify the workspace layout, reusable controls, text and color styles, spacing, and the annotations for live, history, and viewer behavior. Compare with the narrow frame [paste link] and list anything the design leaves ambiguous. Keep the result framework-neutral. Do not edit the design or write implementation code.

The design checkpoint is ready for review when someone can complete the draw, rewind, return-to-live, and fork walkthrough, recognize the viewer and reconnect states, and find the same controls at the narrow size. After that review, choose the React implementation stack, rendering approach, styling, and test tools in a separate discussion.
