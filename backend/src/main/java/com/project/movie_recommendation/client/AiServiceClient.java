package com.project.movie_recommendation.client;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.movie_recommendation.dto.ai.AiChatRequest;
import com.project.movie_recommendation.dto.ai.AiChatHistoryMessage;
import com.project.movie_recommendation.dto.ai.AiChatResponse;
import com.project.movie_recommendation.dto.ai.AiMovieSearchRequest;
import com.project.movie_recommendation.dto.ai.AiMovieSearchResponse;
import com.project.movie_recommendation.dto.ai.AiRecommendationContracts;
import com.project.movie_recommendation.dto.ai.AiSimilarResponse;
import com.project.movie_recommendation.exception.AiServiceUnavailableException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.util.List;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.function.Consumer;

@Slf4j
@Component
public class AiServiceClient {

    private static final ObjectMapper EVENTS = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    private final RestClient searchClient;
    private final RestClient chatClient;
    // Home feed calls use stored vectors only, so they get a much shorter timeout than search.
    private final RestClient homeClient;

    AiServiceClient(RestClient searchClient, RestClient chatClient, RestClient homeClient) {
        this.searchClient = searchClient;
        this.chatClient = chatClient;
        this.homeClient = homeClient;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public AiServiceClient(
            @Value("${ai-service.url:http://localhost:8010}") String aiServiceUrl,
            @Value("${ai-service.search-timeout-seconds:35}") int searchTimeoutSeconds,
            @Value("${ai-service.chat-timeout-seconds:390}") int chatTimeoutSeconds,
            @Value("${ai-service.home-timeout-seconds:5}") int homeTimeoutSeconds) {
        this.searchClient = client(aiServiceUrl, searchTimeoutSeconds);
        this.chatClient = client(aiServiceUrl, chatTimeoutSeconds);
        this.homeClient = client(aiServiceUrl, homeTimeoutSeconds);
    }

    private static RestClient client(String aiServiceUrl, int readTimeoutSeconds) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(readTimeoutSeconds));
        return RestClient.builder()
                .baseUrl(aiServiceUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public AiChatResponse sendChatMessage(String message, List<AiChatHistoryMessage> history, String summary) {
        try {
            AiChatResponse response = chatClient.post()
                    .uri("/internal/chat")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(AiChatRequest.builder().message(message).history(history).summary(summary).build())
                    .retrieve()
                    .body(AiChatResponse.class);
            if (response == null || response.getStatus() == null
                    || !List.of("answered", "no_match", "insufficient_context").contains(response.getStatus())
                    || response.getReply() == null || response.getReply().isBlank()) {
                throw new AiServiceUnavailableException("The AI service returned an unusable chat response");
            }
            return response;
        } catch (AiServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to connect to AI Service: {}", e.getMessage());
            throw new AiServiceUnavailableException("The AI service is unavailable", e);
        }
    }

    /** Same answer as {@link #sendChatMessage}, reporting each progress stage while the AI works. */
    public AiChatResponse streamChatMessage(String message, List<AiChatHistoryMessage> history, String summary,
                                            Consumer<String> onStage) {
        try {
            return chatClient.post()
                    .uri("/internal/chat/stream")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(AiChatRequest.builder().message(message).history(history).summary(summary).build())
                    .exchange((request, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new AiServiceUnavailableException("The AI service returned " + response.getStatusCode());
                        }
                        return readChatEvents(response.getBody(), onStage);
                    });
        } catch (AiServiceUnavailableException e) {
            throw e;
        } catch (Exception e) {
            log.error("Failed to stream from AI Service: {}", e.getMessage());
            throw new AiServiceUnavailableException("The AI service is unavailable", e);
        }
    }

    private AiChatResponse readChatEvents(InputStream body, Consumer<String> onStage) throws IOException {
        BufferedReader lines = new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
        String event = "";
        for (String line = lines.readLine(); line != null; line = lines.readLine()) {
            if (line.startsWith("event: ")) {
                event = line.substring(7);
            } else if (line.startsWith("data: ")) {
                String data = line.substring(6);
                if (event.equals("stage")) {
                    onStage.accept(EVENTS.readTree(data).path("stage").asText());
                } else if (event.equals("result")) {
                    return EVENTS.readValue(data, AiChatResponse.class);
                } else {
                    throw new AiServiceUnavailableException("The AI service could not answer: " + data);
                }
            }
        }
        throw new AiServiceUnavailableException("The AI service closed the chat stream without an answer");
    }

    public AiMovieSearchResponse searchSimilarMovies(String query, int limit) {
        try {
            return searchClient.post()
                    .uri("/internal/qdrant/search")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(AiMovieSearchRequest.builder()
                            .query(query)
                            .mode("hybrid")
                            // Cross-encoder rerank over 50 docs on CPU dominated latency (same for short/long
                            // queries); hybrid dense+sparse RRF is enough for interactive search.
                            .rerank(false)
                            .limit(limit)
                            .build())
                    .retrieve()
                    .body(AiMovieSearchResponse.class);
        } catch (Exception e) {
            log.warn("Failed to call Qdrant vector search from AI Service: {}. Falling back to lexical search.", e.getMessage());
            return null;
        }
    }

    public AiSimilarResponse similarMovies(Long movieId, int limit) {
        return similar(searchClient, movieId, limit);
    }

    /** Null means the call failed; an empty hit list is a valid answer. */
    public AiSimilarResponse similarMoviesForHome(Long movieId, int limit) {
        return similar(homeClient, movieId, limit);
    }

    private AiSimilarResponse similar(RestClient client, Long movieId, int limit) {
        try {
            return client.get()
                    .uri("/internal/qdrant/similar/{id}?limit={limit}", movieId, limit)
                    .retrieve()
                    .body(AiSimilarResponse.class);
        } catch (Exception e) {
            log.warn("Failed to fetch similar movies: {}", e.getMessage());
            return null;
        }
    }

    public AiRecommendationContracts.PreferenceResponse rebuildPreference(
            AiRecommendationContracts.PreferenceSnapshot snapshot) {
        try {
            return searchClient.put()
                    .uri("/internal/preferences/snapshot")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(snapshot)
                    .retrieve()
                    .body(AiRecommendationContracts.PreferenceResponse.class);
        } catch (Exception e) {
            log.warn("Failed to rebuild AI preference: {}", e.getMessage());
            return null;
        }
    }

    public AiRecommendationContracts.RecommendationResponse recommendMovies(
            AiRecommendationContracts.RecommendationRequest request) {
        return recommend(searchClient, request);
    }

    public AiRecommendationContracts.RecommendationResponse recommendMoviesForHome(
            AiRecommendationContracts.RecommendationRequest request) {
        return recommend(homeClient, request);
    }

    private AiRecommendationContracts.RecommendationResponse recommend(
            RestClient client, AiRecommendationContracts.RecommendationRequest request) {
        try {
            return client.post()
                    .uri("/internal/recommendations")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(request)
                    .retrieve()
                    .body(AiRecommendationContracts.RecommendationResponse.class);
        } catch (Exception e) {
            log.warn("Failed to fetch AI recommendations: {}", e.getMessage());
            return null;
        }
    }
}
