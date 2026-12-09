# Stream relay (for the web player)

The radio streams are plain `http` on port 8002. Browsers refuse to play `http` audio on an
`https` page such as GitHub Pages, so the web player gets the audio through this small
Cloudflare Worker, which serves the same streams over `https`:

    https://tamil-radio-relay.<your-subdomain>.workers.dev/1  ->  http://radios.crabdance.com:8002/1

It relays only channels 1–5 (it can't be used as a general proxy), and it drops the half
audio frame each stream starts with: Chrome won't play a stream that starts mid-frame from
another site.

| Path | Station | Format |
|---|---|---|
| `/1` | Radio Mirchi 98.3 | AAC |
| `/2` | Suryan 93.5 | MP3 |
| `/3` | Hello FM 106.4 | AAC |
| `/4` | Big FM 92.7 | AAC |
| `/5` | Radio City 91.1 | AAC |

## Set it up (once, about 5 minutes, free)

1. Sign up or sign in at **dash.cloudflare.com** (the free plan is enough: 100,000 requests a day).
2. **Workers & Pages → Create → Create Worker** (start from "Hello World").
   Name it `tamil-radio-relay`, then **Deploy**.
3. **Edit code**: replace everything with the contents of [`worker.js`](worker.js), then **Deploy**.
4. Test it: open `https://tamil-radio-relay.<your-subdomain>.workers.dev/1` in a browser.
   It should start playing Radio Mirchi (or download an audio file, depending on the browser).
   - `Stream unavailable` (502): the Worker couldn't reach port 8002. Go to the Worker's
     **Settings → Runtime → Compatibility flags**, add `allow_custom_ports`, deploy, and try again.
     (Workers created since 2022 have it on already.)
5. Put the address in [`../docs/config.js`](../docs/config.js):
   `window.TR_RELAY = "https://tamil-radio-relay.<your-subdomain>.workers.dev";`

Or from a computer with Node: `npx wrangler deploy` in this folder (uses `wrangler.toml`).

## Test

    node relay/worker.test.mjs
