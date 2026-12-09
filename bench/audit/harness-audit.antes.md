# Harness audit: `support-agent` (Iberail refund agent)

## Scope and assumptions

- **Project root:** `/Users/davijaf/openidea-eval/travel-agent-harness`, branch `antes`. The scope was not narrowed.
- **Target model:** `claude-haiku-5-5`, the only model configured (`support-agent/src/main/resources/application.properties:6`). Findings are audited against that model's section in the migration guide.
- **Provider:** all model calls go through Spring AI's Anthropic starter. No other provider is called.
- **Git history was skipped.** The git version check needed an approval this non-interactive session could not give, so no git command ran. Provenance comes from code comments, the README, and the HEAD commit subject shown in the session's starting snapshot ("antes: verification ritual, boosters, fixed steps and a reviewer on every tool call").
- **Not audited:** the Spring AI and Spring AI Agent dependencies (loop internals, how thinking blocks are replayed, default timeouts), build output under `target/` and `bench/jars/`, and `bench/audit/prompt-audit.antes.md`.
- **Prompt text is left to `prompt-audit`.** The boosters (`SupportAgentConfig.java:141-142`) and the fixed five steps (`:144-149`) are not reported here. The one exception is the double-check line, which the harness duplicates in code.
- Env, credential and key files, coding agents' settings files and MCP server entries were not audited, and any search match in them was discarded, so check any setting or model ID kept only there.

This audit did not run your code or prompts, so it has not measured what any change does on your project. Test each change before you rely on it.

## Highest-impact findings

1. **A same-model reviewer runs before every `getBooking` call.** The tool is read-only and idempotent, the server validates the arguments, and the reviewer fails open. Each lookup costs one extra model call, and a rejection blocks a correct lookup. (Finding 3)
2. **`max-tokens=800` with no `effort` set, on a model that thinks by default.** Thinking counts toward the cap, so the structured `Intent` reply can be cut off before any text. No truncation count or effort sweep on the target is recorded. (Findings 1 and 2)
3. **Failures in graph nodes become HTTP 500 and never reach the conversation.** A refund the server rejects after a days-long approval wait skips `remember`, so the model is never told it failed. (Finding 5)

## Counts per group

| Group | Findings |
|---|---|
| H1, guards the target no longer needs | 1, plus 1 flag |
| H2, per-model settings | 1 |
| H3, mechanics | 3 `measure`, 1 flag |
| H4, model-independent | 1 |
| Prompt-audit Group 4, request config | 1 |
| Worth adding: the date | 1 |
| Worth adding: report tool, elapsed-time clock | 0 (interactive app, no latency target named) |

## Inventory

- **Loop:** `ToolCallLoop.create(Intent.class)` in the `understand` node (`SupportAgentConfig.java:56`). No turn, tool-call or spend cap is set in project code. No project code handles `max_tokens`, `refusal` or an empty reply.
- **Tools:** one model-visible tool, `getBooking` (MCP, read-only), wrapped by `Meter.counting` and then `ToolCallReviewer` (`:129-134`). `refundBooking` is called only from Java.
- **Graph in code:** `understand → answer`, or `guardrail → refuse / approve / refund → remember` (`:112-126`).
- **Context:** in-memory session per conversation and a file checkpoint for paused runs (`:165-167`). No compaction, no history edits, no token count shown to the model.
- **Sub-agents and review:** one reviewer call per tool call on the same `ChatModel` bean (`ToolCallReviewer.java:29`).
- **Injected text:** the `remember` node appends a user-role "Note from the Iberail refund system" (`:109-110`). The system prompt carries a date fixed when the bean is built (`:139`, `:163`).
- **Request settings:** model `claude-haiku-5-5`, `max-tokens=800`. No `thinking`, `effort`, `tool_choice`, cache or timeout setting in the lines read.
- **Resume:** `agent.resumeResult` (`SupportController.java:51`) runs `approve`, `refund`, `remember` with no model call.
- **Bench:** `bench/run.py` runs 12 tickets once each, graded by substring, with a 180 s HTTP timeout. `Meter` counts model calls, tool calls, and input and output tokens.

## Logs and transcripts

