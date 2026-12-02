"""Retry only a proven Maven Central HTTP 429 dependency-download failure."""
import re
import subprocess
import sys
import time

DELAYS = (30, 90)
RATE_LIMIT = re.compile(
    r"Could not GET 'https://repo\.maven\.apache\.org/maven2/[^'\r\n]+\.(?:jar|pom)'\. "
    r"Received status code 429 from server: Too Many Requests"
)
DEPENDENCY_FAILURE = re.compile(r"Could not resolve all files for configuration")
# Conservative: if compilation, test assertion, lint or a second distinct task failed,
# propagate the error instead of hiding a genuine product failure.
FAILED_TASK = re.compile(r"^> Task (\S+) FAILED\s*$", re.MULTILINE)
ALLOWED_TASK = re.compile(r":(?:generate\w+UnitTestLintModel|check\w+AarMetadata|lintAnalyze\w+|lintReport\w+|prepareRobolectricSdk)$")
PRODUCT_FAILURE = re.compile(
    r"There were failing tests|\bAssertionError\b|\b(?:\d+) tests? completed, [1-9]\d* failed"
    r"|^e: |Lint found [1-9]\d* errors?|Compilation error",
    re.MULTILINE | re.IGNORECASE,
)

def retryable(output):
    tasks = FAILED_TASK.findall(output)
    return (
        bool(RATE_LIMIT.search(output))
        and bool(DEPENDENCY_FAILURE.search(output))
        and len(tasks) == 1
        and bool(ALLOWED_TASK.search(tasks[0]))
        and not PRODUCT_FAILURE.search(output)
    )

def invoke(args):
    # A temporary spool bounds in-memory output; retain complete streaming CI logs.
    import tempfile
    with tempfile.TemporaryFile(mode="w+t", encoding="utf-8") as log:
        with subprocess.Popen(
            ["gradle", "--console=plain", *args],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, encoding="utf-8", errors="replace",
        ) as process:
            for line in process.stdout:
                print(line, end="", flush=True)
                log.write(line)
            code = process.wait()
        if code == 0:
            return code, ""
        # Refuse to classify very large logs rather than retry with partial evidence.
        log.seek(0)
        output = log.read(4 * 1024 * 1024 + 1)
        return code, output if len(output) <= 4 * 1024 * 1024 else ""

def run(args, execute=invoke, sleep=time.sleep):
    for attempt in range(len(DELAYS) + 1):
        code, output = execute(args)
        if code == 0:
            return 0
        if attempt == len(DELAYS) or not retryable(output):
            return code
        delay = DELAYS[attempt]
        print(f"::warning::Maven Central returned HTTP 429; retrying unchanged Gradle tasks in {delay}s", flush=True)
        sleep(delay)
    raise AssertionError("unreachable")

if __name__ == "__main__":
    sys.exit(run(sys.argv[1:]))
