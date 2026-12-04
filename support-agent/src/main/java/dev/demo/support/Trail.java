package dev.demo.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.agent.ExecutionContext;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.ai.agent.graph.NodeInterceptor;
import org.springframework.ai.graph.Node;
import org.springframework.stereotype.Component;

/**
 * Remembers which graph nodes each run went through, so the page can draw the path.
 */
@Component
class Trail implements NodeInterceptor {

	private static final Logger log = LoggerFactory.getLogger("support.graph");

	private final Map<String, List<String>> nodes = new ConcurrentHashMap<>();

	@Override
	public Object aroundNode(Joinpoint jp, Node<Object, Object> node, Object input, ExecutionContext context) {
		log.info("node {}{}", context.getPath(), node.getName());
		if (context.getPath().isEmpty()) {
			nodes.computeIfAbsent(context.getRunId().runId(), id -> new ArrayList<>()).add(node.getName());
		}
		return jp.proceed(node, input, context);
	}

	List<String> take(RunIdentification runId) {
		List<String> taken = nodes.remove(runId.runId());
		return taken != null ? taken : List.of();
	}

}