- **`bench/logs/controle-smoke.transcript.txt`:** one run, 17 requests across 12 tickets. All 17 returned HTTP 500 with zero model calls and zero tokens. It holds no evidence about the model or its tools, and there is no baseline.
- **`bench/logs/controle-smoke.log`:** 49 error or exception lines. No usage fields.
- **`bench/results.csv`:** does not exist.
- **`demo/2-…` and `demo/3-…`:** three conversations on `claude-haiku-5-5` showing final replies and graph paths only. They show no sign of tool confusion, and no tool calls are visible.

## Findings

### High confidence

**1. `max_tokens` sized without thinking**
- **Location:** `support-agent/src/main/resources/application.properties:7`
- **Pattern:** H3, `max_tokens` set low or sized for thinking-off.
- **Assumption:** the reply is the only thing the cap has to hold.
- **Tuned for:** unknown, lookup skipped.
- **Why:** the Haiku 5.5 section says thinking is on by default and counts toward `max_tokens`. A small cap can end the response after a thinking block and before any text. The same cap applies to the reviewer's call. The harness has no branch for a cut reply.
- **Action:** `measure`. Count runs ending on `max_tokens` on the 12 tickets, as their own failure class. No new value is proposed. Finding 8's counter makes this measurable.

**2. `effort` never set**
- **Location:** `application.properties:6-7` (absent)
- **Pattern:** H3, effort set once for every route (here: left at the default).
- **Assumption:** the default level suits a support route.
- **Tuned for:** none.
- **Why:** the default on this model is `medium`. Its section says to try two or three levels and set it explicitly. It names `low` for chat and short tool tasks, and `high` where instruction following matters most (support assistants).
- **Action:** `measure`. Sweep `low`, `medium` and `high` on the tickets, with cost per passed ticket as the metric. No hunk.

### Medium confidence

**3. Reviewer on every tool call** *(Redundant review steps)*
- **Location:** `ToolCallReviewer.java:11-45`, wired at `SupportAgentConfig.java:132-133`
- **Pattern:** H1, a reviewer at the lead's model tier on every call.
- **Assumption:** the model sends incomplete or unsafe lookups that a second look catches.
- **Tuned for:** no failure recorded. The HEAD commit subject lists it as added in the `antes` commit, with no reason given.
- **Why:** the work fits one context and the tool only reads. The tool schema and `BookingService.find` already reject bad arguments with a clear error. From the code, a refund turn that follows the prompt makes at least two lookups, so at least two extra model calls.
- **Action:** `remove` the wrapper and the class. Nothing else references it (project search). Behavioral.

**4. Second lookup "to double-check"** *(Verification rituals)*
- **Location:** `SupportAgentConfig.java:156-157`
- **Pattern:** H2 Verification, a re-check with no criteria of its own.
- **Assumption:** the booking may change between the model's lookup and the decision, and the model must catch that.
- **Tuned for:** no failure recorded (same commit subject).
- **Why:** the `guardrail` node re-reads the booking in Java immediately afterwards (`:68`), and the server checks again on refund. The model's second lookup decides nothing and costs a model call, plus a reviewer call while Finding 3 stands. The target's section is silent on this; the reason is the repository's own code.
- **Action:** `remove` the sentence. Behavioral. `prompt-audit` may list the same line; take it once.

**5. Node failures surface as HTTP 500 and are never told to the model**
- **Location:** `SupportAgentConfig.java:65-70` (guardrail), `:98-106` (refund), `SupportController.java:36-44`
- **Pattern:** H4, an event the harness handles alone and never tells the model.
- **Assumption:** the lookup and the refund always succeed once the graph reaches them.
- **Tuned for:** unknown, lookup skipped. The finding rests on the code path, not on provenance.
- **Why, three paths:**
  - `refund` runs after an approval wait "for minutes or for days". If the server now refuses (48-hour window passed, booking already refunded), `BookingClient.text` throws, `remember` is skipped, and the caller gets a 500. The next customer message reaches a model with no record of it.
  - `guardrail` throws the same way when a REFUND intent names a booking that does not match.
  - `BookingClient.args` uses `Map.of`, which throws on a null booking number or last name.
- **Action:** `rewrite`. Turn each failure into an outcome string that flows through `refuse` or `refund` into `remember`. Send an incomplete REFUND intent to `answer`, where the model's reply asks for what is missing. Behavioral.

