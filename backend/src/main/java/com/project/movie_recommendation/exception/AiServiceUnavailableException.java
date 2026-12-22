package com.project.movie_recommendation.exception;

public class AiServiceUnavailableException extends RuntimeException {
    private Long conversationId;

    /** Set for chat, so the client can retry inside the conversation that already holds its message. */
    public AiServiceUnavailableException forConversation(Long id) {
        this.conversationId = id;
        return this;
    }

    public Long getConversationId() {
        return conversationId;
    }

    public AiServiceUnavailableException(String message) {
        super(message);
    }

    public AiServiceUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
