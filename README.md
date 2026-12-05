# travel-agent-mcp

A small case study: a support agent that can say no, and that waits for a person before moving money.

Two Spring Boot applications:

| Module | Port | What it is |
| --- | --- | --- |
| `booking-mcp-server` | 8081 | The booking system, exposed as an MCP server over streamable HTTP |
| `support-agent` | 8080 | A support agent built as a typed graph with the Spring AI Agent module |

This is the second step of an earlier single-application version, where the booking tools, the memory and the
refusal rule all lived inside the agent. Here the tools moved to an MCP server and the agent was rebuilt as a graph.

Demo video (92 seconds, en-US captions):
https://github.com/davijaf/travel-agent-mcp/releases/download/demo-v1/travel-agent-mcp-demo.mp4

Built on Spring Boot 4.2, Spring AI 2.1, Spring AI Agent 0.8.0 (experimental) and Java 21.

## The idea

The model understands what the customer wants. Java decides what is allowed.

```
start -> understand -> answer ---------------------------------> end
              |
              +-----> guardrail -> refuse ------------> remember -> end
                          |                                ^
                          +-----> refund ------------------+
                          |          ^
                          +-----> approve (then refund, or refuse)
```

- **understand**: the model's tool loop. It can call one MCP tool, `getBooking`. `refundBooking` is not on its list.
- **guardrail**: `RefundPolicy`, plain Java. No refund inside 48 hours of departure; above 100 EUR a supervisor decides.
- **approve**: the run stops and is saved to disk. It resumes when a person answers, even after a restart.
- **refund**: only this node calls `refundBooking` on the MCP server.
- **remember**: what Java decided is added to the conversation, so the model knows it on the next message.

Each conversation is a session: the agent remembers the booking number and name given earlier, so a customer can say
"cancel it" three messages later. A paused run and the conversation memory are separate things: the first is on disk,
the second is in memory in this demo.

## The MCP server

`BookingMcpTools` uses three annotations:

- `@McpTool` on `getBooking` (marked read-only) and `refundBooking` (marked destructive)
- `@McpToolParam` on their parameters
- `@McpResource` on the refund terms (`iberail://terms/refunds`), which the agent reads at startup

`/mcp` answers 401 without the bearer token. The token is a demo-sized stand-in: a public MCP server should use OAuth 2.1.
The server enforces the 48-hour rule too, so a client that skips the guardrail still cannot break it.

## MCP 2026-07-28 ("MCP 2.0")

Both applications speak the stateless 2026-07-28 revision of the protocol, through Spring AI 2.1.0 and the MCP Java SDK 2.2.0.
Four changes from that revision are used here:

| Change | Where it shows |
| --- | --- |
| **No session.** No `initialize`, no `Mcp-Session-Id`: each request carries its protocol version and client capabilities in `_meta`, and a new `server/discover` tells what the server offers. | `spring.ai.mcp.server.protocol=MODERN` on the server, `connections.bookings.protocol=MODERN` on the client. `demo/1-mcp-server.txt` calls `server/discover` and `tools/list` with no handshake. |
| **Multi Round-Trip Requests.** A tool can answer "input required" instead of a result; the client retries the same call with the answer. It replaces server-initiated elicitation, and nothing is held on the server between rounds. | `refundBooking` above 100 EUR returns an `InputRequiredResult` asking who approved it. `BookingClient` answers with the supervisor from the graph's `approve` node, never from the model; no approver, no refund. Server and agent now both enforce the approval. |
| **`Mcp-Method` and `Mcp-Name` headers.** Every POST names its method and target, so a gateway can route or audit without reading the body. | `BearerTokenFilter` logs them (`tools/call refundBooking`). |
| **Cacheable results.** `ttlMs` and `cacheScope` on lists and resources. | The refund terms are cacheable for an hour, `public`. |

The client side changed with it: `BookingClient` uses the modern `McpSyncClient`
(`client.tool("refundBooking").arguments(...).formElicitation(...).call()`), and the bearer token goes through
an `McpHttpRequestCustomizer`. Modern connections take the base URL; the SDK appends `/mcp`.

Not used: tasks (now an extension), `subscriptions/listen`, handles for state across calls, and MCP Apps.
The bearer token is still a stand-in for OAuth, whose rules this revision also tightens.

## Run it

```bash
export ANTHROPIC_API_KEY=...     # from your environment or secret store
./demo.sh                        # generates the MCP token and the request-state secret
```

`demo.sh` builds both modules, starts them, and writes what happened to `demo/`:

- `demo/1-mcp-server.txt`: 401 without a token, then discovery, tools and resource with no handshake, and the first round of a refund that needs approval
- `demo/2-conversation-approval.txt`: one conversation over several messages; a 380 EUR refund pauses, the agent restarts, a supervisor approves, the run resumes, and the booking server shows the two rounds of the refund call
- `demo/3-conversations-rules.txt`: a customer who insists is refused twice, and a small refund goes through with nobody involved

To start the two applications and try your own requests, use `./run-local.sh`, then open http://localhost:8080.
The page shows the customer chat, the path each request took through the graph, and the supervisor's approval panel.

## What was tested

All four ran against the real model (`claude-haiku-5-5`); the transcripts are in `demo/`.

| Scenario | What happened |
| --- | --- |
| A conversation over several messages | The agent asks for what is missing, looks the booking up and remembers it on later messages |
| A 380 EUR refund | HTTP 202 and a paused run; the agent is restarted; a supervisor approves; the run resumes from the checkpoint and finishes |
| A 49 EUR refund within the rules | Refunded with nobody involved |
| A customer insisting on an exception one day before departure | Refused twice by `RefundPolicy`, not by the prompt |

After the restart, only `approve`, `refund` and `remember` run. None of them calls the model, so resuming costs no model call.

## Two things worth knowing

**MCP tool calls failed to serialize.** With Spring AI 2.1 and Spring AI Agent 0.8.0, MCP tool calls made by the model failed with a JSON serialization error:
the MCP tool callback copies the whole tool context into the request metadata, and the agent module keeps its run context there.
`SupportAgentApplication` declares a `ToolContextToMcpMetaConverter.noOp()` bean to stop that.

**The model distrusted a decision recorded as its own words.** When `remember` added the code's decision to the
conversation as an assistant message, the model doubted it and, on the next message, tried to "correct" a refund that
had really happened. Two changes fixed it: the decision is now recorded as a note from the refund system
(`"Note from the Iberail refund system, not from the customer: ..."`), and the refunded amount is stored on the booking
record (`refundedEur`), so a later lookup agrees with the note.

## Status

The Spring AI Agent module is experimental and only days old. This is a study, not something to put in production.

## Reference

- https://github.com/spring-projects-experimental/spring-ai-agent
