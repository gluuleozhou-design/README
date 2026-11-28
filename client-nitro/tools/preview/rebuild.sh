#!/bin/sh
# Fast rebuild: patch runtime, refresh the client copy (auto-stub), compile.
cd /home/claude/preview && python3 patch.py >/dev/null && python3 autostub.py 2>&1 | tail -1
