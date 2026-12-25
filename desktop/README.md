# Vaanoli for the Mac

The web player's Radio look, standing on the desktop with no window round it. Needs macOS 13 or later.

- Drag it by any part that isn't a control. It remembers where it was.
- Clicks beside the radio go to whatever is behind it.
- The menu bar icon has play, stations, What's Playing?, size, keep on top, open at login and Quit.

It shows a copy of [`docs/`](../docs), so changes to the radio come with the next build. It gets the stations through the
same relay as the web player.

| File | |
|---|---|
| `main.js` | The see-through window, the menu bar icon, settings |
| `preload.js` | Hides the room, tells clicks on the radio from clicks beside it, dragging |
| `lib.js`, `lib.test.js` | Sizes and positions, with tests (`node lib.test.js`) |
| `build.sh` | Builds `dist/Vaanoli-mac-apple-chip.zip` and `dist/Vaanoli-mac-intel.zip` |

```sh
npm install
npm start          # try it
npm run build      # on a Mac; on Linux set RCODESIGN to rcodesign (see build.sh)
```

The build isn't signed with an Apple Developer ID, so macOS blocks it the first time: open it once, then
**System Settings → Privacy & Security → Open Anyway**.
