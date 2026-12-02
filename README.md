# Hadramout-Mobile | حضرموت موبايل

Native Android network management and voucher printing. Research baseline — 2026-12-02.

## Scope
Kotlin + Jetpack Compose; local LAN operation without external Internet; multiple MikroTik routers; RouterOS 6/7, Hotspot, User Manager, PPPoE; voucher generation, printing, sales and optional future FreeRADIUS integration. No mandatory hosted backend. No automatic changes to production routers.

## Batch 01 — stages 01–03: research baseline
This is an original design specification, not application code, an exhaustive security audit, or proof of router compatibility. No third-party code has been imported. Project distribution license remains undecided; a public repository is not itself a license.

### 01 — Source and license inventory
| Source | License evidence | Intended use |
|---|---|---|
| [Mikhmon V3](https://github.com/laksa19/mikhmonv3) | GPL-2.0-or-later header in generateuser.php | Functional research only |
| [Mikhmon Native](https://github.com/A282424/mikhmon-native/tree/9fe6f837da23966af8f0149697d7fe4c9b10bde8) | No license file found in inspected tree; permission not verified | Functional research only |
| [PHPNuxBill](https://github.com/hotspotbilling/phpnuxbill/tree/157ca373863cb593676598810126a976cf205bca) | README GPL-2.0-or-later | Functional research only |
| [Pikro](https://github.com/digino/pikro/tree/c86ea1d0c1c392780c8c9001ad702ddfc38e8ab4) | Apache-2.0 repository metadata | Template concepts; no code imported |
| [MikroTik Java API](https://github.com/GideonLeGrange/mikrotik-java) | Apache-2.0 repository metadata | Candidate library, subject to Android/TLS/test review |
| [Voucher Manager](https://github.com/ashrafeldawody/mikrotik-voucher-manager) | MIT repository metadata | Adapter concepts, TypeScript not Android dependency |
| [WireSpot](https://github.com/Uszkido/wirespot) | Proprietary per README | Feature reference only |

Do not copy restricted or copyleft code without license compatibility review and approval. Before adopting a dependency, pin the version, record SPDX, transitive licenses, attribution, security status, reproducibility and test results. Reference inventory is not a dependency approval.

### 02 — Router and Hotspot engine
Inspected sources:
- [Mikhmon generation](https://github.com/laksa19/mikhmonv3/blob/master/hotspot/generateuser.php): reads profiles, accepts generation parameters, adds users with limits and comment grouping; stores temporary batch metadata. The source suppresses PHP errors. Do not reproduce error suppression, implicit comment schema or shared temporary files.
- [Mikhmon Native RouterOsApi.kt](https://github.com/A282424/mikhmon-native/blob/9fe6f837da23966af8f0149697d7fe4c9b10bde8/app/src/main/java/com/mikhmon/native_app/api/RouterOsApi.kt): socket connect, timeouts, sentence framing, login and close; implementation is not adopted. Explicit endpoint identity verification must be tested in our implementation.
- [Java API interface](https://github.com/GideonLeGrange/mikrotik-java/blob/master/src/main/java/me/legrange/mikrotik/ApiConnection.java): socket factory, timeouts, synchronous/asynchronous execution, cancellation.
- [Official API](https://help.mikrotik.com/docs/spaces/ROS/pages/47579160/API), [Hotspot](https://help.mikrotik.com/docs/spaces/ROS/pages/56459266/HotSpot%2B-%2BCaptive%2Bportal), [User Manager](https://help.mikrotik.com/docs/spaces/ROS/pages/2555940/User%2BManager), [REST](https://help.mikrotik.com/docs/spaces/ROS/pages/47579162/REST%20API).

Design contract:
1. Router identity + network ID scope every command, cache entry, and mutation; credentials never logged. API-SSL with validated certificate and hostname or explicit securely established trust, no trust-all. Plain API only with explicit risk consent on trusted private transport; never publicly exposed.
2. Bounded protocol framing, read/write/connect deadlines, cancellation, tag correlation or serialized commands; typed failure, permission denied, unsupported, timeout, ambiguous outcome. No retry of mutations without reconciliation.
3. Read identity/version and available capabilities, then select Hotspot or User Manager v6/v7 adapters. Unsupported is not empty. Test command/field differences with real routers or CHR; no capability assumption from version alone.
4. Use field projection and filtered queries where supported; bounded memory and progressive UI. Router remains authority for actual provisioning and observed usage; local cache marks freshness.
5. Hotspot profile, time limit, data limit, calendar validity, and shared users are distinct; distinguish unknown, unlimited and zero remaining. Preserve existing profiles, comments and scripts. Never silently install schedulers or reset usage.
6. Changes affecting connectivity, deletion, or bulk updates require preview, explicit confirmation, audit records, and postcondition verification.

Required future tests: framing boundary and malformed lengths; EOF/trap/fatal; v6/v7 login and TLS mismatch; timeout after add; duplicate username; missing package; wrong router; read-only permission; out-of-order replies; cancellation; no secret logging; 10k/50k records on appropriate hardware.

### 03 — Voucher, sales and accounting design
Inspected:
- [PHPNuxBill schema](https://github.com/hotspotbilling/phpnuxbill/blob/157ca373863cb593676598810126a976cf205bca/install/phpnuxbill.sql): separate customer, plan, router, transaction, recharge, voucher and accounting tables.
- [Voucher controller](https://github.com/hotspotbilling/phpnuxbill/blob/157ca373863cb593676598810126a976cf205bca/system/controllers/voucher.php): activation invokes recharge and queries transactions/invoices; use independent domain model rather than adopting PHP persistence or authentication.
- [RADIUS handler](https://github.com/hotspotbilling/phpnuxbill/blob/master/radius.php): voucher activation, plan lookup and accounting paths.
- [Pikro voucher rendering](https://github.com/digino/pikro/blob/c86ea1d0c1c392780c8c9001ad702ddfc38e8ab4/web/src/utils/vouchers.ts): converts voucher data and profile metadata into template items, renders and opens print dialog. Our PDF and ESC/POS backends should consume the same immutable rendering model, without HTML printing dependency.

Original domain specification (not implemented):
- Network, Router, BackendCapability, ProfileSnapshot, VoucherBatch, Voucher, ProvisionOperation, PrintJob, Sale, Payment, Distributor, StockMovement, AuditEvent.
- Independent state axes: provisioning (planned/pending/verified/failed/unknown), usage (unknown/unused/active/exhausted/expired), print (not printed/queued/sent/confirmed/uncertain), sales (in stock/reserved/sold/voided). Do not equate sold with used or sent with physically printed.
- Cryptographically secure random codes, configurable alphabet, explicit capacity check, bounded collision handling, uniqueness per network/router/backend as appropriate. Persist stable operation IDs and intended values before network side effects. Reconcile remote exact username and expected properties before retry; ambiguous ownership requires operator review.
- Batch states and per-item result counters derive from durable rows. Local writes use transactions. Router write and database commit are not a single atomic transaction; use durable journal plus reconciliation. Never overwrite an existing unrelated account.
- Price and currency stored as exact integer minor units or validated decimal; immutable historical price and plan snapshot; refunds and corrections are compensating entries. Print and reprint do not generate a new voucher or sale; PDF credentials are sensitive, require explicit export and no public sharing by default.
- Local stock and sales remain available without external Internet; actual router operations need reachable router. Multi-device inventory consistency and authoritative accounting require later explicit sync design.
- Future tests: collision exhaustion, lost reply, process death, duplicate sale, concurrent sale, refund, reprint, missing profile, currency rounding, Arabic rendering, printer disconnect and QR escaping.

Security references: [PHPNuxBill published advisories](https://github.com/hotspotbilling/phpnuxbill/security/advisories) list SQL injection, authentication bypass, insecure reset and plugin upload issues (2026-08-06). These concern that reference project, not Hadramout-Mobile. No conclusion about current affected versions or patch state is made. Requirements: parameterized storage, secure random, auth negative tests, rate limits as appropriate, no executable user-supplied templates/plugins, redact credentials, verify TLS, dependency scanning. Do not embed a RADIUS authentication server in the mobile app.

## Delivery roadmap (60 stages / 20 nominal batches)
| Stages | Scope |
|---|---|
| 01–05 | Source/license inventory; Hotspot research; billing research; RouterOS/User Manager protocol audit; printing/PDF/QR library audit |
| 06–10 | Kotlin scaffold; architecture; Room/migrations; RTL design; CI |
| 11–15 | Binary API; v6/v7; TLS; connection lifecycle; credential security |
| 16–20 | Router CRUD; discovery; dashboard; resources; interfaces |
| 21–25 | Hotspot reads; user CRUD; profiles; sessions; cookies/bindings/login files |
| 26–30 | User Manager v6; v7; profiles/limits; usage/sessions; unified UI |
| 31–35 | Secure generation; uniqueness; batches; recovery; stock/import/export |
| 36–40 | Templates; editor; PDF; ESC/POS; QR/reprint |
| 41–45 | Sales; distributors; stock; payments/debts; reports |
| 46–50 | PPPoE; DHCP/ARP; queues; WAN/PCC/failover; diagnostics |
| 51–55 | VPN; networks; roles; backup/audit; optional FreeRADIUS |
| 56–60 | Code audit; security; performance; hardware tests; signed release |

Workflow: independent branch and PR after baseline; run relevant tests before merging; Android Release tests before APK/AAB packaging. Never bypass failed checks. No claim of real-device compatibility without real evidence. Research documents may precede CI initialization because repository was empty.

Status: 01–03 research baseline documented locally; full upstream code/dependency audit and real integration tests remain pending. 04–05 next, then 06 scaffold. No Android app, CI or binaries yet. No real router or printer used. Initial GitHub upload rejected with HTTP 403; this is the unsaved repository README.