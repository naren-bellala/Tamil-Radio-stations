// Tamil Radio relay (Cloudflare Worker).
//
// The radio streams are plain http on port 8002, which browsers won't play on an
// https page. This Worker passes them through over https:
//   https://<your-worker>.workers.dev/1   ->   http://radios.crabdance.com:8002/1
//   https://<your-worker>.workers.dev/1.mp4  the same AAC audio as MP4, for Cast speakers
// Only the station channels below are relayed, so it can't be used as a general proxy.
// Needs the "allow_custom_ports" compatibility flag (see wrangler.toml / README).
//
// It also takes listeners' reports of the show actually on air (POST /report), and
// serves a password-protected page for reviewing them (/admin). That part needs a KV
// namespace bound as REPORTS and a secret ADMIN_KEY (see README).
//
// POST /identify/<channel> names the song that's playing, using AudD or AudioTag. That part
// needs the same KV namespace and a secret AUDD_KEY or AUDIOTAG_KEY.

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

// ---- MP4 for Cast speakers -----------------------------------------------------
// Four stations send HE-AAC (AAC+) whose ADTS headers only describe the core: 22 kHz
// AAC-LC. The rest (SBR, which doubles it to 44.1 kHz) is found while decoding. Some
// Cast speakers (a Samsung soundbar, for one) play a few seconds and then give up when
// it turns up. /<channel>.mp4 sends the same audio as fragmented MP4 whose header says
// HE-AAC at 44.1 kHz from the start. The audio isn't re-encoded: each frame is copied
// without its ADTS header. Fragments of about 2 seconds keep the CPU time down.

const FRAMES_PER_FRAGMENT = 43;   // 2 s at 22.05 kHz
const BATCH = 16 * 1024;          // about a second of a 128 kbps stream
const SAMPLE_RATES = [96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350];

function box(type, ...parts) {
  let n = 8; for (const p of parts) n += p.length;
  const out = new Uint8Array(n), v = new DataView(out.buffer);
  v.setUint32(0, n); for (let i = 0; i < 4; i++) out[4 + i] = type.charCodeAt(i);
  let at = 8; for (const p of parts) { out.set(p, at); at += p.length; }
  return out;
}
function bytes(...words) {         // [value, size in bytes] pairs, big-endian
  const n = words.reduce((a, [, size]) => a + size, 0);
  const out = new Uint8Array(n); let at = 0;
  for (const [value, size] of words) {
    for (let i = size - 1; i >= 0; i--) out[at + i] = Math.floor(value / 2 ** (8 * (size - 1 - i))) & 255;
    at += size;
  }
  return out;
}
const full = (type, version, flags, ...parts) => box(type, bytes([version, 1], [flags, 3]), ...parts);
const MATRIX = bytes([0x10000, 4], [0, 4], [0, 4], [0, 4], [0x10000, 4], [0, 4], [0, 4], [0, 4], [0x40000000, 4]);
function descriptor(tag, ...parts) {
  const body = new Uint8Array(parts.reduce((a, p) => a + p.length, 0)); let at = 0;
  for (const p of parts) { body.set(p, at); at += p.length; }
  return Uint8Array.of(tag, body.length, ...body);      // all ours are under 128 bytes
}

/** AudioSpecificConfig: plain AAC, or HE-AAC (explicit SBR, double the rate). */
export function audioConfig(profile, rateIndex, channels, sbr) {
  if (!sbr) return Uint8Array.of(((profile + 1) << 3) | (rateIndex >> 1), ((rateIndex & 1) << 7) | (channels << 3));
  // 5 (SBR) | rate | channels | output rate | 2 (AAC-LC) | 000, padded to 32 bits.
  const bits = (5 << 27) | (rateIndex << 23) | (channels << 19) | ((rateIndex - 3) << 15) | (2 << 10);
  return bytes([bits >>> 0, 4]);
}

/** ftyp + moov for one AAC track. */
export function mp4Header(profile, rateIndex, channels, sbr) {
  const rate = SAMPLE_RATES[rateIndex] * (sbr ? 2 : 1);
  const asc = audioConfig(profile, rateIndex, channels, sbr);
  const esds = full("esds", 0, 0, descriptor(3, bytes([1, 2], [0, 1]),
    descriptor(4, bytes([0x40, 1], [0x15, 1], [0, 3], [0, 4], [0, 4]), descriptor(5, asc)),
    descriptor(6, Uint8Array.of(2))));
  const mp4a = box("mp4a", bytes([0, 6], [1, 2], [0, 8], [channels || 2, 2], [16, 2], [0, 4], [rate * 65536, 4]), esds);
  const empty = (t) => full(t, 0, 0, bytes([0, 4]));
  const stbl = box("stbl", full("stsd", 0, 0, bytes([1, 4]), mp4a), empty("stts"), empty("stsc"),
    full("stsz", 0, 0, bytes([0, 4], [0, 4])), empty("stco"));
  const minf = box("minf", full("smhd", 0, 0, bytes([0, 4])),
    box("dinf", full("dref", 0, 0, bytes([1, 4]), full("url ", 0, 1))), stbl);
  const mdia = box("mdia", full("mdhd", 0, 0, bytes([0, 4], [0, 4], [rate, 4], [0, 4], [0x55c4, 2], [0, 2])),
    full("hdlr", 0, 0, bytes([0, 4]), new TextEncoder().encode("soun"), bytes([0, 12]), new TextEncoder().encode("Sound\0")), minf);
  const trak = box("trak", full("tkhd", 0, 3, bytes([0, 4], [0, 4], [1, 4], [0, 4], [0, 4], [0, 8], [0, 2], [0, 2], [0x0100, 2], [0, 2]),
    MATRIX, bytes([0, 4], [0, 4])), mdia);
  const moov = box("moov", full("mvhd", 0, 0, bytes([0, 4], [0, 4], [1000, 4], [0, 4], [0x10000, 4], [0x0100, 2], [0, 10]),
    MATRIX, bytes([0, 24], [2, 4])), trak,
    box("mvex", full("trex", 0, 0, bytes([1, 4], [1, 4], [sbr ? 2048 : 1024, 4], [0, 4], [0, 4]))));
  const ftyp = box("ftyp", new TextEncoder().encode("iso6"), bytes([0, 4]), new TextEncoder().encode("iso6mp41"));
  const out = new Uint8Array(ftyp.length + moov.length); out.set(ftyp); out.set(moov, ftyp.length);
  return out;
}

