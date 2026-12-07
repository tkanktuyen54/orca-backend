package com.orca.backend.features.postpaid.controller;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import com.orca.backend.features.postpaid.PostpaidApiContract;
import com.orca.backend.features.postpaid.exception.PostpaidError;
import com.orca.backend.features.postpaid.exception.PostpaidException;

import tools.jackson.databind.json.JsonMapper;

/**
 * Guards {@code P/**} before any controller runs: with {@code orca.postpaid.local-enabled=false} every request gets the 404
 * {@code Postpaid.ModuleDisabled} envelope (K6). An upload rejected by the multipart limits before a handler is chosen is turned
 * into the 413 {@code Postpaid.FileTooLarge} envelope.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class PostpaidModuleFilter extends OncePerRequestFilter {

	private final boolean localEnabled;
	private final JsonMapper json;

	// Bound directly so web slice tests, which load filters but not configuration properties, can create the filter.
	public PostpaidModuleFilter(@Value("${orca.postpaid.local-enabled:true}") boolean localEnabled, JsonMapper json) {
		this.localEnabled = localEnabled;
		this.json = json;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !PostpaidApiContract.covers(request.getRequestURI().substring(request.getContextPath().length()));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
		throws ServletException, IOException {
		if (!localEnabled) {
			write(response, PostpaidException.of(PostpaidError.MODULE_DISABLED));
			return;
		}
		chain.doFilter(request, new HttpServletResponseWrapper(response) {
			@Override
			public void sendError(int status) throws IOException {
				sendError(status, null);
			}

			@Override
			public void sendError(int status, String message) throws IOException {
				if (status == HttpStatus.PAYLOAD_TOO_LARGE.value() && !isCommitted()) {
					write(response, PostpaidException.fileTooLarge());
				} else if (message == null) {
					super.sendError(status);
				} else {
					super.sendError(status, message);
				}
			}
		});
	}

	private void write(HttpServletResponse response, PostpaidException error) throws IOException {
		response.resetBuffer();
		response.setStatus(error.status().value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		response.getOutputStream().write(json.writeValueAsBytes(error.body()));
		response.flushBuffer();
	}
}
