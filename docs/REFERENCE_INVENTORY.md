# Reference inventory for the v2.0.0 rebuild (2027-01-02)

Studied before rebuilding: SenPaiScanner (MatinSenPai, Go + Android Compose),
Asha Scanner (ashanews9776-eng, Kotlin/Compose port of SenPai), WhiteDNS
Clean IP Finder / White Scanner family, Network Checker (mirarr-app,
Flutter), ZedSecure's in-client tools (CluvexStudio), plus the wider
clean-IP scanner family (Clean-IP-Scanner, sMb-Scanner, CFScanner).
This is an adopt / improve / reject inventory, not copied code or design.

## What the good ones share (adopt)

- **One primary action, always visible.** SenPai/Asha/ZedSecure put a big
  Start control on the first screen; setup is a short stack of rows above
  it, never below the fold. v1.3.0 buried Start under a finished-scan
  card — the single biggest design failure.
- **Scan / Results / Export as separate workspaces** (SenPai "Signal
  Desk"): configure on Scan, watch/filter/copy live on Results, export
  from Results. Live results are copyable *while* scanning.
- **Two-stage validation**: fast reachability sweep first, then an
  end-to-end test of the shortlist through the user's real config;
  speed test is a separate, explicit step on the shortlist (SenPai:
  "stop when you have enough green, then speed-test that exact list").
- **Config-aware probing**: SNI/Host/path/transport derived from the
  pasted VLESS/Trojan link; empty config = plain probe against a known
  domain. Unsupported transports are said out loud.
- **Neighbor discovery** around hits (SenPai, opt-in; Clean-IP-Scanner):
  edge IPs cluster, so ±neighbours of a verified hit are far more likely
  to work than another random draw. v2 makes it an automatic, clearly
  labelled expansion phase after the main pass (toggleable), plus the
  manual button.
- **Copy top-N at any time** (SenPai copy top 20 / copy all green),
  tap-IP-to-copy with feedback, separate copy vs share, rewritten
  share-link export, TXT/CSV/JSON.
- **Resume/checkpoint + foreground service** (SenPai saves progress,
  WhiteDNS/Asha foreground scanning), pause/resume/stop that actually
  respond.
- **Gentle/calm profile** for restricted networks (SenPai "Gentle",
  WhiteDNS concurrency control): fewer parallel sockets, longer
  timeouts, pacing — Iran mobile networks police SYN bursts, so raw
  concurrency manufactures false timeouts.
- **Honest quality language**: green/amber buckets with the real numbers
  next to them (latency, jitter, loss, Mbps), not a bare score.
- **fa/en + dark/light, Material 3, large touch targets** (Asha,
  ZedSecure), network/ISP indicator in the header (SenPai, ZedSecure).

## Improve on them

- **Progress that never lies**: one resolved counter over a fixed total
  (a target counts when it is finally rejected or verified), separate
  sweep/verify sub-counters, neighbour expansion as its own phase with
  its own counter instead of silently growing the denominator.
- **Real ping, separately measured** (median of bare TCP connects at low
  concurrency, with jitter/loss), never TCP+TLS+TTFB under load.
- **Tunnel RTT measured inside one session** (request→response), with
  the WebSocket/TLS connect time reported separately — v1.x folded the
  handshake into every sample and inflated "delay".
- **Speed measured first-byte→last-byte** with chunked-transfer decoding
  and WebSocket backpressure, so upload is not "queued = sent".
- **Sampling that respects the requested count**: dedupe top-up so the
  total equals the budget, and a v4/v6 budget split so IPv6 ranges
  (astronomically larger) cannot swallow a "both" scan.
- **Verify retry**: a TLS handshake failure gets one low-concurrency
  retry before rejection (DPI resets are not proof an IP is dead).
- **443 only.** CloudFront WebSocket configs live on 443; the 80/443
  option (v1.1.0) only confused verdicts. Rejected permanently.

## Reject

- Cyberpunk/neon terminal themes (Asha), glassmorphism/blur (heavy on a
  Galaxy A14, and v1.1–1.3's cramped cards), chip walls, decorative
  bubbles/constellations, tiny grey text.
- Embedded Xray for this app: SenPai/Asha embed it because Cloudflare
  configs use many transports. Through CloudFront, VLESS/Trojan over
  WebSocket is the usable transport and its framing is small and fully
  testable in pure Kotlin; Xray would add ~12–18 MB of native code and
  a second runtime to test transports CloudFront does not serve
  (REALITY/gRPC/XHTTP/raw TCP). Non-WS configs are labelled unsupported.
- Multi-CDN scope, SNI scanners, proxy checkers, ASN tools (WhiteDNS,
  Network Checker): this app does one job — CloudFront edge IPs.
- Fake precision: single-sample ping, score-only ranking, "clean"
  claims from an open port or a 403.
- Port menus, worker-count knobs on the main screen (modes encode them;
  advanced values stay in Settings).

## v1.3.0 root causes found in audit (fixed in v2)

1. Start button and scan controls below the fold; home led with a
   finished-scan summary card. → Sticky bottom action bar, hero ring,
   controls above it.
2. Progress bar tracked the sweep only: it raced, then stalled during
   TLS verification; ETA/rate were sweep-only fiction.
3. Pause during sweep let in-flight connects expire as timeouts;
   pause during verify held semaphore permits; Stop could not cancel
   blocking OkHttp calls or WebSocket reads.
4. Sweep concurrency 128–256 with no pacing on a policed mobile
   network → manufactured timeouts; verify created a fresh OkHttp
   client (dispatcher+pool) per IP.
5. Sampler: dedupe could shrink the total below the requested count;
   "both" families let IPv6 weights dominate; per-range caps wasted
   budget on tiny ranges.
6. Stage-2 latency included a fresh TLS+WS handshake per sample;
   download speed ignored chunked encoding and counted from request
   send; upload counted queued WebSocket frames.
7. Grade-C (403/404) results could score into "usable/good" buckets.
8. Logo: thin constellation lines + smile, illegible at small size,
   read as a generic network diagram, not a scanner or Amazon.
