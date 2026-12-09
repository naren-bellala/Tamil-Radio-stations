// Tamil Radio relay (Cloudflare Worker).
//
// The radio streams are plain http on port 8002, which browsers won't play on an
// https page. This Worker passes them through over https:
//   https://<your-worker>.workers.dev/1   ->   http://radios.crabdance.com:8002/1
// Only the station channels below are relayed, so it can't be used as a general proxy.
// Needs the "allow_custom_ports" compatibility flag (see wrangler.toml / README).

const UPSTREAM = "http://radios.crabdance.com:8002/";
const CHANNELS = new Set(["1", "2", "3", "4", "5"]);

// ---- Frame alignment ---------------------------------------------------------
// The radio server starts every connection in the middle of an audio frame.
// Android's player skips the partial frame itself, but browsers (Chrome at least)
// reject a cross-origin stream that doesn't start cleanly. So drop the bytes before
// the first whole frame. Handles AAC (ADTS) and MP3, the two formats the stations use.

const MP3_KBPS = { v1: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320],
                   v2: [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160] };
const MP3_RATE = { 3: [44100, 48000, 32000], 2: [22050, 24000, 16000], 0: [11025, 12000, 8000] };

// Length of the frame starting at d[k]; 0 if there isn't one; -1 if more bytes are needed.
function frameLength(d, k) {
  if (k + 6 > d.length) return -1;
  if (d[k] !== 0xff) return 0;
  const b1 = d[k + 1], b2 = d[k + 2];
  if ((b1 & 0xf6) === 0xf0) {                                  // ADTS (AAC)
    if (((b2 >> 2) & 15) > 11) return 0;
    const len = ((d[k + 3] & 3) << 11) | (d[k + 4] << 3) | (d[k + 5] >> 5);
    return len >= 7 ? len : 0;
  }
  if ((b1 & 0xe0) === 0xe0 && ((b1 >> 1) & 3) === 1) {         // MP3 (MPEG audio layer III)
    const version = (b1 >> 3) & 3;                             // 3 = MPEG-1, 2 = MPEG-2, 0 = MPEG-2.5
    if (version === 1) return 0;
    const kbps = MP3_KBPS[version === 3 ? "v1" : "v2"][b2 >> 4];
    const rate = MP3_RATE[version][(b2 >> 2) & 3];
    if (!kbps || !rate) return 0;
    return Math.floor(((version === 3 ? 144 : 72) * kbps * 1000) / rate) + ((b2 >> 1) & 1);
  }
  return 0;
}

const FRAMES_TO_CONFIRM = 3;  // a sync word can occur by chance; three chained frames can't
const ALIGN_LIMIT = 64 * 1024; // give up looking after this much and pass the data on as is

// Offset of the first of FRAMES_TO_CONFIRM back-to-back frames, or -1 if not found (yet).
export function firstFrame(d) {
  for (let k = 0; k + 6 <= d.length; k++) {
    let at = k, n = 0;
    while (n < FRAMES_TO_CONFIRM) {
      const len = frameLength(d, at);
      if (len <= 0) break;
      at += len; n++;
    }
    if (n === FRAMES_TO_CONFIRM) return k;
  }
  return -1;
}

function alignToFrames(body) {
  let pending = new Uint8Array(0), aligned = false;
  return body.pipeThrough(new TransformStream({
    transform(chunk, out) {
      if (aligned) { out.enqueue(chunk); return; }
      const joined = new Uint8Array(pending.length + chunk.length);
      joined.set(pending); joined.set(chunk, pending.length);
      const start = firstFrame(joined);
      if (start >= 0 || joined.length >= ALIGN_LIMIT) {
        aligned = true;
        out.enqueue(joined.subarray(Math.max(start, 0)));
        pending = null;
      } else {
        pending = joined;
      }
    },
    flush(out) { if (!aligned && pending.length) out.enqueue(pending); },
  }));
}

function corsHeaders() {
  return {
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, HEAD, OPTIONS",
    "Access-Control-Allow-Headers": "Range",
  };
}

export default {
  async fetch(request) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405, headers: corsHeaders() });
    }
    const channel = new URL(request.url).pathname.replace(/^\/+|\/+$/g, "");
    if (!CHANNELS.has(channel)) {
      return new Response("Not found", { status: 404, headers: corsHeaders() });
    }

    let upstream;
    try {
      upstream = await fetch(UPSTREAM + channel, {
        headers: { "User-Agent": "TamilRadioRelay/1.0", "Icy-MetaData": "0" },
      });
    } catch (e) {
      return new Response("Stream unavailable", { status: 502, headers: corsHeaders() });
    }
    if (!upstream.ok || !upstream.body) {
      return new Response("Stream unavailable", { status: 502, headers: corsHeaders() });
    }

    const headers = new Headers(corsHeaders());
    // The server says "audio/aacp"; browsers know "audio/aac".
    const type = (upstream.headers.get("Content-Type") || "audio/aac").replace("audio/aacp", "audio/aac");
    headers.set("Content-Type", type);
    headers.set("Cache-Control", "no-store");
    // After the first whole frame the audio passes straight through, so it uses
    // almost no CPU time.
    return new Response(request.method === "HEAD" ? null : alignToFrames(upstream.body), { status: 200, headers });
  },
};
