#!/bin/bash
# Start both apps. Keys come from the environment / macOS Keychain, never from files.
cd "$(dirname "$0")" || exit 1
: "${ANTHROPIC_API_KEY:?set ANTHROPIC_API_KEY}"
export BOOKING_MCP_TOKEN="${BOOKING_MCP_TOKEN:-$(openssl rand -hex 16)}"
export BOOKING_MCP_STATE_SECRET="${BOOKING_MCP_STATE_SECRET:-$(openssl rand -hex 32)}"
mkdir -p logs
java -jar booking-mcp-server/target/booking-mcp-server-1.0.0.jar > logs/booking-mcp-server.log 2>&1 &
until grep -q "Started BookingServer" logs/booking-mcp-server.log; do sleep 0.3; done
java -jar support-agent/target/support-agent-1.0.0.jar > logs/support-agent.log 2>&1 &
until grep -q "Started SupportAgent" logs/support-agent.log; do sleep 0.3; done
echo "booking-mcp-server :8081  support-agent :8080"
