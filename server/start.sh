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

# Run
REMOTE_DESKTOP_PIN="${PIN:-1234}" python3 server.py