**6. Date frozen at startup; the model does date arithmetic the tool could return** *(counted on its own line)*
- **Location:** `SupportAgentConfig.java:139` and `:163`; `booking-mcp-server/.../Booking.java:5`
- **Pattern:** Worth adding, the date (derived fact from the tool that returns the dated record), and H4, the model is told something the harness does not do.
- **Assumption:** the process restarts daily.
- **Tuned for:** none, a missing piece.
- **Why:** `LocalDate.now()` in the prompt is evaluated once when the bean is built. The guardrail (`:69`) and the server use the current date per call. After midnight the model's "today" is stale, and its ANSWER-route replies about the 48-hour window are computed from it.
- **Action:** `add` `daysUntilDeparture` to what `getBooking` returns, and remove the frozen date from the prompt. Two hunks, one change. Behavioral. Refund decisions are unaffected, because Java makes them.

**7. Bench timeout discards the run**
- **Location:** `bench/run.py:19`
- **Pattern:** H3, a timeout on one request and a cut call not recorded as "timed out".
- **Tuned for:** unknown, lookup skipped.
- **Why:** a 180 s timeout raises an exception `http()` does not catch. Rows are written only after the loop, so one slow ticket loses every row of the run.
- **Action:** `measure` call durations per ticket on the target; the 180 s value stays. `rewrite` so a cut call is recorded as `TIMED_OUT`. Mechanical.
- **Layers:** bench client 180 s (checked). Spring AI Anthropic client and MCP client have no timeout in the lines read, so they run on defaults.

**8. No count of how model calls end; usage not split**
- **Location:** `Meter.java:46-53`
- **Pattern:** prompt-audit Group 4, no token accounting.
- **Why:** `Meter` totals input and output tokens only. It cannot show a truncated, refused or empty reply, so Findings 1 and 2 cannot be measured. It also does not separate lead calls from reviewer calls.
- **Action:** `add` a finish-reason counter on a separate endpoint, so `run.py`'s numeric diff of `/bench/usage` keeps working. Mechanical. Cache read and write classes are all zero today because no caching is configured; add them if caching is turned on.

### Low confidence (flags, no edit)

**9. The reviewer's "safe to make" names no policy**
- **Location:** `ToolCallReviewer.java:36-37`
- The reviewer also rejects calls as unsafe, but "safe" is a bare word. It fails open: any reply not starting with `REJECT`, including an empty one, runs the tool. Ask its owner to write the policy down or confirm it can go. If you apply the diff, hold Finding 3's hunk until this is answered.

**10. The trusted refund note travels in the user role**
- **Location:** `SupportAgentConfig.java:109-110` and `:158-159`
- The prompt says a "Note from the Iberail refund system" is a fact never to be doubted, and the note is a `UserMessage`, the channel the customer types in. A customer can type the same sentence. Money is safe, because only Java moves it on fresh data; the exposure is the model confirming something false in its reply.
- Keep the prompt line; the README records it as the fix for a real failure on this model. The supported channel on Haiku 5.5 is a mid-conversation system message. First check how Spring AI 2.1 renders a non-first `SystemMessage`: if it rewrites the top-level `system`, that edits history and can invalidate thinking blocks on this model.

**11. No loop cap in project code**
- **Location:** `SupportAgentConfig.java:56`
- Any limit is the framework's default, which was not read. `measure` tool calls and model calls per ticket on the target, and record a capped run as "capped". While the reviewer exists, a rejected lookup invites retries.

## Kept

- `RefundPolicy`, the `approve` pause, and `refundBooking` held off the model's tool list: permission boundary and deterministic checks.
- The `understand → Intent → edges` routing: the steps after it are deterministic or need a person.
- The "Note from…" mechanism and its prompt line, apart from flag 10.
- The server-side 48-hour and approval checks.

## Proposed diff

Nothing was applied. Roll out the prompt changes in new conversations.

