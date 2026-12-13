"""Run only the read-only boot control probe with temporary command fixtures."""
from pathlib import Path
import os
import subprocess
import tempfile

src = Path(__file__).with_name("app_functions.sh").read_text()
probe = src[src.index("select_bootctl() {"):src.index("# Recheck after installation")]
assert "set-active" not in probe and "mark-boot" not in probe

with tempfile.TemporaryDirectory() as temp:
    root = Path(temp)
    for name in ("system", "vendor"):
        probe = probe.replace(f"/{name}/bin/bootctl", f"./{name}")
    probe = 'getprop() { echo "$SDK"; }\n' + probe + 'select_bootctl ./app "$SLOT"\n'

    def check(name, sdk, slot, expected=None, **tools):
        trace = root / "actions"
        trace.write_text("")
        for tool in ("system", "vendor", "app"):
            path = root / tool
            if tool not in tools:
                path.unlink(missing_ok=True)
                continue
            count, current, exit_code = tools[tool]
            path.write_text(f"""#!/bin/sh
echo "$0 $1" >> actions
case "$1" in
  get-number-slots) echo '{count}' ;;
  get-current-slot) echo '{current}'; exit {exit_code} ;;
  *) exit 77 ;;
esac
""")
            path.chmod(0o700)
        result = subprocess.run(
            ["sh"], input=probe, cwd=root, text=True, capture_output=True, timeout=15,
            env=dict(os.environ, SDK=str(sdk), SLOT=slot),
        )
        assert result.returncode == (0 if expected else 1), (name, result)
        assert result.stdout == (f"./{expected}\n" if expected else ""), (name, result)
        assert not result.stderr, result.stderr
        actions = trace.read_text()
        if slot not in ("_a", "_b"):
            assert not actions
        if not str(sdk).isdigit() or int(sdk) < 31:
            assert "./app " not in actions
        assert all(s.split()[-1] in ("get-number-slots", "get-current-slot")
                   for s in actions.splitlines())
        print("PASS", name)

    a, b = (2, 0, 0), (2, 1, 0)
    check("single slot", 28, "", system=a, app=a)
    check("unrecognized slot", 35, "_c", system=a, app=a)
    check("no utility", 35, "_a")
    check("no compatible utility on Android 9", 28, "_a", app=a)
    check("Android 9 system tool", 28, "_a", "system", system=a, app=a)
    check("vendor tool on Android 9", 28, "_b", "vendor", vendor=b)
    check("reject packaged tool on API 30", 30, "_a", app=a)
    check("packaged tool on API 31", 31, "_a", "app", app=a)
    check("prefer system tool", 36, "_b", "system", system=b, app=b)
    check("no supported HAL", 36, "_b", system=(0, 1, 0))
    check("unexpected slot count", 36, "_b", system=(3, 1, 0))
    check("inconsistent state", 36, "_b", system=a, app=b)
    check("non-numeric current slot", 36, "_a", app=(2, "unknown", 0))
    check("failed query with output", 31, "_a", app=(2, 0, 1))
    check("missing SDK", "", "_b", app=b)
    check("malformed SDK", "unknown", "_a", app=a)
