#!/bin/bash
# The whole emulator session: the tests first, then the screenshots and the screen recording, then the
# alarm check. All in the same emulator session, because the emulator only lives for this one step.
set -u
bash ci/emulator-check.sh
RC=$?
echo "instrumented tests exit code: $RC"
python3 ci/capture.py
echo "capture finished"
python3 ci/forms.py
echo "form pictures finished"
python3 ci/engine-cases.py
echo "engine cases finished"
bash ci/alarm-check.sh
echo "alarm check finished"
exit $RC
