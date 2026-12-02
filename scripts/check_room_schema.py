"""Compare generated schemas to the committed baseline; no destructive migration fallback."""
import json
import pathlib
import subprocess
root = pathlib.Path("app/schemas")
paths = subprocess.check_output(["git", "ls-files", "app/schemas"], text=True).splitlines()
expected = {p for p in paths if p.endswith(".json")}
actual = {p.as_posix() for p in root.rglob("*.json")}
if not expected or actual != expected:
    raise SystemExit(f"Room schema path mismatch: expected {expected}, actual {actual}")
for p in sorted(expected):
    committed = json.loads(subprocess.check_output(["git", "show", f"HEAD:{p}"], text=True))
    generated = json.loads(pathlib.Path(p).read_text(encoding="utf-8"))
    if committed != generated:
        raise SystemExit(f"Room schema changed without reviewed baseline: {p}")
print(f"Verified {len(expected)} Room schema(s)")
