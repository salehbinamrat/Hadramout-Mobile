# Batch 02 — stages 04–06
2026-12-02. Research and scaffold, not live hardware validation.

## 04 — RouterOS protocol and capability contract
Official references: [API](https://help.mikrotik.com/docs/spaces/ROS/pages/47579160/API), [User Manager](https://help.mikrotik.com/docs/spaces/ROS/pages/2555940/User%20Manager), [v7 profiles](https://manual.mikrotik.com/docs/cli-reference/user-manager/profile/), [REST](https://help.mikrotik.com/docs/spaces/ROS/pages/47579162/REST%20API).
- Binary API uses length-prefixed words, zero-length sentence terminator; correlate tagged replies; recognize !re, !done, !trap, !fatal and v7.18+ !empty. Bound lengths, counts, deadlines and memory. Handle partial reads/EOF. Never treat a trap as successful completion.
- API login changed in v6.43; initial support target v6.43+ and v7, with older challenge-response explicitly unsupported until implemented/tested. API-SSL uses TLS with verified endpoint identity. No public cleartext API.
- Read /system/resource/print and /system/identity/print, then probe capability and permissions using read-only commands; version alone cannot confirm packages.
- Hotspot candidate read paths: /ip/hotspot/user/print, /ip/hotspot/user/profile/print, /ip/hotspot/active/print. Project needed properties only; preserve unknown and absent fields.
- v6 legacy User Manager candidate prefix /tool/user-manager, including user/profile/session; exact activation and fields require v6 fixtures or router verification. Do not apply v7 commands on v6.
- v7 User Manager prefix /user-manager, with user, profile, limitation, profile-limitation, user-profile and session. Profile assignment differs from Hotspot. Check actual package availability, router role and permissions. Do not auto-install packages or migrate v6 database.
- REST is optional v7 only, HTTPS verified. No automatic fallback from TLS failure to insecure transport.
- Distinguish router local ID from stable app UUID; unknown data, unlimited values and zero are separate. All mutations require explicit authorization, typed outcomes and reconciliation before retry.
Acceptance evidence still required: sanitized real responses from v6 and v7, legacy compatibility decision, permission-denied and missing package tests, TLS mismatch, partial response, timeout after write, empty list vs error. No hardware contacted.

## 05 — Print and QR evaluation
| Component | Evidence / license | Decision |
|---|---|---|
| Android PdfDocument | [SDK reference](https://developer.android.com/reference/android/graphics/pdf/PdfDocument) | Native PDF backend candidate, no extra library |
| Android Print Framework | [printing](https://developer.android.com/training/printing) | System print adapter candidate |
| ZXing core | [Apache-2.0](https://github.com/zxing/zxing/blob/master/LICENSE), [QRCodeWriter](https://github.com/zxing/zxing/blob/master/core/src/main/java/com/google/zxing/qrcode/QRCodeWriter.java) | Candidate pure QR encoding |
| DantSu ESC/POS | [repository](https://github.com/DantSu/ESCPOS-ThermalPrinter-Android), MIT metadata, Bluetooth/TCP/USB, documented 3.3.0 JitPack dependency | Evaluate separately before adopting; no dependency added now |

Arabic issues documented: [#74](https://github.com/DantSu/ESCPOS-ThermalPrinter-Android/issues/74), [#239](https://github.com/DantSu/ESCPOS-ThermalPrinter-Android/issues/239), [#499](https://github.com/DantSu/ESCPOS-ThermalPrinter-Android/issues/499). Shape RTL text via Android layout before rasterizing when printer code pages cannot reproduce it. Use measured printer dot width, not assumed paper width; QR quiet zone, sufficient contrast, no resampling blur. Same immutable layout model for preview, PDF and ESC/POS; stream pages and raster strips to bound memory. Do not place credential-bearing QR in public URL or log. Android 12+ Bluetooth runtime permissions requested only when required; USB permission explicit; TCP private network. [Bluetooth permissions](https://developer.android.com/develop/connectivity/bluetooth/bt-permissions).
Test gate: 58/80 mm hardware, RTL mixed digits, PDF A4/A5 dimensions, QR decode round-trip, offline, disconnection, partial job, repeated print without duplicated sale. Distinguish sent vs confirmed vs uncertain. License/transitive audit before adding actual dependencies. No print implementation or physical testing yet.

## 06 — Scaffold
Kotlin 2.2.21, AGP 8.13.2, Gradle 8.13, JDK 17, compile/target SDK 36, min SDK 23, Compose BOM 2025.10.01. Conservative pinned baseline, not claimed latest; [AGP matrix](https://developer.android.com/build/releases/agp-8-13-0-release-notes), [Compose setup](https://developer.android.com/develop/ui/compose/setup-compose-dependencies-and-compiler). Package com.hadramout.mobile, version 0.1.0-dev. Minimal bilingual Compose landing screen with honest unconfigured state. No router permissions or network side effects yet. Gradle provisioned by CI; wrapper and dependency verification planned for stage 10. CI core and release jobs independent; release tests precede APK/AAB build. Debug APK and unsigned release bundle are not production-signed artifacts. No merge until required checks pass.
