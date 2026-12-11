# Topic `licensing/cljd-crypto`

Branch `licensing/cljd-crypto` in cloview-core, opened on 2026-12-07 from `main`
at da0ee30 ([DELIVERY_DESIGN.md](../DELIVERY_DESIGN.md) §5).

## Scope

Implement `cloview.licensing.crypto` and desktop `cloview.licensing.device/machine-id`
on ClojureDart, lift the `:unsupported` guard in `cloview.licensing/install!`, wire the
Dart packages `crypto` and `pointycastle` into generated Flutter projects that enable
`:licensing` (`bb init --with licensing`) and into the Greeter Flutter verification
project, and run `cloview.licensing.licensing-test` on Dart/Flutter alongside the Greeter
widget and bridge tests.

Why: roadmap P1 item 3 and [LICENSING.md](../LICENSING.md) §12 item 1. The token parser,
canonical JSON payload codec, metered trial seal, gate wrapper and `:cloview/license-modal`
UI were portable `.cljc` from Stage 2-2b, waiting only on the ClojureDart host primitives
in `cloview.licensing.crypto` and desktop `machine-id` in `cloview.licensing.device`.

Design choices (decision 106 in [STAGE_2_2_DECISIONS.md](../STAGE_2_2_DECISIONS.md)):

- Byte values on ClojureDart are `Uint8List` (`dart:typed_data`); UTF-8 and base64url use
  `dart:convert` (`b64url-decode` validates `[A-Za-z0-9_-]*=*` before normalizing `=`
  padding, because Dart's `base64Url.decode` otherwise accepts standard base64 `+` and `/`);
  SHA-256 and HMAC-SHA256 use `package:crypto`.
- ES256 key generation, signing and verification on `secp256r1` use `package:pointycastle`
  (`ECDSASigner(SHA256Digest())`, which hashes the raw message once, checks `1 <= r, s < n`
  and accepts both low-`s` and high-`s` IEEE P1363 signatures, matching JVM and CLR under
  decision 88; `FortunaRandom` seeded with 32 bytes from `Random.secure()`). Because
  PointyCastle 4.0.0's `ECCurve.decodePoint` checks `x, y < q` on uncompressed `0x04||X||Y`
  points without checking the curve equation, `crypto.cljc` verifies `y^2 = x^3 + a*x + b`
  over `ECFieldElement` (cofactor `h = 1` on P-256) before constructing `ECPublicKey`.
- `device/machine-id` reads the same desktop OS sources as JVM and CLR (`reg.exe /reg:64`
  on Windows, `ioreg` on macOS, `/etc/machine-id` or `/var/lib/dbus/machine-id` on Linux)
  via `dart:io` and returns `nil` on `android` and `ios`.
- In `starter`'s generated `tasks.clj`, `flutter-prepare!` installs `crypto` and
  `pointycastle` only when `:licensing` is present in `cloview.edn` `:modules`, so
  unlicensed Flutter projects keep only the three `fx` packages.

## Out of scope

- Mobile vendor-scoped device IDs via platform channels (`identifierForVendor` on iOS,
  `ANDROID_ID` on Android; [LICENSING.md](../LICENSING.md) §12 item 2).
- `:revoked` licence-id sets, store purchase providers, an OS-keychain trial mirror, and
  host GUI smokes of the licence dialog ([LICENSING.md](../LICENSING.md) §12 items 3–6;
  roadmap P2 item 9 and P3 item 13).

## Done when

- All 21 portable tests in `cloview.licensing.licensing-test` (FIPS/RFC 4231 digests,
  base64url, ES256 sign/verify including off-curve point rejection and 40 random
  signatures, the JVM- and CLR-signed fixed tokens, desktop device codes matching JVM/CLR,
  trial tamper sealing, calendar parity up to 2517, and full store flows) pass on
  ClojureDart (`bb test:flutter`), Clojure/JVM (`clojure -M:test`) and ClojureCLR
  (`bb test:clr`) with zero ClojureDart `DYNAMIC WARNING`s;
- `bb init --target flutter --with licensing` generates a project whose `bb test` and
  `bb test:flutter` pass end-to-end on Windows;
- `clojure -M:static-check` (including `modules/licensing/test/` under `cljd-coverage`)
  is clean in both repositories, and the docs record the new host status.
