#!/bin/bash
set -u
python3 ci/battery.py ci/old-polling.apk app/build/outputs/apk/debug/app-debug.apk
echo "battery comparison finished"