/** moof + mdat: `count` frames (raw AAC, sizes in `sizes`, back to back in `data`), the first at `time`. */
function mp4Fragment(seq, time, sizes, count, data, dataLength) {
  const trunLength = 20 + 4 * count, trafLength = 8 + 16 + 20 + trunLength, moofLength = 8 + 16 + trafLength;
  const out = new Uint8Array(moofLength + 8 + dataLength), v = new DataView(out.buffer);
  let at = 0;
  const head = (n, t) => { v.setUint32(at, n); for (let i = 0; i < 4; i++) out[at + 4 + i] = t.charCodeAt(i); at += 8; };
  head(moofLength, "moof");
  head(16, "mfhd"); v.setUint32(at, 0); v.setUint32(at + 4, seq); at += 8;
  head(trafLength, "traf");
  head(16, "tfhd"); v.setUint32(at, 0x020000); v.setUint32(at + 4, 1); at += 8;               // default-base-is-moof
  head(20, "tfdt"); v.setUint32(at, 0x01000000); v.setUint32(at + 4, Math.floor(time / 2 ** 32)); v.setUint32(at + 8, time >>> 0); at += 12;
  head(trunLength, "trun"); v.setUint32(at, 0x000201); v.setUint32(at + 4, count); v.setUint32(at + 8, moofLength + 8); at += 12;
  for (let i = 0; i < count; i++) { v.setUint32(at, sizes[i]); at += 4; }
  head(8 + dataLength, "mdat");
  out.set(data.subarray(0, dataLength), at);
  return out;
}

/** Turns an ADTS (AAC) byte stream into fragmented MP4; `sbr` for HE-AAC. */
export function toMp4(body, sbr) {
  // Network chunks are small; collect about a second's worth before looking at them.
  let buf = new Uint8Array(64 * 1024), have = 0;
  let started = false, seq = 0, time = 0, duration = sbr ? 2048 : 1024;
  let data = new Uint8Array(64 * 1024), dataLength = 0, count = 0;
  const sizes = new Uint32Array(FRAMES_PER_FRAGMENT);
  function frames(out) {
      const d = buf;
      let k = 0;
      while (k + 9 <= have) {
        if (d[k] !== 0xff || (d[k + 1] & 0xf6) !== 0xf0) { k++; continue; }   // resync on anything else
        const len = ((d[k + 3] & 3) << 11) | (d[k + 4] << 3) | (d[k + 5] >> 5);
        const headerLength = d[k + 1] & 1 ? 7 : 9;
        if (len <= headerLength || ((d[k + 2] >> 2) & 15) > 11) { k++; continue; }
        if (k + len > have) break;
        if (!started) {
          started = true;
          const rateIndex = (d[k + 2] >> 2) & 15;
          if (rateIndex < 3) { sbr = false; duration = 1024; }            // no room to double it
          out.enqueue(mp4Header(d[k + 2] >> 6, rateIndex, ((d[k + 2] & 1) << 2) | (d[k + 3] >> 6), sbr));
        }
        const n = len - headerLength;
        if (dataLength + n > data.length) { const bigger = new Uint8Array(2 * (dataLength + n)); bigger.set(data.subarray(0, dataLength)); data = bigger; }
        data.set(d.subarray(k + headerLength, k + len), dataLength);
        dataLength += n; sizes[count++] = n;
        k += len;
        if (count === FRAMES_PER_FRAGMENT) {
          out.enqueue(mp4Fragment(++seq, time, sizes, count, data, dataLength));
          time += duration * count; count = 0; dataLength = 0;
        }
      }
      buf.copyWithin(0, k, have); have -= k;
  }
  return body.pipeThrough(new TransformStream({
    transform(chunk, out) {
      if (have + chunk.length > buf.length) { const bigger = new Uint8Array(2 * (have + chunk.length)); bigger.set(buf.subarray(0, have)); buf = bigger; }
      buf.set(chunk, have); have += chunk.length;
      if (have >= BATCH) frames(out);
    },
    flush(out) { frames(out); },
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
  async fetch(request, env = {}) {
    const path = new URL(request.url).pathname;
    if (path === "/report" || path === "/crash" || path === "/schedule" || path === "/admin" || path.startsWith("/admin/")) {
      return reports(request, env, path);
    }
    if (path.startsWith("/identify/")) return identify(request, env, path.slice(10));
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: corsHeaders() });
    }
    if (request.method !== "GET" && request.method !== "HEAD") {
      return new Response("Method not allowed", { status: 405, headers: corsHeaders() });
    }
    const name = path.replace(/^\/+|\/+$/g, "");
    const mp4 = name.endsWith(".mp4");                  // for Cast speakers, see toMp4
    const channel = mp4 ? name.slice(0, -4) : name;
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
    const upstreamType = upstream.headers.get("Content-Type") || "audio/aac";
    headers.set("Cache-Control", "no-store");
    if (mp4 && upstreamType.startsWith("audio/aac")) {
      headers.set("Content-Type", "audio/mp4");
      // "audio/aacp" is HE-AAC: say so in the MP4 header.
      return new Response(request.method === "HEAD" ? null : toMp4(upstream.body, upstreamType === "audio/aacp"), { status: 200, headers });
    }
    // The server says "audio/aacp"; browsers know "audio/aac". (An MP3 station's .mp4 is just its MP3.)
    headers.set("Content-Type", upstreamType.replace("audio/aacp", "audio/aac"));
    // After the first whole frame the audio passes straight through, so it uses
    // almost no CPU time.
    return new Response(request.method === "HEAD" ? null : alignToFrames(upstream.body), { status: 200, headers });
  },
};

// ---- What's playing? ---------------------------------------------------------------
// Listens to a station for CLIP_SECONDS and asks a song service what it is: AudD (audd.io) if
// there's an AUDD_KEY, else AudioTag (audiotag.info; free, but not for commercial use) with
// AUDIOTAG_KEY. Every app and the web page ask here, so the service can change without them.
// Only the stations can be looked up, never audio a visitor sends. Lookups cost money (AudD) or
// a free allowance (AudioTag, 3 hours a month): an answer is shared for a minute, and there's a
// limit per address and per month. In KV:
//   song:<channel>         -> the last answer, for SHARE_SECONDS
//   song:used:<YYYY-MM>    -> seconds of audio sent this month
//   rl:song:<address>:<hour>

const AUDD = "https://api.audd.io/";
const AUDIOTAG = "https://audiotag.info/api";
const CLIP_SECONDS = 15;               // what AudioTag suggests: 15-30 s
const SHARE_SECONDS = 60;
const SONGS_PER_HOUR = 20;
const MONTH_SECONDS = 10000;           // about 660 lookups: $3.30 at AudD, or AudioTag's free 10,800 s
const RESULT_TRIES = 25;

