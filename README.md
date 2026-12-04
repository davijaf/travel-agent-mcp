# travel-agent-mcp

A small case study: a support agent that can say no, and that waits for a person before moving money.

Two Spring Boot applications:

| Module | Port | What it is |
| --- | --- | --- |
| `booking-mcp-server` | 8081 | The booking system, exposed as an MCP server over streamable HTTP |
| `support-agent` | 8080 | A support agent built as a typed graph with the Spring AI Agent module |

Built on Spring Boot 4.2, Spring AI 2.1, Spring AI Agent 0.8.0 (experimental) and Java 21.

## The idea

The model understands what the customer wants. Java decides what is allowed.

```
start -> understand -> answer ------------------------> end
              |
              +-----> guardrail -> refuse ------------> end
                          |
                          +-----> refund -------------> end
                          |
                          +-----> approve -> refund --> end
                                     |
                                     +-----> refuse --> end
```

- **understand**: the model's tool loop. It can call one MCP tool, `getBooking`. `refundBooking` is not on its list.
- **guardrail**: `RefundPolicy`, plain Java. No refund inside 48 hours of departure; above 100 EUR a supervisor decides.
- **approve**: the run stops and is saved to disk. It resumes when a person answers, even after a restart.
- **refund**: only this node calls `refundBooking` on the MCP server.

## The MCP server

`BookingMcpTools` uses three annotations:

- `@McpTool` on `getBooking` and `refundBooking`
- `@McpToolParam` on their parameters
- `@McpResource` on the refund terms (`iberail://terms/refunds`), which the agent reads at startup

`/mcp` answers 401 without the bearer token. The token is a demo-sized stand-in: a public MCP server should use OAuth 2.1.
The server enforces the 48-hour rule too, so a client that skips the guardrail still cannot break it.

## Run it

```bash
export ANTHROPIC_API_KEY=...     # from your environment or secret store
./demo.sh
```

`demo.sh` builds both modules, starts them, and writes what happened to `demo/`:

- `demo/1-mcp-server.txt`: 401 without a token, then the tools and the resource
- `demo/2-conversations.txt`: a lookup, a refund within the rules, a refund refused
- `demo/3-approval.txt`: a 380 EUR refund pauses, the agent restarts, a supervisor approves, the run resumes

To start the two applications and try your own requests, use `./run-local.sh`.

## One thing worth knowing

With Spring AI 2.1 and Spring AI Agent 0.8.0, MCP tool calls made by the model failed with a JSON serialization error:
the MCP tool callback copies the whole tool context into the request metadata, and the agent module keeps its run context there.
`SupportAgentApplication` declares a `ToolContextToMcpMetaConverter.noOp()` bean to stop that.

## Sources

- "Building and Securing MCP Servers for Java Developers", Dan Vega, JavaOne 2026
- "The New Spring AI Agent Module", Josh Long, Coffee + Software
- https://github.com/spring-projects-experimental/spring-ai-agent
