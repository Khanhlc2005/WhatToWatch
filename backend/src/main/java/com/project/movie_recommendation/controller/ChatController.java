package com.project.movie_recommendation.controller;

import com.project.movie_recommendation.dto.request.ChatMessageRequest;
import com.project.movie_recommendation.dto.response.ApiResponse;
import com.project.movie_recommendation.dto.response.ChatMessageResponse;
import com.project.movie_recommendation.dto.response.ConversationResponse;
import com.project.movie_recommendation.dto.response.ConversationDetailResponse;
import com.project.movie_recommendation.exception.AiServiceUnavailableException;
import com.project.movie_recommendation.service.ConversationService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/chat")
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class ChatController {

    static String UNAVAILABLE = "The movie assistant is temporarily unavailable. Please try again.";

    ConversationService conversationService;
    ObjectMapper objectMapper;

    /** {@code POST /chat} as server-sent events: {@code stage} events, then one {@code result} or {@code error}. */
    @PostMapping("/stream")
    public void streamMessage(@RequestBody @Valid ChatMessageRequest request, HttpServletResponse response) {
        ChatEventStream events = new ChatEventStream(response, objectMapper);
        try {
            events.send("result", conversationService.streamMessage(request,
                    stage -> events.send("stage", Map.of("stage", stage))));
        } catch (AiServiceUnavailableException e) {
            if (!events.started()) throw e;
            log.error("Chat stream failed: {}", e.getMessage());
            events.send("error", e.getConversationId() == null
                    ? Map.of("message", UNAVAILABLE)
                    : Map.of("message", UNAVAILABLE, "conversationId", e.getConversationId()));
        } catch (RuntimeException e) {
            if (!events.started()) throw e;
            log.error("Chat stream failed", e);
            events.send("error", Map.of("message", UNAVAILABLE));
        }
    }

    @PostMapping
    public ApiResponse<ChatMessageResponse> sendMessage(@RequestBody @Valid ChatMessageRequest request) {
        return ApiResponse.<ChatMessageResponse>builder()
                .result(conversationService.sendMessage(request))
                .build();
    }

    @GetMapping("/conversations")
    public ApiResponse<List<ConversationResponse>> getMyConversations() {
        return ApiResponse.<List<ConversationResponse>>builder()
                .result(conversationService.getMyConversations())
                .build();
    }

    @GetMapping("/conversations/{id}")
    public ApiResponse<ConversationDetailResponse> getConversation(@PathVariable Long id) {
        return ApiResponse.<ConversationDetailResponse>builder()
                .result(conversationService.getConversation(id)).build();
    }

    @DeleteMapping("/conversations/{id}")
    public ApiResponse<String> deleteConversation(@PathVariable Long id) {
        conversationService.deleteConversation(id);
        return ApiResponse.<String>builder()
                .result("Conversation deleted successfully")
                .build();
    }
}
