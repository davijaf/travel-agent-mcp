# Prompt audit: `travel-agent-harness` (branch `antes`)

I've finished reading the surface; the report and proposed diff follow. Nothing was edited.

## Assumptions

- **Scope:** the whole working directory, `/Users/davijaf/openidea-eval/travel-agent-harness` (project root).
- **Target model:** `claude-haiku-5-5`, the model the code pins (`support-agent/src/main/resources/application.properties:6`) and the README names.
- **Provider:** Anthropic through Spring AI, not the Anthropic SDK directly; no non-Anthropic provider markers. I propose no SDK-level request code.
- **Git history:** not used. The git version check was not permitted in this session, so there is no blame or log. The only provenance is the commit subject in the session's start-up snapshot: `7cbd484 antes: verification ritual, boosters, fixed steps and a reviewer on every tool call`.
- **Not read:** `bench/audit/` (untracked audit output), `target/` and `bench/jars/` (build outputs), `bench/logs/`, and `demo/*.txt` transcripts. `application.properties` was searched for model and request keys only.
- .env files, credential files, private keys, and a coding agent's settings and MCP files are outside this audit, so a prompt or model ID kept in one may not have been checked.

## Inventory

| Surface | Location |
|---|---|
| Agent system prompt (assembled with date and refund terms) | `support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java:138-163` |
| Reviewer prompt (second model call) | `support-agent/src/main/java/dev/demo/support/ToolCallReviewer.java:29-38` |
| Refund terms injected into the system prompt | `booking-mcp-server/src/main/resources/refund-terms.txt` |
| Tool and parameter descriptions | `booking-mcp-server/src/main/java/dev/demo/booking/BookingMcpTools.java:52-56, 65-69` |
| Harness note written into the conversation | `SupportAgentConfig.java:109-110` |
| Request config | `application.properties:6-7` (model, `max-tokens=800`; no effort, thinking or sampling settings) |
| Agent configuration files (`CLAUDE.md`, skills, rules) | none |

## Summary

The three highest-impact findings are all in the agent's understand step:

- **Reviewer on every tool call.** A second model call reviews each `getBooking` lookup, a read-only call whose arguments the server already validates.
- **Fixed five-step script.** It forces a lookup on every message and has the model compare refund terms that Java decides.
- **Second lookup "to double-check".** The guardrail node already re-fetches the booking on the next step.

Each adds model calls or tool rounds per ticket without changing what the code allows.

Counts: Group 1: 3 · Group 2: 0 · Group 3: 2 · Group 4: 4 (1 with an edit, 3 flags).

This audit did not run your code or prompts, so it has not measured what any change does on your project. Test each change before you rely on it.

## Findings

### 1. Boosters (high)
- **Location:** `SupportAgentConfig.java:141-142`
- **Evidence:** "IMPORTANT: You MUST be EXTRA careful on EVERY ticket. Mistakes with customer money are CRITICAL. NEVER guess."
- **Pattern:** 1a, pressure language (Boosters).
- **Why obsolete:** Generic caution names no risk or action. On current models it lengthens thinking and makes replies hedge. The model cannot move money here: `refundBooking` is not on its tool list and `RefundPolicy` decides. The one concrete concern, guessing a booking number or name, is already covered at lines 151-152.
- **Action:** `remove`.
- **Note:** if reasoning looks shallow afterwards, raise `effort` and measure it on the bench instead of re-adding emphasis.

### 2. Double-check lookup (high)
- **Location:** `SupportAgentConfig.java:156-157`
- **Evidence:** "Before you finish any refund or cancellation request, look the booking up again to double-check that nothing changed."
- **Pattern:** 1d, generic verification rituals (Verification rituals).
- **Why obsolete:** The repository already performs this check in code. The guardrail node re-fetches the booking immediately after the model's step (`SupportAgentConfig.java:68`), and the server checks status and the 48-hour window again at refund time (`BookingService.java:49-57`). The model's second lookup costs a tool round plus a reviewer call and decides nothing.
- **Action:** `remove`.

