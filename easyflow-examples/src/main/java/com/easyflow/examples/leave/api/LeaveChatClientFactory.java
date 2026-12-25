package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveTypes.ParentalLeaveRequest;
import org.springframework.ai.chat.client.ChatClient;

/**
 * Supplies the Spring AI {@link ChatClient} that drives the reasoning
 * phase of a parental-leave flow. {@link LeaveModelConfig} returns one
 * shared client for OpenAI or Anthropic; a factory keeps the door open
 * for routing requests to different models (per tenant or per country).
 */
@FunctionalInterface
public interface LeaveChatClientFactory {

    /** Produce a {@link ChatClient} for the supplied request. */
    ChatClient clientFor(ParentalLeaveRequest request);
}
