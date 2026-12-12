#!/bin/bash
set -e
cd "$(dirname "$0")"

# Create venv if needed
if [ ! -d ".venv" ]; then
    echo "Creating virtual environment..."
    python3 -m venv .venv
fi

# Activate
source .venv/bin/activate

# Install / upgrade deps
pip install -q --upgrade pip
pip install -q -r requirements.txt

# Free the port if something is already listening on it
PORT="${PORT:-8080}"
PIDS="$(lsof -ti "tcp:$PORT" || true)"
if [ -n "$PIDS" ]; then
    echo "Port $PORT in use by PID(s) $PIDS — killing..."
    kill $PIDS 2>/dev/null || true
    sleep 1
    # Force-kill any that survived
    STILL="$(lsof -ti "tcp:$PORT" || true)"
    [ -n "$STILL" ] && kill -9 $STILL 2>/dev/null || true
fi

# Run
PORT="$PORT" REMOTE_DESKTOP_PIN="${PIN:-1234}" python3 server.py
