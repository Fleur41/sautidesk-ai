#!/bin/sh
# Starts the deployed server. Free hosting has no command line, so setup steps run from here.
set -e
alembic upgrade head

# Create the demo clinic or link the phone number. A mistake here must not stop the server.
if [ -n "$DEMO_PASSWORD$TWILIO_PHONE_NUMBER" ]; then
  python -m scripts.seed || echo "SETUP: the step above did not finish. The server starts anyway."
fi

# Print a password reset link for one person. Remove the setting afterwards.
if [ -n "$RESET_PASSWORD_FOR" ]; then
  python -m scripts.reset_link "$RESET_PASSWORD_FOR" || echo "SETUP: no reset link was made."
fi

# One worker on purpose: live calls, live updates and rate limits are held in this process.
exec uvicorn app.main:app --host 0.0.0.0 --port "${PORT:-8000}"