/** Seconds of audio in the frame starting at d[k]. */
function frameSeconds(d, k) {
  const b1 = d[k + 1], b2 = d[k + 2];
  if ((b1 & 0xf6) === 0xf0) return 1024 / SAMPLE_RATES[(b2 >> 2) & 15];
  const version = (b1 >> 3) & 3;
  return (version === 3 ? 1152 : 576) / MP3_RATE[version][(b2 >> 2) & 3];
}

/** The first `seconds` of a stream, as whole frames: { audio, seconds, mp3 }. */
export async function clipOf(body, seconds) {
  const reader = body.getReader();
  let buf = new Uint8Array(512 * 1024), have = 0, from = -1, at = 0, got = 0;
  try {
    while (got < seconds) {
      const { done, value } = await reader.read();
      if (done) break;
      if (have + value.length > buf.length) {
        if (buf.length >= 4 * 1024 * 1024) break;
        const bigger = new Uint8Array(2 * (have + value.length)); bigger.set(buf.subarray(0, have)); buf = bigger;
      }
      buf.set(value, have); have += value.length;
      const d = buf.subarray(0, have);
      if (from < 0) { from = have > 4096 ? firstFrame(d) : -1; if (from < 0) continue; at = from; }
      while (got < seconds) {
        let len = frameLength(d, at);
        if (len === 0) {                                             // lost step: find the next frames
          const skip = firstFrame(d.subarray(at + 1));
          if (skip < 0) break;
          at += 1 + skip; continue;
        }
        if (len < 0 || at + len > have) break;
        got += frameSeconds(d, at); at += len;
      }
    }
  } finally {
    reader.cancel().catch(() => {});
  }
  const start = Math.max(from, 0);
  return { audio: buf.slice(start, at), seconds: got, mp3: (buf[start + 1] & 0xf6) !== 0xf0 };
}

/** AudioTag's "found" answer as { title, artist, album, year }, from its surest match; or null. */
export function songFrom(data) {
  const sure = (Array.isArray(data) ? data : []).filter((m) => m && Array.isArray(m.tracks) && m.tracks.length)
    .sort((a, b) => (Number(b.confidence) || 0) - (Number(a.confidence) || 0));
  const str = (v) => String(v ?? "").replace(/\s+/g, " ").trim().slice(0, 120);
  for (const m of sure) {
    for (const t of m.tracks) {
      if (!Array.isArray(t) || !str(t[0])) continue;
      return { title: str(t[0]), artist: str(t[1]), album: str(t[2]), year: /^\d{4}$/.test(str(t[3])) ? str(t[3]) : "" };
    }
  }
  return null;
}

/** Sends a form to a song service; its JSON answer, or an error saying what went wrong. */
async function askService(url, step, fields, file) {
  const form = new FormData();
  for (const [k, v] of Object.entries(fields)) form.set(k, v);
  if (file) form.set("file", file.blob, file.name);
  const r = await fetch(url, { method: "POST", body: form });
  const text = await r.text();
  if (/under maintenance/i.test(text)) throw new Error(`${step}: under maintenance`);
  try { return JSON.parse(text); } catch (e) { throw new Error(`${step}: ${r.ok ? "not JSON: " + text.slice(0, 80) : "HTTP " + r.status}`); }
}

// Each takes a clip and gives the song, or null if it doesn't know it.
const SERVICES = {
  async audd(key, file) {
    const r = await askService(AUDD, "audd", { api_token: key }, file);
    if (r.status !== "success") {
      const e = r.error || {};
      throw Object.assign(new Error(`audd: ${e.error_code || ""} ${e.error_message || "no answer"}`), { gone: e.error_code === 902, key: [900, 901, 903].includes(e.error_code) });
    }
    const s = r.result;
    return s ? songFrom([{ tracks: [[s.title, s.artist, s.album, String(s.release_date || "").slice(0, 4)]] }]) : null;
  },
  async audiotag(key, file, pollMs) {
    const sent = await askService(AUDIOTAG, "identify", { apikey: key, action: "identify" }, file);
    const fail = (step, r, why) => Object.assign(new Error(`${step}: ${r.error || why}`), { gone: /credit balance/i.test(r.error || ""), key: /api key/i.test(r.error || "") });
    if (!sent.success || !sent.token) throw fail("identify", sent, "no token");
    let r;
    for (let i = 0; i < RESULT_TRIES; i++) {
      await new Promise((ok) => setTimeout(ok, pollMs));
      r = await askService(AUDIOTAG, "get_result", { apikey: key, action: "get_result", token: sent.token });
      if (!r.success || r.result !== "wait") break;
    }
    // "no recognition result found for the token" is also how it says it doesn't know.
    if (r.result === "not found" || /no recognition result/i.test(r.error || "")) return null;
    if (r.result !== "found") throw fail("get_result", r, "no answer in time");
    return songFrom(r.data);
  },
};

async function identify(request, env, channel) {
  const headers = { ...corsHeaders(), "Access-Control-Allow-Methods": "POST, OPTIONS" };
  if (request.method === "OPTIONS") return new Response(null, { status: 204, headers });
  if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);
  if (!CHANNELS.has(channel)) return json({ error: "Not found" }, 404);
  const kv = env.REPORTS;
  const service = (env.AUDD_KEY || "").trim() ? "audd" : "audiotag";
  const key = (env.AUDD_KEY || "").trim() || (env.AUDIOTAG_KEY || "").trim();
  if (!kv || !key) return json({ error: "Song lookup isn't set up yet." }, 503);

  const shared = await kv.get(`song:${channel}`);
  if (shared) return json(JSON.parse(shared));

  const now = new Date();
  const rlKey = `rl:song:${request.headers.get("CF-Connecting-IP") || "unknown"}:${Math.floor(now.getTime() / 3600000)}`;
  const asked = parseInt((await kv.get(rlKey)) || "0", 10);
  if (asked >= SONGS_PER_HOUR) return json({ error: "That's plenty of songs for this hour. Please try again later." }, 429);
  const usedKey = `song:used:${now.toISOString().slice(0, 7)}`;
  const gone = json({ error: "This month's song lookups are used up." }, 503);
  if (parseInt((await kv.get(usedKey)) || "0", 10) + CLIP_SECONDS > (Number(env.MONTH_SECONDS) || MONTH_SECONDS)) return gone;
  await kv.put(rlKey, String(asked + 1), { expirationTtl: 3600 });

  let clip;
  try {
    const upstream = await fetch(UPSTREAM + channel, { headers: { "User-Agent": "TamilRadioRelay/1.0", "Icy-MetaData": "0" } });
    if (!upstream.ok || !upstream.body) throw new Error("no stream");
    clip = await clipOf(upstream.body, CLIP_SECONDS);
    if (clip.seconds < 5) throw new Error("too short");              // AudioTag's minimum
  } catch (e) {
    return json({ error: "The station isn't answering." }, 502);
  }

  try {
    // Counted before it's sent, and read again: others may have asked meanwhile.
    const used = parseInt((await kv.get(usedKey)) || "0", 10);
    await kv.put(usedKey, String(used + Math.ceil(clip.seconds)), { expirationTtl: 40 * 86400 });
    const name = `radio.${clip.mp3 ? "mp3" : "aac"}`;
    const file = { name, blob: new Blob([clip.audio], { type: "application/octet-stream" }) };
    const song = await SERVICES[service](key, file, env.POLL_MS ?? 1000);
    const answer = { song, by: service };
    await kv.put(`song:${channel}`, JSON.stringify(answer), { expirationTtl: SHARE_SECONDS });
    return json(answer);
  } catch (e) {
    // The service's own words, for whoever looks after the relay; never the key.
    const reason = String(e.message || e).replaceAll(key, "(key)").slice(0, 200);
    console.log(reason);
    if (e.gone) return json({ error: "This month's song lookups are used up.", reason }, 503);
    return json({ error: e.key ? "Song lookup's key isn't working." : "Song lookup isn't answering. Please try again.", reason }, 502);
  }
}

