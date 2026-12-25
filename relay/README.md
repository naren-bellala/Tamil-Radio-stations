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

The app also uses it for Google Cast speakers. Add `.mp4` to an AAC station's path (`/1.mp4`)
to get the same audio as fragmented MP4. The AAC stations send HE-AAC (AAC+) whose frames only
describe the 22 kHz core, and the rest turns up while decoding. Some Cast speakers (a Samsung
Q-series soundbar, for one) play a few seconds and then stop with an error. The MP4 says
"HE-AAC, 44.1 kHz" from the start. Nothing is re-encoded: each frame is copied as it is.
`/2.mp4` (MP3) is just `/2`.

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

## Schedule reports (listeners correct the show name)

The app and the web page have a "Wrong show? Tell us what's on" link under the player, and in
the Schedules tab a ✎ on every show (to correct its name, RJ or times) and "Add a missing show".
Each report says which kind it is: heard live (with the time it was sent), a correction (the show
as listed and the times it should have) or a new show (its day and times). Reports are stored by
this Worker, and you review them at **`https://<your-worker>.workers.dev/admin`**.

Each report opens as a form, filled in from what the listener sent: name, RJ, times, days, and
which listed show it replaces (by its start time), or "just remove that listed show". Fix anything
that's off and press **Apply**, or **Reject**. Under each form a line says in words what Apply will
do (and warns about a show over 12 hours, usually AM/PM mixed up). To make a change without a
report, pick the station under **Make a change yourself** and press **New change**. Applied changes are kept by the Worker and served
to everyone at `/schedule`; the app (from v2.8) and the web page lay them over the built-in
schedule, so they show up within about an hour, with no release. The app keeps a copy, so they
also work offline and in Android Auto. **Live changes** on the same page lists what's applied,
with **Undo**. Now and then you can fold them into `Schedule.kt` with **Copy list**; that's
optional.

Set up once, in the Cloudflare dashboard:

1. **Storage & databases → Workers KV → Create instance** (namespace): name it `tamil-radio-reports`.
2. Open the `tamil-radio-relay` Worker → **Bindings → Add binding → KV namespace**.
   Variable name **`REPORTS`**, namespace `tamil-radio-reports`. Save.
3. Worker → **Settings → Variables and Secrets → Add**: type **Secret**, name **`ADMIN_KEY`**,
   value a long password only you know. Save.
4. **Edit code**: paste the latest [`worker.js`](worker.js) and **Deploy**.
5. Open `/admin` on your Worker's address and enter the key. It's remembered on that device.

What's kept for a report: station, the show listed, what the listener typed, India time, and whether it came
from the app or the web. No names or IP addresses. Each address can send 10 reports an hour.
On the free plan KV allows 1,000 writes a day (each report uses 2), which is plenty. Applying or undoing a change uses 2 more. Up to 500 changes can be live.

## What's playing?

The web page's **What's playing?** button sends `POST /identify/<channel>`. The Worker listens to that station for
15 seconds, sends the clip to a song service and answers with the song, or `{"song": null}` if it isn't known.
Any app can use the same address, so the service can change here without updating the apps.

| Service | Secret | Cost | Use |
|---|---|---|---|
| [AudD](https://audd.io/) | `AUDD_KEY` | 300 lookups free in the first 14 days, then about $5 per 1,000 | Used if its key is there |
| [AudioTag](https://audiotag.info/) | `AUDIOTAG_KEY` | 3 hours of audio a month free | Non-commercial only; used if there's no AudD key |

Set up once (it uses the `REPORTS` namespace from above):

1. Get a key: sign up at AudD and copy the **API token** from its dashboard (or AudioTag: **API → API keys**, and make it active).
2. In Cloudflare: Worker → **Settings → Variables and Secrets → Add**: type **Secret**, the name from the table,
   value the key. Save.
3. **Edit code**: paste the latest [`worker.js`](worker.js) and **Deploy**.

To keep the cost down, an answer is shared by everyone asking about that station for a minute, each address can ask
20 times an hour, and lookups stop for the month after 10,000 seconds of audio, about 660 lookups. To change that, add a **Text** variable `MONTH_SECONDS` (15 a lookup, so 150000 is 10,000
lookups, about $50 at AudD).
Each lookup uses 3 KV writes. No IP addresses go to the service; one is kept in KV for an hour to count the limit. If
lookups fail, the service's reason is in the answer (`reason`) and in the Worker's **Logs**.

## Crash reports

If the app crashes (or freezes), it saves what went wrong, and the next time it opens it asks
whether to send a crash report, with an optional note. They're listed under **Crash reports**
on the same `/admin` page: tap **Details** to see one, **Copy** to pass it on, **Delete** when
it's dealt with. A report has the error, the app's last few actions (playing, casting),
the app version and the phone model and Android version. No names or IP addresses. Each is kept
for 90 days; each address can send 5 an hour. Uses the same KV namespace as schedule reports.

## Test

    node relay/worker.test.mjs
    node relay/reports.test.mjs
    node relay/identify.test.mjs