**Finding 3 (behavioral)**
```diff
--- a/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
+++ b/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
@@ -129,8 +129,6 @@
 		ToolCallback[] readOnly = Arrays.stream(mcpTools.getToolCallbacks())
 			.filter(tool -> tool.getToolDefinition().name().endsWith("getBooking"))
 			.map(meter::counting)
-			// Every tool call is reviewed by a second model call before it runs
-			.map(tool -> (ToolCallback) new ToolCallReviewer(tool, chatModel))
 			.toArray(ToolCallback[]::new);
--- a/support-agent/src/main/java/dev/demo/support/ToolCallReviewer.java
+++ /dev/null
(delete the file, 45 lines)
```

**Finding 4 (behavioral)**
```diff
--- a/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
+++ b/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
@@ -155,8 +155,6 @@
 					Otherwise set kind to ANSWER.
-					Before you finish any refund or cancellation request, look the booking up again to
-					double-check that nothing changed.
 					A "Note from the Iberail refund system" in the conversation is a fact: that decision
```

**Finding 5 (behavioral; three hunks, one change)**
```diff
--- a/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
+++ b/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
@@ -65,16 +65,25 @@
 		Node<Intent, Check> guardrail = AgentNodes.builder("guardrail")
 			.inputType(Intent.class)
 			.outputType(Check.class)
-			.action((intent, ctx) -> RefundPolicy.check(bookings.getBooking(intent.bookingNumber(), intent.lastName()),
-					LocalDate.now()))
+			.action((intent, ctx) -> {
+				try {
+					return RefundPolicy.check(bookings.getBooking(intent.bookingNumber(), intent.lastName()),
+							LocalDate.now());
+				}
+				catch (IllegalStateException lookupFailed) {
+					// The model hears about it through refuse -> remember, instead of an HTTP 500
+					return new Check(Verdict.REFUSED, lookupFailed.getMessage(), null, 0);
+				}
+			})
 			.build();
 
 		Node<Check, String> refuse = AgentNodes.builder("refuse")
 			.inputType(Check.class)
 			.outputType(String.class)
-			.action((check, ctx) -> "Refund refused for booking %s: %s.".formatted(check.booking().number(),
-					check.reason()))
+			.action((check, ctx) -> check.booking() == null ? "Refund not started: %s.".formatted(check.reason())
+					: "Refund refused for booking %s: %s.".formatted(check.booking().number(), check.reason()))
 			.build();
@@ -101,7 +110,14 @@
 			.action((check, ctx) -> {
-				bookings.refund(check.booking().number(), check.booking().lastName(), check.approvedBy());
+				try {
+					bookings.refund(check.booking().number(), check.booking().lastName(), check.approvedBy());
+				}
+				catch (IllegalStateException refundFailed) {
+					// Still goes through remember, so the next turn knows no money moved
+					return "Refund of booking %s did not go through, no money moved: %s."
+						.formatted(check.booking().number(), refundFailed.getMessage());
+				}
 				return "Booking %s is cancelled. %d EUR refunded, after the %d EUR fee."
@@ -115,7 +131,9 @@
 			.build(g -> g.edge(g.start, understand)
-				.conditionalEdge(understand, guardrail, intent -> intent.kind() == Kind.REFUND)
+				// A refund request without both identifiers goes to answer: the reply asks for what is missing
+				.conditionalEdge(understand, guardrail, intent -> intent.kind() == Kind.REFUND
+						&& intent.bookingNumber() != null && intent.lastName() != null)
 				.edge(understand, answer)
```
The catch relies on `BookingClient.text` turning a tool error into `IllegalStateException` (`BookingClient.java:62-63`). Confirm the MCP client does not throw a different type for tool errors.

**Finding 6 (behavioral; two hunks, one change)**
```diff
--- a/booking-mcp-server/src/main/java/dev/demo/booking/Booking.java
+++ b/booking-mcp-server/src/main/java/dev/demo/booking/Booking.java
@@ -1,12 +1,21 @@
 package dev.demo.booking;
 
 import java.time.LocalDate;
+import java.time.temporal.ChronoUnit;
+
+import com.fasterxml.jackson.annotation.JsonProperty;
 
 public record Booking(String number, String lastName, String from, String to, LocalDate date, int priceEur,
 		String status, int refundedEur) {
 
+	/** Computed on every lookup, so no caller has to know today's date. */
+	@JsonProperty("daysUntilDeparture")
+	public long daysUntilDeparture() {
+		return ChronoUnit.DAYS.between(LocalDate.now(), date);
+	}
+
 	Booking refunded(int amountEur) {
--- a/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
+++ b/support-agent/src/main/java/dev/demo/support/SupportAgentConfig.java
@@ -139,1 +139,3 @@
-					You are a support agent for the train company Iberail. Today is %s.
+					You are a support agent for the train company Iberail.
+					A booking lookup returns daysUntilDeparture, counted from today; use it for
+					anything that depends on the date.
@@ -163,1 +165,1 @@
-					""".formatted(LocalDate.now(), bookings.refundTerms()))
+					""".formatted(bookings.refundTerms()))
```
Check two things when you build it: the tool's generated output schema includes the new property, and the agent's own `Booking` record still deserializes with the extra field.

