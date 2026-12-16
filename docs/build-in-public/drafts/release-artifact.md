# Whiteboard release artifact draft

I put my whiteboard behind Nginx and ran two copies of the same image. The smoke check saved a stroke through one app and saw it arrive on the other. Then it stopped the viewer's app and watched the browser reconnect through the surviving one.

Suggested visual: two browser windows and a cropped terminal showing the write, SSE delivery, and reconnect on different upstreams. Use a synthetic board and hide session data. Alt text: “Two whiteboard app containers behind Nginx. A viewer reconnects to the remaining container after the first stops.”

[Local verification](../../devlog/2026-12-16-release-artifact.md)
