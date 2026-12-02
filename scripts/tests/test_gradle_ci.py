import unittest
from scripts.gradle_ci import retryable, run

RATE = """> Task :app:generateReleaseUnitTestLintModel FAILED
> Could not resolve all files for configuration ':app:releaseUnitTestRuntimeClasspath'.
> Could not GET 'https://repo.maven.apache.org/maven2/org/robolectric/nativeruntime-dist-compat/1.0.18/nativeruntime-dist-compat-1.0.18.jar'. Received status code 429 from server: Too Many Requests
"""

class RetryPolicyTest(unittest.TestCase):
    def test_exact_incident(self):
        self.assertTrue(retryable(RATE))
    def test_rejects_test_failure(self):
        self.assertFalse(retryable(RATE + "\nThere were failing tests."))
    def test_rejects_another_failed_task(self):
        self.assertFalse(retryable(RATE + "\n> Task :app:testReleaseUnitTest FAILED"))
    def test_rejects_compilation_error(self):
        self.assertFalse(retryable(RATE + "\ne: unresolved reference"))
    def test_rejects_other_http_status_or_host(self):
        self.assertFalse(retryable(RATE.replace("429", "404")))
        self.assertFalse(retryable(RATE.replace("repo.maven.apache.org", "example.com")))
    def test_rejects_unrelated_failure(self):
        self.assertFalse(retryable("BUILD FAILED"))
    def test_success_after_transient_error(self):
        results = iter([(1, RATE), (0, "")])
        sleeps, commands = [], []
        def execute(args):
            commands.append(list(args))
            return next(results)
        self.assertEqual(0, run(["testReleaseUnitTest", "lintRelease"], execute, sleeps.append))
        self.assertEqual([30], sleeps)
        self.assertEqual(commands[0], commands[1])
    def test_persistent_rate_limit_fails(self):
        sleeps = []
        self.assertEqual(1, run(["lintRelease"], lambda _: (1, RATE), sleeps.append))
        self.assertEqual([30, 90], sleeps)
    def test_no_retry_on_genuine_failure(self):
        sleeps = []
        self.assertEqual(7, run(["testReleaseUnitTest"], lambda _: (7, "There were failing tests"), sleeps.append))
        self.assertEqual([], sleeps)

    def test_sdk_prefetch_rate_limit_is_retryable(self):
        output = RATE.replace("generateReleaseUnitTestLintModel", "prepareRobolectricSdk").replace("releaseUnitTestRuntimeClasspath", "robolectricSdk")
        self.assertTrue(retryable(output))
        self.assertFalse(retryable(output.replace("429", "403")))
        self.assertFalse(retryable(output + "\nThere were failing tests."))

    def test_sdk_pom_rate_limit_is_retryable(self):
        output = RATE.replace("generateReleaseUnitTestLintModel", "prepareRobolectricSdk").replace("releaseUnitTestRuntimeClasspath", "robolectricSdk").replace(".jar'", ".pom'")
        self.assertTrue(retryable(output))
        self.assertFalse(retryable(output.replace("429", "404")))
        self.assertFalse(retryable(output + "\n> Task :app:testDebugUnitTest FAILED"))
