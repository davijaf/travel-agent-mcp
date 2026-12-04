package dev.demo.booking;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Nothing reaches /mcp without the token. A demo-sized stand-in for OAuth 2.1, which is
 * what a public MCP server should use.
 */
@Component
class BearerTokenFilter extends OncePerRequestFilter {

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
		chain.doFilter(request, response);
	}

}