// ---- Schedule reports ------------------------------------------------------------
// Listeners say what's really on air (kind "now"), correct a show in the Schedules
// tab ("edit": its name, RJ or times) or add a missing one ("add"). Times are minutes
// after midnight, India time, as in the app (an end past 1440 runs past midnight).
// The owner applies (after checking and editing it) or rejects each report on /admin.
// Applied changes are served at /schedule; the app and the web page lay them over the
// schedule they have built in, so a change shows up without a new release. In KV:
//   report:<time>-<random>  -> JSON report (status "pending"; "approved" from before changes)
//   schedule:changes        -> JSON list of applied changes, oldest first
//   rl:<address>:<hour>     -> reports sent from that address this hour (rate limit)
//
// A change, for one station on some days: the listed show starting at `replaces`
// (minutes, or null) is taken off those days, then the show {name, rj, start, end}
// is put on them (no name: the listed show is just removed).
// No IP address is stored with a report.

const STATIONS = {
  "radio-mirchi": "Radio Mirchi 98.3",
  "suryan-fm": "Suryan 93.5 FM",
  "radio-city": "Radio City 91.1",
  "big-fm": "Big FM 92.7",
  "hello-fm": "Hello FM 106.4",
};
const LIMIT_PER_HOUR = 10;
const CHANGES = "schedule:changes";
const MAX_CHANGES = 500;

/** A change as the owner applies it, checked; or a string saying what's wrong. */
function changeOf(c) {
  if (!c || typeof c !== "object") return "No change given.";
  if (!STATIONS[c.station]) return "Unknown station.";
  const ints = (n, lo, hi) => Number.isInteger(n) && n >= lo && n <= hi;
  if (!Array.isArray(c.days) || !c.days.length || !c.days.every((d) => ints(d, 1, 7))) return "Pick at least one day.";
  const days = [...new Set(c.days)].sort();
  const replaces = c.replaces === null || c.replaces === undefined ? null : c.replaces;
  if (replaces !== null && !ints(replaces, 0, 1439)) return "The listed show's start time isn't valid.";
  const name = text(c.name, 80), rj = text(c.rj, 60);
  if (name === null || rj === null) return "The name or RJ is too long.";
  if (!name) {
    if (replaces === null) return "Give the show's name (or say which listed show to remove).";
    return { station: c.station, days, replaces, name: "", rj: "", start: null, end: null };
  }
  if (name.length < 2) return "Give the show's name.";
  if (!ints(c.start, 0, 1439) || !ints(c.end, 1, 2880) || c.end <= c.start || c.end - c.start > 1440) return "Check the start and end times.";
  return { station: c.station, days, replaces, name, rj, start: c.start, end: c.end };
}
const MAX_BODY = 2000;

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status, headers: { ...corsHeaders(), "Content-Type": "application/json", "Cache-Control": "no-store" },
  });
}

/** India-time weekday (1 = Mon ... 7 = Sun) and minute of day. */
function istNow(date = new Date()) {
  const t = new Date(date.getTime() + 330 * 60000);
  return { day: t.getUTCDay() === 0 ? 7 : t.getUTCDay(), minute: t.getUTCHours() * 60 + t.getUTCMinutes() };
}

/** A trimmed string of at most [max] characters ("" if absent), or null if invalid. */
function text(v, max, required = false) {
  if (v === undefined || v === null) return required ? null : "";
  if (typeof v !== "string") return null;
  const t = v.replace(/\s+/g, " ").trim();
  if (t.length > max || (required && t.length < 2)) return null;
  return t;
}

/** A slot {day: 1-7, start, end} with whole minutes, or null if invalid. */
function slotOf(v) {
  if (!v || typeof v !== "object") return null;
  const ok = (n, lo, hi) => Number.isInteger(n) && n >= lo && n <= hi;
  if (!ok(v.day, 1, 7) || !ok(v.start, 0, 1439) || !ok(v.end, 1, 2880) || v.end <= v.start || v.end - v.start > 1440) return null;
  return { day: v.day, start: v.start, end: v.end };
}

function sameText(a, b) {
  // Compares without returning early, so the key can't be guessed by timing.
  if (typeof a !== "string" || typeof b !== "string") return false;
  let diff = a.length ^ b.length;
  for (let i = 0; i < Math.max(a.length, b.length); i++) diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  return diff === 0;
}

// ---- Crash reports ----------------------------------------------------------------
// The app saves what went wrong when it crashes, and next time it opens asks whether to
// send it. No names or IP addresses: the app version, the phone model and Android
// version, the error and the app's last few actions. Kept for CRASH_DAYS days.
//   crash:<time>-<random>  -> JSON crash report

const MAX_CRASH_BODY = 40000;
const CRASHES_PER_HOUR = 5;
const CRASH_DAYS = 90;

/** A crash report from the app, or an error string. */
function crashOf(b) {
  if (!b || typeof b !== "object") return "Not JSON";
  const str = (v, max) => (typeof v === "string" ? v.slice(0, max) : "");
  const trace = str(b.trace, 16000);
  if (trace.trim().length < 10) return "No error in the report";
  return {
    app: b.app === "android" ? "android" : "web",
    version: str(b.version, 20),
    device: str(b.device, 80),
    android: str(b.android, 20),
    kind: str(b.kind, 40) || "crash",
    when: str(b.when, 40),
    trace,
    log: str(b.log, 8000),
    note: str(b.note, 500).trim(),
  };
}