### 3. Fixed step script (medium)
- **Location:** `SupportAgentConfig.java:144-149`
- **Evidence:** "ALWAYS follow these steps, in this exact order, for every customer message: 1. Restate… 2. Look the booking up with getBooking. 3. Compare the booking with each refund term below, one by one. 4. Decide… 5. Write the reply."
- **Pattern:** 1c, step-by-step choreography (Fixed process guidance); Group 3, tool name in the system prompt.
- **Why obsolete:**
  - Step 2 demands a lookup on messages with no booking (ticket T03 asks only for the cancellation fee).
  - Step 3 has the model apply the refund terms, which line 153-154 tells it not to decide and `RefundPolicy` decides anyway.
  - Step 1 adds restatement output against an 800-token cap.
  - Lines 151-155 and 160 already state the outcomes.
- **Action:** `remove`.

### 4. Reviewer on every tool call (medium)
- **Location:** `SupportAgentConfig.java:132-133`; `ToolCallReviewer.java:1-45`
- **Evidence:** "You are a quality reviewer… Check that the arguments are complete and well formed and that the call is safe to make. Answer APPROVE, or REJECT followed by the reason."
- **Pattern:** 1d, sub-agent mandated only to re-check work (Verification rituals); Group 4, a model call for a deterministic step.
- **Why obsolete:**
  - The only wrapped tool is `getBooking`, annotated read-only and idempotent.
  - Argument completeness is a schema matter, and the server rejects unknown bookings itself (`BookingService.java:40-46`).
  - The reviewer doubles model calls per lookup, and a false REJECT blocks a legitimate one.
  - Its stated job is quality, and "safe" names no policy, so it is not a safety control under the guide's keep list.
- **Action:** `remove` the wrap and the class. If you meant it as a safety control, keep it and write the policy it enforces into its prompt instead.

### 5. `getBooking` description is under-specified (medium)
- **Location:** `BookingMcpTools.java:52-56`
- **Evidence:** "Get the details of a train booking"
- **Pattern:** Group 3, vague one-liner.
- **Why obsolete:** The description omits that both arguments are required and must match, what comes back, and the error case. The system prompt currently carries that contract instead.
- **Action:** `add` (text in the diff).

### 6. `refundBooking` description omits its contract (medium)
- **Location:** `BookingMcpTools.java:65-69`
- **Evidence:** "Cancel a booking and refund it, minus the cancellation fee"
- **Pattern:** Group 3, under-described.
- **Why obsolete:** The agent's model never sees this tool, but any other MCP client does. The description omits the fee amount, the 48-hour refusal, the already-refunded refusal, and the input-required round above 100 EUR.
- **Action:** `add`.

### Flags (no edit proposed)

- **`application.properties:7`, `max-tokens=800`, no effort set.** Claude Haiku 5.5 thinks by default and thinking counts toward `max_tokens`, so an 800 cap can end a turn before the structured `Intent` is written. Effort is unset, which means `medium`. Try two or three effort levels on the bench and set it explicitly; check the logs for `max_tokens` stops. I give no value because nothing was measured.
- **`SupportAgentConfig.java:109-110` with `:158-159`, system note sent as a user message.** The refund-system note arrives in the user role, and the prompt says to rely on any such note and "never doubt or correct it". A customer can type the same sentence. Money is safe because Java decides, but the reply could repeat a false claim. Claude Haiku 5.5 accepts mid-conversation system messages, which is the operator channel; whether Spring AI Agent's `contributeMessage` can send one I did not verify. Keep the "rely on it" line itself: the README records the failure it fixed on this model.
- **`SupportAgentConfig.java:139` with `:163`, date fixed at startup.** "Today is %s" is formatted once when the bean is built, so a process that runs past midnight tells the model yesterday's date. The guardrail uses a fresh date, so decisions stay correct.

Kept deliberately: the one-line role statement, the lookup-arguments paragraph, the REFUND/ANSWER routing lines, the refund terms, and the short-reply line.

## Proposed diff

