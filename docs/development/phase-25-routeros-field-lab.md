# Phase 25 — manual isolated RouterOS field lab
2026-12-04. PR #27 passed both mandatory jobs and artifact 15770274423 on run 47198360582, merged 04c77d7abe987cef86720960a47f82870933f6af. Adds a test-source-only JVM field entrypoint; three ordinary unit tests for strict path/mode and exclusive local marker. Existing CI does not run the field entrypoint. No production upload implementation or dependency/version change.

## قبل التنفيذ
يُستخدم راوتر تجريبي معزول فقط (v6.43+ أو v7)، وليس جهاز المشتركين. جهّز بنفسك مجلد هوتسبوت تجريبياً مُصرّحاً به في إعدادات Profile، باسم hadramout-lab-12345678 مثلاً، ولا تربطه بخدمة نشطة. لا تنسخ إليه ملفات الإنتاج. استخدم شهادة API-SSL موثوقة لدى JVM ومطابقة لاسم المضيف، وبصمة SHA256 لمفتاح SSH حصلت عليها مستقلاً من مسؤول الجهاز. لا تتجاوز التحقق من الشهادة أو البصمة. خصص مستخدماً محدود الصلاحيات للاختبار، وملف كلمة مرور خاص خارج المستودع، ومجلد علامات خاص خارج المستودع. لا تضع الأسرار في GitHub أو سطر الأوامر أو سجلات CI. لا ترسل كلمة المرور إلى المحادثة.

## تشغيل محلي
من جذر المشروع، باستخدام JDK 17 وAndroid SDK وإعداد Gradle المعتمد، اضبط متغيرات البيئة التالية محلياً:
- HADRAMOUT_FIELD_HOST — اسم مضيف الراوتر التجريبي الموافق للشهادة
- HADRAMOUT_FIELD_API_PORT (اختياري، 8729)
- HADRAMOUT_FIELD_SSH_PORT (اختياري، 22)
- HADRAMOUT_FIELD_USER
- HADRAMOUT_FIELD_PASSWORD_FILE — مسار ملف خاص خارج المستودع يحتوي كلمة المرور فقط
- HADRAMOUT_FIELD_PIN — بصمة SSH مستقلة SHA256:
- HADRAMOUT_FIELD_PATH — مثال flash/hadramout-lab-12345678/hadramout-probe-12345678.png
- HADRAMOUT_FIELD_MODE=read (الافتراضي)، دون HADRAMOUT_FIELD_CONFIRM

نفّذ:
```
./gradlew :app:runRouterOsPortalLab
```
On Windows use gradlew.bat (or the repository's documented Gradle installation if wrapper files are unavailable). The task runs existing debug tests first. The manual run must report API_SCOPE=READY, SSH_PIN_AND_ABSENCE=READY, READ_ONLY_COMPLETE=true. This establishes only preliminary connectivity and mapping.

Only after independent confirmation of an isolated disposable lab, repeat with HADRAMOUT_FIELD_MODE=write, HADRAMOUT_FIELD_CONFIRM=I_ACCEPT_DISPOSABLE_LAB_WRITE, and HADRAMOUT_FIELD_MARKER_DIR pointing to an existing private directory outside the project. A permanent CREATE_NEW marker is forced before the first write. Do not delete markers or retry uncertain operations. A second deliberate exclusive-create collision uses different bytes on the same disposable test asset; if the server ignores EXCL it may alter that test asset. Never use active portal files. No automatic deletion or rollback. Capture stage markers, model/version, CREATE_RESULT, COLLISION_RESULT, EXPECTED/OBSERVED_SIZE and SHA256, and EXCL_COLLISION_VERIFIED. Retain the disposable file for inspection and remove it manually only after review.

Limitations: JVM field harness is not Android device testing; manual use of existing JSch password policy and JVM default TLS trust, not Android Keystore. API calls and SSH transport use per-operation timeouts, Gradle task has five-minute deadline. Marker is single-attempt safety metadata, not a complete authenticated audit journal. Local marker removal or different host aliases/directories defeats it; only use one controlled workstation. No interruption test on physical devices yet. Field execution and actual RouterOS acceptance remain outstanding. CI tests only configuration and marker behavior; no live router is contacted. Both CI jobs and required package artifact still required before merge.