async function reports(request, env, path) {
  if (request.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: { ...corsHeaders(), "Access-Control-Allow-Methods": "GET, POST, OPTIONS", "Access-Control-Allow-Headers": "Content-Type, Authorization" } });
  }
  if (path === "/admin" && request.method === "GET") {
    return new Response(ADMIN_PAGE, { headers: { "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store", "X-Frame-Options": "DENY" } });
  }
  const kv = env.REPORTS;
  if (!kv) return json({ error: "Reports are not set up on the relay yet." }, 503);

  if (path === "/schedule") {
    if (request.method !== "GET" && request.method !== "HEAD") return json({ error: "Method not allowed" }, 405);
    // A show at the same start as a listed one takes its place on those days, so an added
    // show doesn't end up hidden behind the listed one (apps from v2.8 read "replaces").
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]")
      .map((c) => (c.name && c.replaces == null ? { ...c, replaces: c.start } : c));
    return new Response(JSON.stringify({ changes }), {
      headers: { ...corsHeaders(), "Content-Type": "application/json", "Cache-Control": "public, max-age=300" },
    });
  }

  if (path === "/report") {
    if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);
    const raw = await request.text();
    if (raw.length > MAX_BODY) return json({ error: "Too long" }, 413);
    let body;
    try { body = JSON.parse(raw); } catch (e) { return json({ error: "Not JSON" }, 400); }
    if (!body || typeof body !== "object") return json({ error: "Not JSON" }, 400);
    const station = typeof body.station === "string" && STATIONS[body.station] ? body.station : null;
    const suggested = text(body.suggested, 80, true);
    const listed = text(body.listed, 120);
    const rj = text(body.rj, 60);
    const note = text(body.note, 200);
    const app = body.app === "android" ? "android" : "web";
    const kind = body.kind === undefined ? "now" : ["now", "edit", "add"].includes(body.kind) ? body.kind : null;
    if (!station || suggested === null || listed === null || rj === null || note === null || kind === null) {
      return json({ error: "Please give the station and the show name (2–80 characters)." }, 400);
    }
    // edit: the slot as listed, and its times as they should be; add: the new show's times.
    const slot = kind === "now" ? (body.slot === undefined ? null : slotOf(body.slot)) : kind === "edit" ? slotOf(body.slot) : null;
    const change = kind === "now" ? null : slotOf(body.change);
    if ((kind === "edit" && !slot) || (kind !== "now" && !change) || (kind === "now" && body.slot !== undefined && !slot)) {
      return json({ error: "Please check the show's day and times." }, 400);
    }

    const now = new Date();
    const who = request.headers.get("CF-Connecting-IP") || "unknown";
    const rlKey = `rl:${who}:${Math.floor(now.getTime() / 3600000)}`;
    const sent = parseInt((await kv.get(rlKey)) || "0", 10);
    if (sent >= LIMIT_PER_HOUR) return json({ error: "Thanks, that's plenty for now. Please try again later." }, 429);
    await kv.put(rlKey, String(sent + 1), { expirationTtl: 3600 });

    // day and minute: when it was heard ("now"), or the listed slot's start (edit, add).
    const { day, minute } = kind === "now" ? istNow(now) : { day: (slot || change).day, minute: (slot || change).start };
    const id = `report:${now.toISOString()}-${Math.random().toString(36).slice(2, 8)}`;
    const report = { station, kind, listed, suggested, rj, note, app, day, minute, at: now.toISOString(), status: "pending" };
    if (slot) report.slot = slot;
    if (change) report.change = change;
    await kv.put(id, JSON.stringify(report));
    return json({ ok: true }, 201);
  }

  if (path === "/crash") {
    if (request.method !== "POST") return json({ error: "Method not allowed" }, 405);
    const raw = await request.text();
    if (raw.length > MAX_CRASH_BODY) return json({ error: "Too long" }, 413);
    let body;
    try { body = JSON.parse(raw); } catch (e) { return json({ error: "Not JSON" }, 400); }
    const crash = crashOf(body);
    if (typeof crash === "string") return json({ error: crash }, 400);
    const now = new Date();
    const who = request.headers.get("CF-Connecting-IP") || "unknown";
    const rlKey = `rl:crash:${who}:${Math.floor(now.getTime() / 3600000)}`;
    const sent = parseInt((await kv.get(rlKey)) || "0", 10);
    if (sent >= CRASHES_PER_HOUR) return json({ error: "Thanks, that's plenty for now." }, 429);
    await kv.put(rlKey, String(sent + 1), { expirationTtl: 3600 });
    const id = `crash:${now.toISOString()}-${Math.random().toString(36).slice(2, 8)}`;
    await kv.put(id, JSON.stringify({ ...crash, at: now.toISOString() }), { expirationTtl: CRASH_DAYS * 86400 });
    return json({ ok: true }, 201);
  }

  // ---- Owner only ----
  if (!env.ADMIN_KEY) return json({ error: "Set the ADMIN_KEY secret on the relay first." }, 503);
  const auth = request.headers.get("Authorization") || "";
  if (!sameText(auth.replace(/^Bearer /, ""), env.ADMIN_KEY)) return json({ error: "Wrong key" }, 401);

  if (path === "/admin/reports" && request.method === "GET") {
    const out = [];
    let cursor;
    do {
      const page = await kv.list({ prefix: "report:", cursor });
      for (const k of page.keys) {
        const v = await kv.get(k.name);
        if (!v) continue;
        try { const r = JSON.parse(v); out.push({ id: k.name, ...r, stationTitle: STATIONS[r.station] || r.station }); } catch (e) { /* skip */ }
      }
      cursor = page.list_complete ? undefined : page.cursor;
    } while (cursor && out.length < 1000);
    out.sort((a, b) => (a.at < b.at ? 1 : -1));   // newest first
    return json({ reports: out, stations: STATIONS });
  }

  if (path === "/admin/apply" && request.method === "POST") {
    let body = {};
    try { body = await request.json(); } catch (e) { /* empty */ }
    const change = changeOf(body.change);
    if (typeof change === "string") return json({ error: change }, 400);
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]");
    if (changes.length >= MAX_CHANGES) return json({ error: "Too many changes: fold them into the app's schedule first." }, 409);
    const now = new Date();
    const entry = { id: `c-${now.getTime().toString(36)}-${Math.random().toString(36).slice(2, 6)}`, at: now.toISOString(), ...change,
      ...(typeof body.from === "string" ? { from: body.from.slice(0, 300) } : {}) };
    changes.push(entry);
    await kv.put(CHANGES, JSON.stringify(changes));
    // The report it came from is dealt with.
    if (typeof body.report === "string" && body.report.startsWith("report:")) await kv.delete(body.report);
    return json({ ok: true, change: entry });
  }
  if (path === "/admin/changes" && request.method === "GET") {
    return json({ changes: JSON.parse((await kv.get(CHANGES)) || "[]") });
  }
  const u = path.match(/^\/admin\/changes\/(.+)\/undo$/);
  if (u && request.method === "POST") {
    const id = decodeURIComponent(u[1]);
    const changes = JSON.parse((await kv.get(CHANGES)) || "[]");
    const left = changes.filter((c) => c.id !== id);
    if (left.length === changes.length) return json({ error: "Not found" }, 404);
    await kv.put(CHANGES, JSON.stringify(left));
    return json({ ok: true });
  }

  if (path === "/admin/crashes" && request.method === "GET") {
    const page = await kv.list({ prefix: "crash:" });
    const ids = page.keys.map((k) => k.name).sort().reverse().slice(0, 50);   // newest first
    const out = [];
    for (const id of ids) {
      const v = await kv.get(id);
      if (v) try { out.push({ id, ...JSON.parse(v) }); } catch (e) { /* skip */ }
    }
    return json({ crashes: out });
  }
  const del = path.match(/^\/admin\/crashes\/(.+)\/delete$/);
  if (del && request.method === "POST") {
    const id = decodeURIComponent(del[1]);
    if (!id.startsWith("crash:") || !(await kv.get(id))) return json({ error: "Not found" }, 404);
    await kv.delete(id);
    return json({ ok: true });
  }

  const m = path.match(/^\/admin\/reports\/(.+)$/);
  if (m && request.method === "POST") {
    const id = decodeURIComponent(m[1]);
    if (!id.startsWith("report:")) return json({ error: "Not found" }, 404);
    const v = await kv.get(id);
    if (!v) return json({ error: "Not found" }, 404);
    let body = {};
    try { body = await request.json(); } catch (e) { /* empty */ }
    if (body.status === "approved") {
      await kv.put(id, JSON.stringify({ ...JSON.parse(v), status: "approved" }));
    } else if (body.status === "rejected" || body.status === "done") {
      await kv.delete(id);                     // rejected, or approved and now in the app
    } else {
      return json({ error: "status must be approved, rejected or done" }, 400);
    }
    return json({ ok: true });
  }
  return json({ error: "Not found" }, 404);
}

