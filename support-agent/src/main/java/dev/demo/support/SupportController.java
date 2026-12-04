package dev.demo.support;

import dev.demo.support.SupportAgentConfig.Approval;

import org.springframework.ai.agent.Agent;
import org.springframework.ai.agent.InteractionRequiredException;
import org.springframework.ai.agent.RunIdentification;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
class SupportController {

	private final Agent<String, String> agent;

	SupportController(Agent<String, String> agent) {
		this.agent = agent;
	}

	record Reply(String status, String message, String session, String run) {
	}

	@PostMapping("/support")
	ResponseEntity<Reply> ask(@RequestBody String message) {
		RunIdentification runId = RunIdentification.random();
		try {
			return done(agent.result(message, runId).output(), runId);
		}
		catch (InteractionRequiredException paused) {
			// 202: accepted, waiting for a person. The run is on disk, not in memory.
			return ResponseEntity.status(HttpStatus.ACCEPTED)
				.body(new Reply("WAITING_FOR_APPROVAL", paused.getPayload().toString(), runId.sessionId(),
						runId.runId()));
		}
	}

	@PostMapping("/support/{session}/{run}/approval")
	ResponseEntity<Reply> approve(@PathVariable String session, @PathVariable String run,
			@RequestBody Approval approval) {
		RunIdentification runId = new RunIdentification(session, run);
		return done(agent.resumeResult(runId, approval).output(), runId);
	}

	private ResponseEntity<Reply> done(String answer, RunIdentification runId) {
		return ResponseEntity.ok(new Reply("DONE", answer, runId.sessionId(), runId.runId()));
	}

}
