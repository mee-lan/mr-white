# Design references

[Workspace behavior](workspace.md) owns current interaction and layout requirements. [Design system](design-system.md) owns tokens, typography, component patterns, and compact controls. [Phase 04](../phases/04-browser-workspace.md) owns implementation tasks and progress. Future feature phases extend these references as needed.

## Recorded verification

The approved Slate frost migration covered 164 editable frames at 1440 × 900 and 390 × 844 across Light and Dark. Recorded checks include frame bounds, representative renders, 44 px control targets, 622 existing reactions, 128 History replay links, 32 fork-dialog destinations, and 310 new detail reactions. These are historical design checks. Interactive presenter playback remains unverified.

Browser verification separately covers pointer and emulated touch drawing, keyboard focus and History navigation, light and dark themes, desktop and narrow sizes, save recovery, and the fork journey. The application uses a single History rail and shows fork lineage in the child header to readers with parent access. The Figma examples also include parent branch lanes. Figma's drawing click uses fixture ink. Live browser checks use actual pointer events and saved strokes. [Browser verification evidence](../phases/04-browser-workspace.md#p04-m04)

## Current design dimensions

Desktop header height is 52 px with 24 px insets. Narrow live/replay headers are 50/98 px with 12 px insets. History overlays at 272 px desktop and 248 px narrow. Controls use 44 px targets around 36 px surfaces, History rows are 48 px, and compact action text is 13 px. Recovery text uses 14 px. Slate frost floating surfaces use 12 px backdrop blur. Dark History uses a denser 95% fill, with recorded modeled minimum contrast of 4.64:1. Recheck contrast when surfaces or content change.

## Design evidence links

The following links preserve approved references and earlier explorations. Earlier sizes and treatments explain evolution. Current implementation requirements live in workspace.md and design-system.md.

- [Workspace page](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=29-562)
- [Desktop editor](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-85)
- [Narrow viewer](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2778)
- [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2)
- [Dark](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2670)
- [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1152)
- [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-232)
- [Confirmation](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-443)
- [New child](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1563)
- [Dark reconnecting](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2433)
- [Unconfirmed save](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1683)
- [Figma comparison](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=51-560)
- [first comparison](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=59-3)
- [Light and Dark tone comparison](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=64-263)
- [narrow review](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=66-475)
- [Figma samples](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=68-716)
- [Desktop detail prototype](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=68-1134)
- [Narrow detail prototype](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=68-1150)
- [16 editable Figma samples](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=81-1091)
- [six edge-case samples](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=87-2009)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1069)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1406)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1811)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-167)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1228)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-710)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1770)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2234)
- [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2304)
- [compact workspace control gallery](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=86-924)

## Workspace state matrix

| State | Desktop | Narrow |
| --- | --- | --- |
| Live editor | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2) | [Dark](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2670) |
| Historical editor | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-85) | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1152) |
| Read-only viewer | [Light](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-232) | [Dark](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2778) |
| Fork confirmation and child | [Confirmation](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-443) | [New child](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1563) |
| Save and connection | [Dark reconnecting](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2433) | [Unconfirmed save](https://www.figma.com/design/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1683) |

## Prototype starts

| Walkthrough | Desktop | Narrow |
| --- | --- | --- |
| Editor replay and fork | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-2) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1069) |
| Editor draw and retry | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1406) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-1811) |
| Viewer replay | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-167) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1228) |
| Viewer reconnect | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-710) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=30-1770) |
| Editor confirmed save failure | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2234) | [Start](https://www.figma.com/proto/x1TH4xTpyyfPWdSkUHz1AC/Time-Travel-Whiteboard?node-id=31-2304) |
