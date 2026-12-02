# Batch 03 — architecture, persistence, UI (07–09)
2026-12-02. Baseline PR #1 passed run 46939690413 (both jobs, APK/AAB artifact 15638977229) and merged at 4275753120dd30980f29f376e8b4b714eb1f82ad.

07: package-level domain/repository/use case/data/UI separation within app; lifecycle ViewModel, StateFlow, cancellation, explicit loading/storage failures, retry for read failure. Dependency direction: UI -> domain, data -> domain. Manual injection for initial scope, modularization and DI review as features grow. No router connection or credentials yet.

08: Room 2.8.4 and KSP 2.2.21-2.0.5, schema version 1, unique normalized network name, network-scoped router metadata, FK restrict, unique endpoint per network. No destructive migration fallback. No old schema exists to migrate; export v1 JSON via CI for review and commit before any schema changes. Future upgrades need explicit migrations and migration tests. No secret fields; credential storage is a later security phase. Robolectric API 35 native SQLite tests run in both JVM test tasks; real device validation still required. Room uses its default asynchronous executors.

09: Arabic/English strings, Material 3 light/dark theme, system RTL and lifecycle-aware UI; working local network creation/list and duplicate/invalid/storage error states. No simulated live status. Colors provisional. Device and accessibility tests still pending.

Dependencies are pinned conservatively: https://developer.android.com/jetpack/androidx/releases/room ; https://github.com/google/ksp/releases/tag/2.2.21-2.0.5 ; https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16.1 . No external print/API libraries yet. Version 0.2.0-dev.

Acceptance: both Core and Release tests/lint pass and development APK/AAB produced; collect generated Room schema from CI and check in before migration work. Verify v1 metadata and test report. No claim of actual router, printer, or real-device support. No merge before checks.