const ADMIN_PAGE = `<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex">
<title>Schedule reports · Tamil Radio</title>
<style>
  body { font: 15px system-ui, -apple-system, sans-serif; margin: 0; background: #f4f1ee; color: #222; }
  main { max-width: 720px; margin: 0 auto; padding: 16px; }
  h1 { font-size: 20px; } h2 { font-size: 16px; margin: 24px 0 8px; color: #555; }
  .card { background: #fff; border-radius: 12px; padding: 12px 14px; margin: 10px 0; box-shadow: 0 1px 3px rgba(0,0,0,.12); }
  .meta { color: #666; font-size: 13px; }
  .sug { font-size: 17px; font-weight: 600; margin: 4px 0; }
  .was { color: #888; text-decoration: line-through; }
  .row { display: flex; gap: 8px; margin-top: 10px; flex-wrap: wrap; align-items: center; }
  button { font: inherit; border: 0; border-radius: 8px; padding: 8px 14px; cursor: pointer; }
  .ok { background: #1e7d32; color: #fff; } .no { background: #c62828; color: #fff; } .plain { background: #e0dcd8; }
  input, textarea { font: inherit; padding: 8px; border: 1px solid #ccc; border-radius: 8px; box-sizing: border-box; }
  #key { width: 100%; max-width: 360px; }
  .form { display: grid; grid-template-columns: 1fr 1fr; gap: 8px 10px; margin-top: 10px; padding-top: 10px; border-top: 1px solid #eee; }
  .form label { font-size: 12px; color: #555; display: block; margin-bottom: 2px; }
  .form input:not([type=checkbox]) { width: 100%; }
  .form .wide { grid-column: 1 / -1; }
  .days { display: flex; flex-wrap: wrap; gap: 4px 12px; }
  .days label { font-size: 14px; color: #222; }
  .msg { color: #c62828; font-size: 13px; }
  .will { font-size: 14px; background: #f3efe9; border-radius: 8px; padding: 8px 10px; }
  .will.warn { background: #fdecea; }
  input:disabled { background: #eee; color: #999; }
  select { font: inherit; padding: 8px; border: 1px solid #ccc; border-radius: 8px; }
  .empty { color: #777; }
  textarea { width: 100%; height: 120px; font-size: 13px; }
  pre { white-space: pre-wrap; word-break: break-word; font-size: 12px; background: #f3efe9; border-radius: 8px; padding: 8px; max-height: 360px; overflow: auto; }
  summary { cursor: pointer; color: #555; font-size: 14px; margin-top: 6px; }
</style></head><body><main>
<h1>Schedule reports</h1>
<div id="login" hidden>
  <p>Enter your admin key (the ADMIN_KEY secret you set on the relay).</p>
  <input id="key" type="password" autocomplete="current-password" placeholder="Admin key">
  <button class="ok" id="go">Open</button> <span id="err" class="meta"></span>
</div>
<div id="app" hidden>
  <div class="row"><button class="plain" id="reload">Refresh</button><button class="plain" id="logout">Forget key on this device</button></div>
  <h2>Waiting for review</h2>
  <p class="meta">Check each one, fix it if needed, then Apply: the app and the web page show it within about an hour, no update needed.</p>
  <div id="pending"></div>
  <h2>Make a change yourself</h2>
  <p class="meta">Correct a show, add one or remove one without waiting for a report.</p>
  <div class="row"><select id="newStation"></select><button class="plain" id="newChange">New change</button></div>
  <div id="own"></div>
  <h2>Live changes</h2>
  <p class="meta">Applied on top of the schedule built into the app. Undo takes one back.</p>
  <div id="changes"></div>
  <p class="meta" id="foldHelp">To fold these into the app's own schedule (Schedule.kt) some day, copy this list.</p>
  <textarea id="export" readonly></textarea>
  <div class="row"><button class="plain" id="copy">Copy list</button></div>
  <h2>Crash reports</h2>
  <p class="meta">Sent from the app after it closed unexpectedly. Copy one to pass it on for fixing. Each is kept for 90 days.</p>
  <div id="crashes"></div>
</div>
<script>
const DAYS = ["", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const time = (m) => { m %= 1440; const h = Math.floor(m / 60), mm = String(m % 60).padStart(2, "0"); return (h % 12 || 12) + ":" + mm + (h < 12 ? " AM" : " PM"); };
const clock = (m) => { m %= 1440; return String(Math.floor(m / 60)).padStart(2, "0") + ":" + String(m % 60).padStart(2, "0"); };
const parseClock = (v) => { const m = /^(\\d{1,2}):(\\d{2})/.exec(v || ""); return m ? +m[1] * 60 + +m[2] : null; };
const range = (s) => time(s.start) + " – " + time(s.end);
const sameTimes = (a, b) => a && b && a.start === b.start && a.end === b.end;
const $ = (id) => document.getElementById(id);
let key = localStorage.getItem("tr.adminKey") || "";

async function api(path, opts = {}) {
  const r = await fetch(path, { ...opts, headers: { Authorization: "Bearer " + key, "Content-Type": "application/json" } });
  if (r.status === 401) { localStorage.removeItem("tr.adminKey"); key = ""; show(false, "Wrong key"); throw new Error("401"); }
  if (!r.ok) throw new Error((await r.json().catch(() => ({}))).error || r.status);
  return r.json();
}
function show(loggedIn, msg) { $("login").hidden = loggedIn; $("app").hidden = !loggedIn; $("err").textContent = msg || ""; }
function el(tag, cls, txt) { const e = document.createElement(tag); if (cls) e.className = cls; if (txt !== undefined) e.textContent = txt; return e; }

/** Where the report is about, and the new times if they changed. */
function when(r) {
  if (r.kind === "edit") return DAYS[r.slot.day] + " " + range(r.slot) + " (India time)";
  if (r.kind === "add") return DAYS[r.change.day] + " (India time), new show";
  return DAYS[r.day] + " " + time(r.minute) + " (India time), heard live";
}
function newTimes(r) {
  if (r.kind === "add") return range(r.change);
  if (r.kind === "edit" && !sameTimes(r.slot, r.change)) return range(r.change);
  return "";
}
/** A report as one line of text. */
function line(r) {
  const t = newTimes(r);
  return r.stationTitle + " · " + when(r) + ": " +
    (r.listed ? "listed \\"" + r.listed + "\\", " : "") + (r.kind === "add" ? "add \\"" : "should be \\"") + r.suggested + "\\"" +
    (r.rj ? " (" + r.rj + ")" : "") + (t ? " at " + t : "") + (r.note ? " · note: " + r.note : "");
}
/** What the form starts with, from a report: the day, the listed show it replaces, and the times. */
function proposal(r) {
  const base = { station: r.station, name: r.suggested, rj: r.rj || "" };
  if (r.kind === "edit") return { ...base, days: [r.slot.day], replaces: r.slot.start, start: r.change.start, end: r.change.end };
  if (r.kind === "add") return { ...base, days: [r.change.day], replaces: null, start: r.change.start, end: r.change.end };
  if (r.slot) return { ...base, days: [r.slot.day], replaces: r.slot.start, start: r.slot.start, end: r.slot.end };
  return { ...base, days: [r.day], replaces: null, start: null, end: null };
}
function dayList(days) {
  const s = days.join(",");
  if (s === "1,2,3,4,5,6,7") return "Every day";
  if (s === "1,2,3,4,5") return "Mon–Fri";
  if (s === "1,2,3,4,5,6") return "Mon–Sat";
  return days.map((d) => DAYS[d]).join(", ");
}
/** An applied change as one line of text. */
function describe(c, title) {
  const where = (title || c.station) + " · " + dayList(c.days) + ": ";
  if (!c.name) return where + "remove the show at " + time(c.replaces);
  return where + (c.replaces !== null ? "the show at " + time(c.replaces) + " becomes " : "add ") +
    "\\"" + c.name + "\\"" + (c.rj ? " (" + c.rj + ")" : "") + ", " + range(c);
}

/** What a change from the form will do, in words, and whether it looks wrong. */
function preview(c, title) {
  if (!c.days.length) return { text: "nothing yet: tick at least one day.", warn: true };
  if (!c.name) {
    if (c.replaces === null) return { text: "nothing yet: give a show name, or the start of the listed show to remove.", warn: true };
    return { text: describe(c, title) + " (nothing in its place).", warn: true };
  }
  if (c.start === null || c.end === null) return { text: "nothing yet: set when it starts and ends.", warn: true };
  const long = c.end - c.start > 12 * 60;
  return { text: describe(c, title) + (long ? ". That's over 12 hours: check AM and PM." : "."), warn: long };
}

/** The editable form under a report; on Apply it sends the change. */
function form(r, done) {
  const p = proposal(r);
  const f = el("div", "form");
  const field = (label, input, wide) => { const w = el("div", wide ? "wide" : ""); const l = el("label", "", label); w.append(l, input); f.append(w); return input; };
  const name = field("Show name", Object.assign(el("input"), { value: p.name, maxLength: 80 }));
  const rj = field("RJ", Object.assign(el("input"), { value: p.rj, maxLength: 60 }));
  const start = field("Starts", Object.assign(el("input"), { type: "time", value: p.start === null ? "" : clock(p.start) }));
  const end = field("Ends", Object.assign(el("input"), { type: "time", value: p.end === null ? "" : clock(p.end) }));
  const days = el("div", "days");
  const boxes = DAYS.slice(1).map((d, i) => { const b = Object.assign(el("input"), { type: "checkbox", checked: p.days.includes(i + 1) }); const l = el("label"); l.append(b, " " + d); days.append(l); return b; });
  field("Days", days, true);
  const replaces = field("Replaces the listed show starting at (empty: none; a show at the same start is replaced anyway)", Object.assign(el("input"), { type: "time", value: p.replaces === null ? "" : clock(p.replaces) }));
  const remove = Object.assign(el("input"), { type: "checkbox" });
  const rl = el("label"); rl.append(remove, " Only remove that listed show (nothing goes in its place)");
  field("", rl);
  const will = el("div", "will wide"); f.append(will);
  const msg = el("div", "msg wide"); f.append(msg);
  f.read = () => {
    const rep = parseClock(replaces.value);
    const c = { station: r.station, days: boxes.flatMap((b, i) => (b.checked ? [i + 1] : [])), replaces: rep };
    if (remove.checked) return { ...c, name: "", rj: "" };
    const s = parseClock(start.value); let e = parseClock(end.value);
    if (s !== null && e !== null && e <= s) e += 1440;     // runs past midnight
    return { ...c, name: name.value.trim(), rj: rj.value.trim(), start: s, end: e };
  };
  // Says in words what Apply will do, as the form is changed.
  const update = () => {
    for (const i of [name, rj, start, end]) i.disabled = remove.checked;
    const w = preview(f.read(), stationTitle(r.station));
    will.textContent = "Apply will: " + w.text;
    will.className = "will wide" + (w.warn ? " warn" : "");
  };
  f.addEventListener("input", update);
  f.addEventListener("change", update);
  update();
  f.msg = msg;
  return f;
}

function reportCard(r) {
  const c = el("div", "card");
  c.append(el("div", "meta", r.stationTitle + " · " + when(r) + " · sent " + new Date(r.at).toLocaleString() + " · " + r.app));
  const t = newTimes(r);
  c.append(el("div", "sug", (r.kind === "add" ? "Add: " : "") + r.suggested + (r.rj ? " · " + r.rj : "") + (t ? " · " + t : "")));
  if (r.listed) { const w = el("div", "meta"); w.append("Listed as: ", el("span", "was", r.listed)); c.append(w); }
  if (r.note) c.append(el("div", "meta", "Note: " + r.note));
  const f = form(r);
  c.append(f);
  const row = el("div", "row");
  const apply = el("button", "ok", "Apply to schedule");
  apply.onclick = async () => {
    apply.disabled = true; f.msg.textContent = "";
    try { await api("/admin/apply", { method: "POST", body: JSON.stringify({ report: r.id, change: f.read(), from: line(r) }) }); load(); }
    catch (e) { apply.disabled = false; f.msg.textContent = e.message; }
  };
  const reject = el("button", "no", "Reject");
  reject.onclick = async () => { reject.disabled = true; try { await api("/admin/reports/" + encodeURIComponent(r.id), { method: "POST", body: JSON.stringify({ status: "rejected" }) }); load(); } catch (e) { reject.disabled = false; f.msg.textContent = e.message; } };
  row.append(apply, reject);
  c.append(row);
  return c;
}

function changeCard(ch, title) {
  const c = el("div", "card");
  c.append(el("div", "sug", describe(ch, title)));
  c.append(el("div", "meta", "Applied " + new Date(ch.at).toLocaleString() + (ch.from ? " · from: " + ch.from : "")));
  const row = el("div", "row");
  const undo = el("button", "plain", "Undo");
  undo.onclick = async () => { if (!confirm("Take this change back?")) return; undo.disabled = true; try { await api("/admin/changes/" + encodeURIComponent(ch.id) + "/undo", { method: "POST" }); load(); } catch (e) { undo.disabled = false; alert(e.message); } };
  row.append(undo);
  c.append(row);
  return c;
}

/** The first line of the error that matters: the exception, not the "Caused by" chain. */
function headline(trace) {
  const lines = trace.split("\\n").map((l) => l.trim()).filter(Boolean);
  const cause = lines.filter((l) => l.startsWith("Caused by:")).pop();
  return (cause || lines[0] || "").replace(/^Caused by: /, "").slice(0, 200);
}
function crashText(c) {
  return "Tamil Radio " + c.version + " (" + c.app + ") on " + c.device + ", Android " + c.android + ", " + c.kind +
    (c.when ? " at " + c.when : "") + (c.note ? "\\nNote: " + c.note : "") + "\\n\\n" + c.trace + (c.log ? "\\n\\nLast actions:\\n" + c.log : "");
}
function crashCard(c) {
  const card = el("div", "card");
  card.append(el("div", "meta", "v" + c.version + " · " + c.device + " · Android " + c.android + " · " + c.kind + " · " + new Date(c.at).toLocaleString()));
  card.append(el("div", "sug", headline(c.trace)));
  if (c.note) card.append(el("div", "meta", "Note: " + c.note));
  const more = el("details"); more.append(el("summary", "", "Details"), el("pre", "", crashText(c)));
  card.append(more);
  const row = el("div", "row");
  const copy = el("button", "plain", "Copy");
  copy.onclick = () => navigator.clipboard.writeText(crashText(c)).then(() => { copy.textContent = "Copied"; });
  const remove = el("button", "plain", "Delete");
  remove.onclick = async () => { remove.disabled = true; try { await api("/admin/crashes/" + encodeURIComponent(c.id) + "/delete", { method: "POST" }); load(); } catch (e) { remove.disabled = false; alert(e.message); } };
  row.append(copy, remove);
  card.append(row);
  return card;
}

let titles = {};
function stationTitle(id) { return titles[id] || id; }
/** A blank form for a change of your own, for one station. */
function ownCard(station) {
  const c = el("div", "card");
  c.append(el("div", "sug", "New change · " + stationTitle(station)));
  const f = form({ station, suggested: "", rj: "", day: (new Date(Date.now() + 330 * 60000).getUTCDay() + 6) % 7 + 1 });
  c.append(f);
  const row = el("div", "row");
  const apply = el("button", "ok", "Apply to schedule");
  apply.onclick = async () => {
    apply.disabled = true; f.msg.textContent = "";
    try { await api("/admin/apply", { method: "POST", body: JSON.stringify({ change: f.read(), from: "made on the review page" }) }); c.remove(); load(); }
    catch (e) { apply.disabled = false; f.msg.textContent = e.message; }
  };
  const cancel = el("button", "plain", "Cancel");
  cancel.onclick = () => c.remove();
  row.append(apply, cancel);
  c.append(row);
  return c;
}
$("newChange").onclick = () => { if ($("newStation").value) $("own").prepend(ownCard($("newStation").value)); };

async function load() {
  const [{ reports, stations }, { changes }, { crashes }] = await Promise.all([api("/admin/reports"), api("/admin/changes"), api("/admin/crashes")]);
  $("crashes").replaceChildren(...(crashes.length ? crashes.map(crashCard) : [el("p", "empty", "None.")]));
  titles = stations;
  if (!$("newStation").options.length) {
    $("newStation").replaceChildren(...Object.entries(stations).map(([id, t]) => Object.assign(el("option", "", t), { value: id })));
  }
  show(true);
  $("pending").replaceChildren(...(reports.length ? reports.map(reportCard) : [el("p", "empty", "Nothing waiting.")]));
  const newest = changes.slice().reverse();
  $("changes").replaceChildren(...(newest.length ? newest.map((c) => changeCard(c, stations[c.station])) : [el("p", "empty", "None yet.")]));
  $("export").value = changes.map((c) => describe(c, stations[c.station])).join("\\n");
  for (const id of ["export", "copy", "foldHelp"]) $(id).hidden = !changes.length;
}
$("go").onclick = () => { key = $("key").value.trim(); localStorage.setItem("tr.adminKey", key); load().catch(() => {}); };
$("key").onkeydown = (e) => { if (e.key === "Enter") $("go").click(); };
$("reload").onclick = () => load().catch(() => {});
$("logout").onclick = () => { localStorage.removeItem("tr.adminKey"); key = ""; show(false); };
$("copy").onclick = () => { navigator.clipboard.writeText($("export").value).then(() => { $("copy").textContent = "Copied"; setTimeout(() => $("copy").textContent = "Copy list", 1500); }); };
if (key) load().catch(() => show(false)); else show(false);
</script></main></body></html>`;
