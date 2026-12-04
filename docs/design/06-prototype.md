# Milestone 06 — Prototype and design review

The Figma Workspace page contains 82 pairs of Light and Dark frames, split across desktop and narrow viewports. Each pair retains the same board, role, selected version, and pending state when the theme changes.

| Walkthrough | Desktop | Narrow |
| --- | --- | --- |
| Editor replay and fork | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1069) |
| Editor draw and retry | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1406) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1811) |
| Viewer replay | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-167) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1228) |
| Viewer reconnect | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-710) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1770) |
| Editor confirmed save failure | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2234) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2304) |

## Review and verification

- As Maya, open History, select version `2`, close and reopen History, return live, then fork. The child starts with the source strokes. The next sample stroke affects only the child. Forks from versions `0`, `1`, and `3` also have source-matched confirmations and child destinations.
- As Lee, replay a version and return live while read-only. Use the reconnect starting point to refresh while staying at version `2`.
- In the draw and retry flow, click the canvas to simulate a finished stroke. The prototype shows saving, then an unconfirmed result. Retry leads to the saved frame. The confirmed failure flow has its own starting point.
- Toggle theme on a workspace frame. Desktop Pen detail opens on hover, and touch can open it by tapping. Child lineage opens from its information control. Supporting details stay closed by default.
- Read back 622 native Figma reactions and traversed 36 route checks across both sizes and modes. Added closed History destinations to retain the selected version. Replaced a rejected Figma drag trigger with a click simulation. Browser permission for the authenticated Figma presenter was declined. The reaction graph and rendered frames were checked, and interactive playback in the presenter remains unverified.

## Decision for owner review

Use a dedicated replay state even when the selected version equals the latest. Keep the source version explicit through fork confirmation. The prototype's click represents a finished stroke. The browser implementation needs actual pointer input and independent verification of keyboard focus and touch detail behavior.
