#!/bin/bash
# Only the engine cases: real battery levels driven by adb, with what the app itself logged and did.
set -u
python3 ci/engine-cases.py
echo "engine cases finished"
