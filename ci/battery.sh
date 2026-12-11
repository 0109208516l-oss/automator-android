#!/bin/bash
# Old build against new build, same emulator, same stored state, same window.
set -u
OLD="$1"
NEW="$2"
echo "old build: $OLD"
echo "new build: $NEW"
python3 ci/battery.py "$OLD" "$NEW"
echo "battery comparison finished"
