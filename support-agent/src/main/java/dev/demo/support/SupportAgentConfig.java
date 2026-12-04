package dev.demo.support;

import java.io.File;
import java.time.LocalDate;
import java.util.Arrays;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import dev.demo.support.RefundPolicy.Check;
import dev.demo.support.RefundPolicy.Verdict;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.AgentListener;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.checkpoint.CheckpointFeature;
import org.springframework.ai.agent.checkpoint.FileCheckpointStore;
import org.springframework.ai.agent.graph.ModelGraphAgent;
import org.springframework.ai.agent.graph.NodeEvent.NodeStartedEvent;
import org.springframework.ai.agent.graph.builtins.AgentNodes;
import org.springframework.ai.agent.graph.builtins.ToolCallLoop;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.graph.Graph;
import org.springframework.ai.graph.Node;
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

	private static final Logger log = LoggerFactory.getLogger("support.graph");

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
	Agent<String, String> supportAgent(ChatModel chatModel, ToolCallbackProvider mcpTools, BookingClient bookings,
			@Value("${support.checkpoints}") File checkpoints) {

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
				return approval.approved() ? check
						: new Check(Verdict.REFUSED, "declined by " + approval.by(), check.booking(), 0);
			})
			.build();

		// 4. Only now the money moves, through the MCP server
		Node<Check, String> refund = AgentNodes.builder("refund")
			.inputType(Check.class)
			.outputType(String.class)
			.action((check, ctx) -> {
				bookings.refund(check.booking().number(), check.booking().lastName());
				return "Booking %s is cancelled. %d EUR refunded, after the %d EUR fee."
					.formatted(check.booking().number(), check.refundEur(), RefundPolicy.FEE_EUR);
			})
			.build();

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
				.edge(refuse, g.end)
				.edge(refund, g.end));

		// The model gets the read-only MCP tool. refundBooking is not on its list.
		ToolCallback[] readOnly = Arrays.stream(mcpTools.getToolCallbacks())
			.filter(tool -> tool.getToolDefinition().name().endsWith("getBooking"))
			.toArray(ToolCallback[]::new);

		return ModelGraphAgent.builder(graph, chatModel)
			.toolCallbacks(readOnly)
			.instructions("""
					You are a support agent for the train company Iberail. Today is %s.
					To look a booking up you need its number and the passenger's last name.
					If the customer wants a refund or a cancellation, do not decide: set kind to REFUND
					with the booking number and last name. Otherwise set kind to ANSWER.
					Always put a short plain-text reply in reply.

					%s
					""".formatted(LocalDate.now(), bookings.refundTerms()))
			.enable(new CheckpointFeature(new FileCheckpointStore(checkpoints)))
			.listener(AgentListener.of(NodeStartedEvent.class,
					event -> log.info("node {}{}", event.path(), event.node())))
			.build();
	}

}