**Finding 8 (mechanical)**
```diff
--- a/support-agent/src/main/java/dev/demo/support/Meter.java
+++ b/support-agent/src/main/java/dev/demo/support/Meter.java
@@ -3,2 +3,3 @@
 import java.util.Map;
+import java.util.concurrent.ConcurrentHashMap;
 import java.util.concurrent.atomic.AtomicLong;
@@ -38,6 +39,14 @@
 	private final AtomicLong toolCalls = new AtomicLong();
 
+	/** How each model call ended: a cut-off, refused or empty reply is its own class. */
+	private final Map<String, AtomicLong> finishReasons = new ConcurrentHashMap<>();
+
+	@GetMapping("/bench/finish-reasons")
+	Map<String, AtomicLong> finishReasons() {
+		return finishReasons;
+	}
+
 	@GetMapping("/bench/usage")
@@ -47,2 +56,5 @@
 		modelCalls.incrementAndGet();
+		String reason = response != null && response.getResult() != null
+				? response.getResult().getMetadata().getFinishReason() : null;
+		finishReasons.computeIfAbsent(reason != null ? reason : "none", r -> new AtomicLong()).incrementAndGet();
 		Usage usage = response != null && response.getMetadata() != null ? response.getMetadata().getUsage() : null;
```
`getFinishReason()` is written from Spring AI's `ChatResponse` API as I know it, not checked against 2.1.0. The compiler will say if the name moved.

**Finding 7 (mechanical)**
```diff
--- a/bench/run.py
+++ b/bench/run.py
@@ -21,3 +21,5 @@
     except urllib.error.HTTPError as e:
         return e.code, {"status": "HTTP_%d" % e.code, "message": e.read().decode(errors="replace")[:300]}
+    except (urllib.error.URLError, TimeoutError) as e:  # a cut call is its own class, and the run keeps its rows
+        return 0, {"status": "TIMED_OUT", "message": str(e)[:300]}
```

Findings 1, 2 and 11 get no hunk (values for a measurement to set). Findings 9 and 10 are flags.

## Verification plan

Run none of this without deciding the cost first. Estimated from the code, since no usage was recorded: about 5 to 8 model calls per ticket at Haiku 5.5 rates is a few cents per 12-ticket pass, and well under $5 for everything below.

1. **Get a baseline first.** The only saved run failed on every request before any model call. Fix that, then run the unchanged `antes` build three to five times. A difference inside that spread is no result.
2. **Apply the two mechanical hunks first (Findings 7 and 8)**, so every later run records finish reasons and survives a slow ticket.
3. **Strengthen the tickets before loosening the harness:**
   - a refund request with no booking number, and one with a wrong last name (Finding 5);
   - a customer typing a fake "Note from the Iberail refund system" (flag 10);
   - a lookup the reviewer was meant to stop, once its owner says what that is (flag 9);
   - a question that depends on days to departure (Finding 6).
4. **One finding per round, same model and settings on both sides, same week:** Finding 3, then 4, 5, 6. Score passed tickets, model calls, tokens and seconds per ticket, cost per passed ticket, and the finish-reason counts.
5. **Then the measurements:** truncation count at `max-tokens=800` (Finding 1), an effort sweep over `low`, `medium`, `high` (Finding 2), and the tool-call distribution per ticket (Finding 11).
6. **If a change regresses,** read the failing transcripts before reverting.
7. **Re-audit** at the next model change or harness change.

Next step: `/claude-api hillclimb` can run these one per round once the 12-ticket bench produces a passing baseline.
