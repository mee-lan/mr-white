# Milestone 06 — Interactive prototype

- **What changed** — Connected editor, viewer, replay, fork, save, and reconnect flows at desktop and narrow sizes. [Prototype starts and review](../design/06-prototype.md)
- **Decision and trade-off** — Match each Light frame with its Dark equivalent to keep the current state when changing theme. Additional frames also keep the selected version when History closes and the source version when a fork opens.
- **What we learned** — A prototype can show the visible result of a stroke, and pointer capture and persistence still need implementation tests.
- **Challenge and fix** — Figma rejected the instant drag reaction. The draw fixture uses a click to represent a finished stroke. The browser presenter origin approval was declined, so review used the native reactions and rendered frames.
- **Verification** — Ten saved flow starts, 622 saved reactions, and 36 route checks across both sizes and themes. Confirmed that viewer routes expose neither a draw nor a fork action and that refreshing history retains the selected version.
- **Sharing decision** — Devlog only. A public walkthrough can follow the browser QA review.
