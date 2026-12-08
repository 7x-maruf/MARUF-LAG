# MARUF MOD

Native Android network diagnostics app built with Kotlin.

## Current milestone: v1.0.0
- Repeated TCP connect-latency measurements to Cloudflare 1.1.1.1:443
- Average, minimum, maximum and inter-sample jitter
- Failed TCP connection sample percentage
- Cloudflare DNS-over-HTTPS endpoint reachability check
- GitHub Actions debug APK build

## Accuracy and safety notes
- The latency metric is TCP connection time, not ICMP echo ping and not a direct Free Fire server measurement.
- The failed-sample percentage is a TCP connection failure rate, not packet loss measured from game traffic.
- The DoH test checks reachability of Cloudflare's HTTPS DNS endpoint. It does not change Android Private DNS settings or route all DNS queries through Cloudflare.
- This release does not implement a VPN tunnel, game packet interception, packet modification, injection, anti-cheat bypass, or region spoofing.
- A future WireGuard client requires a trusted VPN gateway, key management, privacy disclosure and explicit user consent. VPN use cannot guarantee lower ping or guarantee that a game account is risk-free.

## Build
GitHub Actions runs on every push to main and can also be started manually from Actions. Download the MARUF-MOD-debug artifact from a successful run.
