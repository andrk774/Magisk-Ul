# UI resource regression checks

`python -B scripts/check_translations.py --locale ru --strict` now checks all
string resource XML files in both `:core` and `:apk`, rather than only
`core/values*/strings.xml`. This includes the checks/settings panels in
`apk/values*/checks.xml`. Empty labels and incompatible formatting arguments fail
the check; duplicate resource keys across files are rejected. Without `--strict`,
missing translations may use Android's existing default-language fallback.

`python -B scripts/test_translations.py` has nine checks, including a wrong
progress placeholder, empty retry label and a duplicate across files. On
2026-12-28 all nine passed; strict Russian validation covered 265 core and 70 APK
strings with no errors. This checks text resources, not layout, TalkBack output,
the Android build, root operations or installation on a physical phone.

The existing Kotlin loading/cancellation implementation remains the source of
truth. No replacement code was taken from a decompiled APK.