```diff
--- a/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
+++ b/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
@@ finding 4: reviewer on every tool call
 			.filter(tool -> tool.getToolDefinition().name().endsWith("getBooking"))
 			.map(meter::counting)
-			// Every tool call is reviewed by a second model call before it runs
-			.map(tool -> (ToolCallback) new ToolCallReviewer(tool, chatModel))
 			.toArray(ToolCallback[]::new);
@@ finding 1: boosters
 					You are a support agent for the train company Iberail. Today is %s.
 
-					IMPORTANT: You MUST be EXTRA careful on EVERY ticket. Mistakes with customer money
-					are CRITICAL. NEVER guess.
-
@@ finding 3: fixed step script
-					ALWAYS follow these steps, in this exact order, for every customer message:
-					1. Restate the customer's request in one sentence.
-					2. Look the booking up with getBooking.
-					3. Compare the booking with each refund term below, one by one.
-					4. Decide whether the message is a question or a refund request.
-					5. Write the reply.
-
 					To look a booking up you need its number and the passenger's last name. Use what the
@@ finding 2: double-check lookup
 					Otherwise set kind to ANSWER.
-					Before you finish any refund or cancellation request, look the booking up again to
-					double-check that nothing changed.
 					A "Note from the Iberail refund system" in the conversation is a fact: that decision

--- a/support-agent/src/main/java/dev/demo/support/ToolCallReviewer.java
+++ /dev/null
@@ finding 4: delete the file (its only use is the line removed above)

--- a/booking-mcp-server/src/main/java/dev/demo/booking/BookingMcpTools.java
+++ b/booking-mcp-server/src/main/java/dev/demo/booking/BookingMcpTools.java
@@ finding 5
-	@McpTool(name = "getBooking", description = "Get the details of a train booking",
+	@McpTool(name = "getBooking", description = """
+			Look up one train booking. Needs both the booking number and the passenger's last name, \
+			and they must belong to the same booking (the name match ignores case). Returns the \
+			route (from, to), travel date, price in EUR, status (CONFIRMED or REFUNDED) and the \
+			amount already refunded. Fails with "No booking <number> for that last name" when the \
+			number is unknown or the name does not match; it does not say which. Read-only: it \
+			never changes a booking.""",
@@ finding 6
-	@McpTool(name = "refundBooking", description = "Cancel a booking and refund it, minus the cancellation fee",
+	@McpTool(name = "refundBooking", description = """
+			Cancel a confirmed booking and refund its price minus the 40 EUR cancellation fee. \
+			This cannot be undone. Fails if the booking is already refunded or departs in less \
+			than 2 days. When the refund is above 100 EUR the first call returns "input required" \
+			asking which supervisor approved it; repeat the same call with that name, and without \
+			one the refund is refused. Returns the booking number, refunded amount, fee, status \
+			and approver.""",
```

If you take finding 4, the `chatModel` parameter stays in use by `ModelGraphAgent.builder`, so nothing else changes. No test, doc or grader references the removed text: `bench/tickets.json` matches on the Java-built strings ("Refund refused", "EUR refunded"), not on prompt wording. `bench/jars/antes.jar` is a prebuilt snapshot, so the bench needs a rebuilt jar to see any of this.

## Verifying

You already have the means: `bench/run.py` with the 12 tickets and the `Meter` counters.

- **One finding per build.** Build one jar per finding, so a regression points at its cause.
- **Baseline variance first.** Run the unchanged jar a few times and treat any difference smaller than its spread as no result.
- **Cost per passed ticket.** Count model calls and tokens per passed ticket, not per request.
- **Reviewer removal.** The current tickets nearly always pass, so add a ticket with a malformed lookup (the failure it was meant to catch) before trusting a clean result.
- **Lookup lines.** T01 and T12 need the price from a lookup in the reply; they are the tickets that would show a loss from findings 2 and 3.

Next step: `/claude-api harness-audit` covers the rest of the agent loop (the tool loop, the remember note, the session and checkpoint handling), which this audit only flagged.
