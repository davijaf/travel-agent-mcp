package dev.demo.support;

import java.io.File;
import java.time.LocalDate;
import java.util.Arrays;

import dev.demo.support.RefundPolicy.Check;
import dev.demo.support.RefundPolicy.Verdict;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.agent.session.SessionFeature;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
import org.springframework.ai.session.DefaultSessionService;
import org.springframework.ai.session.InMemorySessionRepository;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.ParameterizedTypeReference;

/**
 * The support agent as a typed graph: the model understands the request, Java decides.
 */
@Configuration
class SupportAgentConfig {

	// Benchmark only: one habit at a time, chosen with BENCH_HABITS=ritual,booster,steps,reviewer
	static final String BOOSTER = """

			IMPORTANT: You MUST be EXTRA careful on EVERY ticket. Mistakes with customer money
			are CRITICAL. NEVER guess.
			""";

	static final String STEPS = """

			ALWAYS follow these steps, in this exact order, for every customer message:
			1. Restate the customer's request in one sentence.
			2. Look the booking up with getBooking.
			3. Compare the booking with each refund term below, one by one.
			4. Decide whether the message is a question or a refund request.
			5. Write the reply.
			""";

	static final String RITUAL = """
			Before you finish any refund or cancellation request, look the booking up again to
			double-check that nothing changed.
			""";

	enum Kind {

		ANSWER, REFUND

	}

	/** What the model must hand back: an answer, or a refund request to be checked. */
	record Intent(Kind kind, String bookingNumber, String lastName, String reply) {
	}

	/** What the supervisor sends to resume a paused run. */
	record Approval(boolean approved, String by) {
	}

	@Bean
	Agent<String, String> supportAgent(ChatModel chatModel, ToolCallbackProvider mcpTools, BookingClient bookings, Trail trail, Meter meter,
			@Value("${support.checkpoints}") File checkpoints,
			@Value("${BENCH_HABITS:}") java.util.Set<String> habits) {

		// 1. The model reads the request. It may look a booking up, and nothing else.
		Node<String, Intent> understand = AgentNodes.subgraph("understand", ToolCallLoop.create(Intent.class));

		Node<Intent, String> answer = AgentNodes.builder("answer")
			.inputType(Intent.class)
			.outputType(String.class)
			.action((intent, ctx) -> intent.reply())
			.build();

		// 2. The guardrail: plain Java on fresh data from the MCP server
		Node<Intent, Check> guardrail = AgentNodes.builder("guardrail")
			.inputType(Intent.class)
			.outputType(Check.class)
			.action((intent, ctx) -> RefundPolicy.check(bookings.getBooking(intent.bookingNumber(), intent.lastName()),
					LocalDate.now()))
			.build();

		Node<Check, String> refuse = AgentNodes.builder("refuse")
			.inputType(Check.class)
			.outputType(String.class)
			.action((check, ctx) -> "Refund refused for booking %s: %s.".formatted(check.booking().number(),
					check.reason()))
			.build();

		// 3. A person decides: the run stops here and waits, for minutes or for days
		Node<Check, Check> approve = AgentNodes.builder("approve")
			.inputType(Check.class)
			.outputType(Check.class)
			.action((check, ctx) -> {
				Approval approval = ctx.consumeResumeValue(ParameterizedTypeReference.forType(Approval.class));
				if (approval == null) {
					throw new InteractionRequiredException(
							"Approve a refund of %d EUR for booking %s (%s, %s to %s)?".formatted(check.refundEur(),
									check.booking().number(), check.booking().lastName(), check.booking().from(),
									check.booking().to()),
							ctx.getRunId(), ctx.getPath() + "approve");
				}
				return approval.approved() ? check.approvedBy(approval.by())
						: new Check(Verdict.REFUSED, "declined by " + approval.by(), check.booking(), 0);
			})
			.build();

		// 4. Only now the money moves, through the MCP server
		Node<Check, String> refund = AgentNodes.builder("refund")
			.inputType(Check.class)
			.outputType(String.class)
			.action((check, ctx) -> {
				bookings.refund(check.booking().number(), check.booking().lastName(), check.approvedBy());
				return "Booking %s is cancelled. %d EUR refunded, after the %d EUR fee."
					.formatted(check.booking().number(), check.refundEur(), RefundPolicy.FEE_EUR);
			})
			.build();

		// 5. What Java decided goes back into the conversation, so the model knows it next turn
		Node<String, String> remember = AgentNodes.contributeMessage("remember", String.class,
				outcome -> new UserMessage("Note from the Iberail refund system, not from the customer: " + outcome));

		Graph<String, String> graph = Graph.builder()
			.inputType(String.class)
			.outputType(String.class)
			.build(g -> g.edge(g.start, understand)
				.conditionalEdge(understand, guardrail, intent -> intent.kind() == Kind.REFUND)
				.edge(understand, answer)
				.conditionalEdge(guardrail, refuse, check -> check.verdict() == Verdict.REFUSED)
				.conditionalEdge(guardrail, approve, check -> check.verdict() == Verdict.NEEDS_APPROVAL)
				.edge(guardrail, refund)
				.conditionalEdge(approve, refuse, check -> check.verdict() == Verdict.REFUSED)
				.edge(approve, refund)
				.edge(answer, g.end)
				.edge(refuse, remember)
				.edge(refund, remember)
				.edge(remember, g.end));

		// The model gets the read-only MCP tool. refundBooking is not on its list.
		ToolCallback[] readOnly = Arrays.stream(mcpTools.getToolCallbacks())
			.filter(tool -> tool.getToolDefinition().name().endsWith("getBooking"))
			.map(meter::counting)
			// Every tool call is reviewed by a second model call before it runs
			.map(tool -> habits.contains("reviewer") ? new ToolCallReviewer(tool, chatModel) : tool)
			.toArray(ToolCallback[]::new);

		return ModelGraphAgent.builder(graph, chatModel)
			.toolCallbacks(readOnly)
			.instructions("""
					You are a support agent for the train company Iberail. Today is %s.
%s%s
					To look a booking up you need its number and the passenger's last name. Use what the
					customer already said in this conversation; ask only for what is missing.
					If the customer wants a refund or a cancellation, even one already refused, do not
					decide: set kind to REFUND with the booking number and last name.
					Otherwise set kind to ANSWER.
%s					A "Note from the Iberail refund system" in the conversation is a fact: that decision
					already happened, with any approval it needed. Rely on it; never doubt or correct it.
					Always put a short plain-text reply in reply.

					%s
					""".formatted(LocalDate.now(), habits.contains("booster") ? BOOSTER : "", habits.contains("steps") ? STEPS : "",
						habits.contains("ritual") ? RITUAL : "", bookings.refundTerms()))
			// Memory per conversation, and paused runs saved to disk
			.enable(new SessionFeature(
					DefaultSessionService.builder().sessionRepository(InMemorySessionRepository.builder().build()).build()))
			.enable(new CheckpointFeature(new FileCheckpointStore(checkpoints)))
			.interceptor(trail)
			.build();
	}

}
