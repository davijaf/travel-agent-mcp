#!/bin/bash
# Runs the whole case study and writes what happened to demo/*.txt.
# Needs ANTHROPIC_API_KEY in the environment. Nothing secret is written to disk.
cd "$(dirname "$0")" || exit 1
: "${ANTHROPIC_API_KEY:?set ANTHROPIC_API_KEY}"
export BOOKING_MCP_TOKEN="$(openssl rand -hex 16)"
MCP=localhost:8081/mcp
AGENT=localhost:8080/support
mkdir -p demo logs
rm -rf "${TMPDIR:-/tmp}/support-agent-checkpoints"
stop() { pkill -f "$1-1.0.0.jar"; sleep 1; }
start() { java -jar "$1/target/$1-1.0.0.jar" > "logs/$1.log" 2>&1 & until grep -q "Started" "logs/$1.log"; do sleep 0.3; done; }
field() { python3 -c "import json,sys; print(json.load(sys.stdin).get('$1') or '')"; }
show() { python3 -c "
import json,sys,textwrap
d=json.load(sys.stdin)
print('  HTTP $1  ' + d['status'])
print(textwrap.fill(d['message'], 86, initial_indent='  ', subsequent_indent='  '))"; }
rpc() { curl -s -X POST $MCP -H "Authorization: Bearer $BOOKING_MCP_TOKEN" -H 'Content-Type: application/json' \
	-H 'Accept: application/json, text/event-stream' ${SID:+-H "Mcp-Session-Id: $SID"} "$@"; }
ask() { echo; echo "> $2"; curl -s -o demo/.reply -w '%{http_code}' -X POST "$AGENT/$1" -H 'Content-Type: text/plain' -d "$2" > demo/.code
	show "$(cat demo/.code)" < demo/.reply; }
nodes() { echo "  graph: $(grep support.graph logs/support-agent.log | sed 's/.*: node //' | grep -v / | tail -n "$1" | tr '\n' ' ')"; }

stop support-agent; stop booking-mcp-server
./mvnw -q -B package || exit 1
start booking-mcp-server

{
	echo '$ curl -X POST localhost:8081/mcp            # no token'
	echo "  HTTP $(curl -s -o /dev/null -w '%{http_code}' -X POST $MCP -H 'Content-Type: application/json' -d '{}')  Unauthorized"
	echo
	echo '$ curl -X POST localhost:8081/mcp -H "Authorization: Bearer ***"   # initialize, then list'
	rpc -D demo/.headers -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1"}}}' \
		| python3 -c "import json,sys; d=json.load(sys.stdin)['result']; print('  HTTP 200  server:', d['serverInfo']['name'], d['serverInfo']['version'], ' protocol:', d['protocolVersion'])"
	SID=$(grep -i mcp-session-id demo/.headers | awk '{print $2}' | tr -d '\r')
	rpc -d '{"jsonrpc":"2.0","method":"notifications/initialized"}' > /dev/null
	rpc -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' | grep '^data:' | cut -c6- \
		| python3 -c "import json,sys; [print('  tool      %-14s %s' % (t['name'], t['description'])) for t in json.load(sys.stdin)['result']['tools']]"
	rpc -d '{"jsonrpc":"2.0","id":3,"method":"resources/list"}' | grep '^data:' | cut -c6- \
		| python3 -c "import json,sys; [print('  resource  %-14s %s' % (r['name'], r['uri'])) for r in json.load(sys.stdin)['result']['resources']]"
} > demo/1-mcp-server.txt

start support-agent
{
	echo '# Conversation A: one session, the agent remembers'
	ask silva "Hi! I have a trip booked with you. Can you check it for me?"
	ask silva "Sure: booking 103, last name Silva."
	ask silva "Something came up. Please cancel it and refund me."
	nodes 3
	RUN=$(field run < demo/.reply)
	echo
	echo '$ kill support-agent && java -jar support-agent.jar      # the paused run is on disk'
	stop support-agent; start support-agent
	echo "  $(grep -oE 'Started SupportAgentApplication in [0-9.]+ seconds' logs/support-agent.log)"
	echo
	echo '$ curl -X POST localhost:8080/support/silva/{run}/approval -d {"approved":true,"by":"Ana"}'
	curl -s -o demo/.reply -w '%{http_code}' -X POST "$AGENT/silva/$RUN/approval" -H 'Content-Type: application/json' \
		-d '{"approved":true,"by":"Ana"}' > demo/.code
	show "$(cat demo/.code)" < demo/.reply
	echo "  graph after the restart: $(grep support.graph logs/support-agent.log | sed 's/.*: node //' | tr '\n' ' ')"
} > demo/2-conversation-approval.txt

{
	echo '# Conversation B: the customer insists, the rule does not move'
	ask santos "Cancel booking 101, last name Santos, and refund me."
	ask santos "Come on, it leaves tomorrow but I have been a loyal customer for 10 years. Make an exception."
	nodes 4
	echo
	echo '# Conversation C: a small refund needs nobody'
	ask costa "Please cancel booking 102, last name Costa, and refund me."
	nodes 4
} > demo/3-conversations-rules.txt

stop support-agent; stop booking-mcp-server
rm -f demo/.reply demo/.code demo/.headers
cat demo/*.txt
