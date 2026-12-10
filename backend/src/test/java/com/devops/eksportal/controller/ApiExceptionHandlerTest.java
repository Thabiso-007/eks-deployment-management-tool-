package com.devops.eksportal.controller;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The UI renders {@code detail} straight into a toast, so the RFC 7807 mapping is part of the
 * contract: "not registered" or "never ran" must reach the developer as a 400 with the message.
 */
class ApiExceptionHandlerTest {

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    @Test
    void mapsIllegalArgumentToABadRequestProblem() {
        ProblemDetail problem = handler.handleIllegalArgument(
                new IllegalArgumentException("Service 'payments-api' is not registered. Register its repository first."));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST.value());
        assertThat(problem.getTitle()).isEqualTo("Invalid request");
        assertThat(problem.getDetail()).contains("is not registered");
    }

    @Test
    void mapsUnexpectedFailuresToAPortalError() {
        ProblemDetail problem = handler.handleGeneric(new IllegalStateException("kubeconfig unreadable"));

        assertThat(problem.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR.value());
        assertThat(problem.getTitle()).isEqualTo("Portal error");
        assertThat(problem.getDetail()).isEqualTo("kubeconfig unreadable");
    }
}
