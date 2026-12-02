# CI incident 01 — missing sdkmanager

2026-12-02; [run 46932409944](https://github.com/salehbinamrat/Hadramout-Mobile/actions/runs/46932409944), head ed2827c59d0f1c824d91a24921e16b906739e655.

Both Core (job 143644565068) and Release (job 143644565305) failed at Install SDK before compilation or tests: sdkmanager: command not found, exit 127. JDK and Gradle provisioning succeeded. Root cause: workflow assumed SDK command-line tools were already available in PATH on the runner. Test and artifact steps were skipped, not failed assertions.

Correction: use android-actions/setup-android v4.0.3 pinned to commit 138b5fb1cf087fdb4c5f3c621466fe304d0cf2e3 in both jobs. Install platform-tools, API 36 and build-tools 35.0.0 explicitly. Verify sdkmanager and actual android.jar/aapt2 before Gradle. Checkout no longer retains credentials. Keep parallel jobs, all lint/unit tests and packaging gates; no continue-on-error or skipped mandatory checks. Deprecated Node warnings in existing actions are nonfatal and will be reviewed in stage 10.

Acceptance: fresh PR run on corrected head, both jobs successful and APK/AAB artifacts present. Until then phase 06 is not accepted; main is unchanged. Stages 07–09 remain blocked by the build gate.
