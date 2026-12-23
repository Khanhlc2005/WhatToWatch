package com.project.movie_recommendation.controller;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Server-sent events for one chat turn, written on the request thread so the signed-in user stays available. */
class ChatEventStream {

    private final HttpServletResponse response;
    private final ObjectMapper mapper;
    private boolean started;
    private boolean clientGone;

    ChatEventStream(HttpServletResponse response, ObjectMapper mapper) {
        this.response = response;
        this.mapper = mapper;
    }

    /** Until the first event, a failure can still be answered as an ordinary JSON error. */
    boolean started() {
        return started;
    }

    void send(String event, Object data) {
        if (!started) {
            started = true;
            response.setContentType("text/event-stream;charset=UTF-8");
            response.setHeader("Cache-Control", "no-cache, no-transform");
            response.setHeader("X-Accel-Buffering", "no");
        }
        if (clientGone) return;
        try {
            String text = "event: " + event + "\ndata: " + mapper.writeValueAsString(data) + "\n\n";
            response.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
            response.flushBuffer();
        } catch (IOException e) {
            clientGone = true; // The turn still finishes, so the reply is saved in the conversation.
        }
    }
}
