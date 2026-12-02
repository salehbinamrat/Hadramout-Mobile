# CI incident 03 — Maven Central rate limit

Run [46964869058](https://github.com/salehbinamrat/Hadramout-Mobile/actions/runs/46964869058), release job 143762846130, head 98772f405a99df63d7c8b7f676019fe65617bc73. Android Core succeeded; Release failed at :app:generateReleaseUnitTestLintModel resolving :app:releaseUnitTestRuntimeClasspath. Maven Central returned HTTP 429 for org.robolectric:nativeruntime-dist-compat:1.0.18. Packaging correctly skipped. Previous main run 46964406953 succeeded.

Mitigation: same Gradle tasks, same dependency and same version, no new repositories or disabling tests. Bounded retry only for the observed Maven Central JAR HTTP 429 dependency failure and a single allowlisted dependency/lint-model task. Wait 30s then 90s, maximum three attempts. Any test assertion, compilation error, lint error, other failed task, unrelated status, unknown or oversized log, or exhausted retry returns failure. No continue-on-error. Core and Release remain parallel, with tests before packaging. Nine CI retry-policy tests run before Android tests in each job.

Limit: no guarantee Maven Central availability; retry is intentionally narrow and will not mask other errors. Fresh workflow and artifact verification required before merging PR #4. Stages 16–18 remain blocked pending validation.
