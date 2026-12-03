# Milestone 04 — Design system and reusable components

Build a reusable Figma foundation with Light and Dark modes for the approved [Canvas first wireframes](03-wireframing.md). Apply the [copy and disclosure guidance](../phase-5/ui-design-plan.md#final-design-copy-and-disclosure) when choosing component states and examples.

## 04.1 · Choose the foundation

1. **Variables** store shared values such as a surface color or control spacing. Figma layers bind to the variable so a change can reach every place that uses it.
2. **Semantic roles and aliases** give values a purpose. For example, `surface/canvas` and `surface/panel` can reference the same white today, then diverge if the History panel needs more separation.
3. **Components, variants, and instances** turn those roles into controls that can be reused. A History control can share one component across desktop and narrow, with distinct states for focus and an open panel.

| Foundation option | Trade-off |
| --- | --- |
| Direct role variables | Store a value directly in each named role. This is quick to inspect and needs fewer variables. Roles with the same value can drift if we update them independently. |
| Small palette and semantic aliases | Bind repeated surfaces, borders, text, and spacing to a common set of values through named roles. This allows coordinated updates and selective changes such as a panel tint, at the cost of a second level of names. |

Use a **shared palette and semantic aliases with Light and Dark modes**. Keep raw color, spacing, and radius values in a primitives collection. Give the semantic colors collection a Light and a Dark mode, with the same role names in both. Bind components to roles such as `surface/canvas`, `surface/panel`, and `text/strong`. Components can inherit the frame's mode, so changing a theme does not require a duplicate component. Keep spacing, radius, and typography shared where the same value fits both modes. [Figma variable modes](https://help.figma.com/hc/en-us/articles/15343816063383-Modes-for-variables)

Start in the existing Design file with separate Foundations and Components pages. Keep the common roles and controls free of whiteboard-specific names. Keep replay, version, and fork behavior in whiteboard patterns that compose the common controls. Use stable, framework-neutral variable names so another project can map the same roles to its own palette. Review the publishing destination and permissions when a second project needs to consume the library. [Figma variables and collections](https://help.figma.com/hc/en-us/articles/15145852043927-Create-and-manage-variables-and-collections)

### Asset decision

| Approach | Fit for this project |
| --- | --- |
| Build every asset | Gives full control and takes time to draw and maintain familiar icons with consistent geometry. |
| Adopt a full kit | Figma's Simple Design System is a relevant responsive web reference and includes an MIT-licensed React example. Material 3 offers a broader, established kit. Either would still require whiteboard-specific patterns and fitting its visual conventions to Canvas first. [Figma Simple Design System](https://github.com/figma/sds) · [Material Design 3](https://m3.material.io/) |
| Own the system and reuse standard icons | Use **Lucide** for familiar actions such as Pen, History, and Close. Import only the needed icons as editable vectors and retain the applicable license notices. Own the palette, typography roles, spacing, controls, and whiteboard-specific patterns. Keep the two full kits as references. [Lucide license](https://lucide.dev/license) |

Choose the third approach. Inventory and reuse the existing team Body style if it fits the type scale. Keep user stroke colors as board content and check fixture legibility on both canvas surfaces.

## 04.2 · Build and verify the variables

Create the scoped variables and compatible text styles in the Design file. Bind one sample layout to the semantic roles and render it in both modes. Check that canvas, panel, text, borders, action, focus, and status change correctly. Temporarily change the panel role, verify that its specimen updates and the canvas keeps its own color, then restore the value. Confirm names, scopes, aliases, and bindings in Figma. Verify contrast for normal text and essential control and state cues against their actual backgrounds in both modes. [WCAG 2.2 contrast requirements](https://www.w3.org/TR/WCAG22/#contrast-minimum) · [Non-text contrast](https://www.w3.org/TR/WCAG22/#non-text-contrast)

Built the **Foundations** page in the existing Design file. It has 40 raw values in **Primitives**, 22 semantic color roles in **Theme** with Light and Dark modes, 11 shared numeric roles in **Layout**, and four local Inter styles for heading, label, body, and metadata text. The semantic variables carry CSS names for the later code handoff.

In **Theme foundations**, both previews use the same canvas, panel, text, action, status, and focus bindings. Switching the same frame from Light to Dark changed the canvas from `#FFFFFF` to `#101820` and the panel from `#F8FAFC` to `#17212E`. Temporarily repointing the Light panel to white changed only the panel. The alias was restored. The rendered preview and layer checks passed, including the 2 px focus outline bound on all sides. All 19 color pairs tested in each mode met their selected contrast targets. The specimen blue was adjusted to `#2B63CA` after the original sample blue missed the 3:1 target on the dark canvas.

For owner review, select **Theme preview · Light**, switch its **Theme** mode to Dark in the Appearance panel, and switch it back. Check that the canvas, panel, primary action, statuses, and focus ring change together while the layout and stroke colors stay consistent. Approve this checkpoint before building components.

## 04.3 · Build the component dependencies

Start with buttons and icon controls, a version selector, a status indicator, and a short tooltip or disclosure pattern. Keep Light and Dark in the color modes, and use component variants for interaction states such as focus and disabled. For icon-only controls, specify their accessible names. Show optional explanations through hover, keyboard focus, and a tap-accessible disclosure. Keep short live, historical, and recovery cues visible when details are closed.

Built the **Components** page with five native sets and 27 variants: **Button** (primary and secondary states), **Icon button** (including selected and disabled with an Icon swap property), **Version option** (including selected with keyboard focus), **Status indicator** (four tones with icon and label), and **Supporting detail** (tooltip and popover). The version option instances can be composed into a selector with the required number of positions. Eight Lucide icons are reusable editable components. The icon source and applicable ISC and MIT notices are in their descriptions. [Lucide license](https://lucide.dev/license)

**Control component review** contains 29 linked instances per theme. Codex verified nested icon instances, label and icon overrides, token bindings, and rendered previews. Default and focused controls keep the same bounds around a 44 px target so focus leaves neighboring controls in place. The tooltip and popover examples show the intended presentations for later interaction wiring.

The owner approved the control gallery on 3 December 2026. To repeat the check, select **Pen selected** and inspect its **Icon** property, then compare a default and focused button in either theme. The focus outline stays within the same control footprint. Supporting detail has its own presentation alongside the trigger.

## 04.4 · Compose and review

Compose the History panel and fork confirmation from instances of the approved controls. Use Auto Layout and present a compact set of desktop and narrow examples in both modes. Verify that a variable change propagates to linked instances, that the selected version and confirmation actions stay readable at the narrow size, and that the owner can identify state and primary actions with details closed. Record the owner review before advancing to high-fidelity designs.

Built **History panel** with Editor and Viewer variants. Both use linked Version option instances. The Editor variant adds the shared **Fork this version** button. The workspace determines whether the panel docks or overlays. Built **Fork confirmation** with editable **Source board** and **Source version** properties and Ready, Creating, Failed, and Unconfirmed variants. Creating disables confirmation, Failed offers **Try again**, and Unconfirmed offers **Back to history** because the child may already exist.

The desktop and 390 px narrow galleries show the same component sets in Light and Dark. Codex verified nested instances, role and state properties, text and control bounds, and rendered previews. A temporary Light primary-action alias change updated both the selected version and **Create fork** while Dark kept its own value. The alias was restored.

For owner review, compare Editor and Viewer History in the narrow gallery, then compare Failed and Unconfirmed. Check which actions are available in each state and whether the source board and version stay clear with supporting details closed.

Milestone 04 passed the delegated review on 3 December 2026. The [design system devlog](../devlog/2026-12-03-design-system.md) records the checks and decisions for owner review after Milestone 09.
