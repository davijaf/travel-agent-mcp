package dev.demo.booking;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Nothing reaches /mcp without the token. A demo-sized stand-in for OAuth 2.1, which is
 * what a public MCP server should use.
 */
@Component
class BearerTokenFilter extends OncePerRequestFilter {

	private static final Log log = LogFactory.getLog("booking.mcp");

	private final byte[] expected;

	BearerTokenFilter(@Value("${booking.mcp.token}") String token) {
		this.expected = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String header = request.getHeader("Authorization");
		byte[] given = (header != null ? header : "").getBytes(StandardCharsets.UTF_8);
		if (!MessageDigest.isEqual(expected, given)) {
			response.setHeader("WWW-Authenticate", "Bearer");
			response.sendError(HttpServletResponse.SC_UNAUTHORIZED, "Missing or invalid bearer token");
			return;
		}
		// MCP 2026-07-28: no session id; every POST names its method and target in headers,
		// so a gateway can route, rate-limit or audit without reading the JSON body
		if ("POST".equals(request.getMethod())) {
			log.info("%s %s".formatted(request.getHeader("Mcp-Method"),
					request.getHeader("Mcp-Name") != null ? request.getHeader("Mcp-Name") : ""));
		}
		chain.doFilter(request, response);
	}

}
