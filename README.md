# مهام الموبايل — app + emulator tests

The app: one screen, add a rule, choose the SIM, permission buttons, rules list with an on/off switch.
Rules live in SharedPreferences and are watched by a foreground service, restarted on boot.

- `app/src/main` — the app itself (Java, no third party libraries).
- `app/src/test` — 42 plain-JVM tests for the rule decisions (no Android needed).
- `app/src/androidTest` — instrumented tests that run the real app on a real Android emulator.
- `.github/workflows/android-emulator.yml` — boots an emulator, installs the APK, runs the
  instrumented tests, then kills the app process and relaunches it to check a saved rule is still there.
