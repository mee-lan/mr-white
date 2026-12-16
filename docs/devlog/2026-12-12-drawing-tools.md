# Drawing tools and camera zoom

P07-M02 turned rectangle, ellipse, and text gestures into drawing events. The first browser check timed out waiting for the Rectangle tool. The workspace now previews a shape locally and queues one command on release or text confirmation. A drag uses the selected object's stable ID and saves its final world position. [Drawing and camera decision](../adr/0012-canvas-gestures-and-camera-zoom.md)

The camera renders the drawing in screen pixels and converts pointer input back into world units. When zooming with Ctrl+wheel, the camera center shifts to keep the same world point under the mouse. The buttons use the viewport center, so the camera center stays put. Both paths use the same scale limits. [ADR 0012](../adr/0012-canvas-gestures-and-camera-zoom.md)

The local browser check drops a committed move's HTTP response, then verifies that retry uses the same key and preserves the board sequence. It holds a second move while another editor deletes the object, then verifies that the move returns a conflict and that History still contains the shape before deletion. The zoom test checks both camera anchors and the saved coordinates of a stroke drawn while zoomed. [Reproduction](../phases/07-drawing-and-history-tools.md#p07-m02)

Sharing decision is Devlog only. The work is local for review.
