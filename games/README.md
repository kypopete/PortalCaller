# Games

These are for one Portal. Games played during a call live in `server/public/together/`, because the phone web page
and PortCall share them.

One folder per game. Each has `index.html` (the entry point), its assets, and a `game.json`:

```json
{ "title": "Star Catcher", "tagline": "One line shown under the title.", "colour": "#3D5AFE" }
```

Optional `art.png` (16:9) becomes the tile. Games run offline inside Portal Hub, served from a private
host, so load everything from inside the folder. Controls arrive as keyboard events: arrow keys,
`Enter` (OK / gamepad A), `Space` (gamepad X). `Back` always exits. See `star-catcher` for an example.
