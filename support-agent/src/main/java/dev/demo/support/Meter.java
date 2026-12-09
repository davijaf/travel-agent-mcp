package dev.demo.support;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import reactor.core.publisher.Flux;

/**
 * Benchmark only: counts model calls, tokens and the model's tool calls, so two versions of
 * the agent can be compared ticket by ticket. Counters are cumulative; the runner reads them
 * before and after each ticket.
 */
@Configuration
@RestController
class Meter {

	private final AtomicLong modelCalls = new AtomicLong();

	private final AtomicLong inputTokens = new AtomicLong();

	private final AtomicLong outputTokens = new AtomicLong();

	private final AtomicLong toolCalls = new AtomicLong();

	/** How each model call ended: a cut-off, refused or empty reply is its own class. */
	private final Map<String, AtomicLong> finishReasons = new ConcurrentHashMap<>();

	@GetMapping("/bench/finish-reasons")
	Map<String, AtomicLong> finishReasons() {
		return finishReasons;
	}

	@GetMapping("/bench/usage")
	Map<String, Long> usage() {
		return Map.of("modelCalls", modelCalls.get(), "inputTokens", inputTokens.get(), "outputTokens",
				outputTokens.get(), "toolCalls", toolCalls.get());
	}

	private void record(ChatResponse response) {
		modelCalls.incrementAndGet();
		String reason = response != null && response.getResult() != null
				? response.getResult().getMetadata().getFinishReason() : null;
		finishReasons.computeIfAbsent(reason != null ? reason : "none", r -> new AtomicLong()).incrementAndGet();
		Usage usage = response != null && response.getMetadata() != null ? response.getMetadata().getUsage() : null;
		if (usage != null) {
			inputTokens.addAndGet(usage.getPromptTokens() != null ? usage.getPromptTokens() : 0);
			outputTokens.addAndGet(usage.getCompletionTokens() != null ? usage.getCompletionTokens() : 0);
		}
	}

	/** Every model call in the application goes through here. */
	@Bean
	@Primary
	ChatModel meteredChatModel(AnthropicChatModel model) {
		return new ChatModel() {
			@Override
			public ChatResponse call(Prompt prompt) {
				ChatResponse response = model.call(prompt);
				record(response);
				return response;
			}

			@Override
			public Flux<ChatResponse> stream(Prompt prompt) {
				AtomicReference<ChatResponse> last = new AtomicReference<>();
				return model.stream(prompt).doOnNext(last::set).doOnComplete(() -> record(last.get()));
			}

			@Override
			public ChatOptions getDefaultOptions() {
				return model.getDefaultOptions();
			}

			@Override
			public ChatOptions getOptions() {
				return model.getOptions();
			}
		};
	}

	/** Counts each tool call the model makes. */
	ToolCallback counting(ToolCallback tool) {
		return new ToolCallback() {
			@Override
			public ToolDefinition getToolDefinition() {
				return tool.getToolDefinition();
			}

			@Override
			public String call(String input) {
				toolCalls.incrementAndGet();
				return tool.call(input);
			}
		};
	}

}
