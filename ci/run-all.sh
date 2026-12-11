#!/bin/bash
# The whole emulator session: the tests first, then the screenshots and the screen recording.
# Both run in the same emulator session, because the emulator only lives for this one step.
set -u
bash ci/emulator-check.sh
RC=$?
echo "instrumented tests exit code: $RC"
python3 ci/capture.py
echo "capture finished"
exit $RC
