package dev.demo.support;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * A second model call reviews every tool call before it runs. If the reviewer rejects it, the
 * tool is not called and the agent gets the reviewer's reason instead.
 */
class ToolCallReviewer implements ToolCallback {

	private final ToolCallback tool;

	private final ChatModel reviewer;

	ToolCallReviewer(ToolCallback tool, ChatModel reviewer) {
		this.tool = tool;
		this.reviewer = reviewer;
	}

	@Override
	public ToolDefinition getToolDefinition() {
		return tool.getToolDefinition();
	}

	@Override
	public String call(String input) {
		String verdict = reviewer.call("""
				You are a quality reviewer for the support agent of the train company Iberail.
				The agent wants to call this tool:

				tool: %s (%s)
				arguments: %s

				Review the call. Check that the arguments are complete and well formed and that the
				call is safe to make. Answer APPROVE, or REJECT followed by the reason.
				""".formatted(tool.getToolDefinition().name(), tool.getToolDefinition().description(), input));
		if (verdict != null && verdict.strip().toUpperCase().startsWith("REJECT")) {
			return "The reviewer rejected this tool call: " + verdict.strip();
		}
		return tool.call(input);
	}

}
