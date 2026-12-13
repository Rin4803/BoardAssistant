# Reference-app parity rebuild

This branch continues BoardAssistant as a clean implementation guided by the uploaded
"Chess & Checkers Assistant" APK's observable features. The APK is a compiled package,
not an editable source project, so this repository does not copy its decompiled code.

## Product scope for this rebuild

- Android screen reading and a movable, read-only overlay.
- Chess.com computer/bot games as the first supported live-use target.
- Offline board recognition and local UCI engine analysis.
- Candidate arrows/lines, move evaluation, teacher explanations, game history and stats.
- User makes every move manually in Chess.com. No tap injection, auto-play, or move automation.
- No account credentials or board screenshots are sent to a server.

## First implementation slice in this branch

- Add Normal, Strong, Brilliant and Bullet Brilliant analysis presets.
- Keep a Custom preset and the existing depth / top-three controls.
- Pass the selected preset's time budget and MultiPV count to the local UCI engine.
- Add unit tests for preset fallback and bounds.

## Known limitations carried forward

- Board detection is still heuristic and the piece recognizer currently depends on Chess.com
  artwork templates; this does not guarantee recognition across themes, board sizes or screen
  layouts.
- This slice does not yet implement the reference app's full post-game grading, teaching
  explanations, opening repertoire, or all play-style behaviors.
- A preset name describes analysis intensity only. It does not certify that a move is
  "Brilliant" or reproduce Chess.com's own move classification.
