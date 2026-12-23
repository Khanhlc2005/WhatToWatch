package com.project.movie_recommendation.client;

import com.project.movie_recommendation.dto.ai.AiRecommendationContracts;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class AiServiceClientTest {
    final RestClient.Builder builder = RestClient.builder().baseUrl("http://ai.invalid");
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    final RestClient rest = builder.build();
    final AiServiceClient ai = new AiServiceClient(rest, rest, rest);
    final AiRecommendationContracts.PreferenceSnapshot snapshot =
            new AiRecommendationContracts.PreferenceSnapshot(1L, List.of());
    final AiRecommendationContracts.RecommendationRequest request =
            new AiRecommendationContracts.RecommendationRequest(1L, 10, "final", List.of(42L));

    @Test
    void preferenceUnavailableReturnsNullForWorkerRetry() {
        server.expect(requestTo("http://ai.invalid/internal/preferences/snapshot"))
                .andExpect(method(HttpMethod.PUT)).andExpect(content().json("{\"user_id\":1,\"ratings\":[]}"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertNull(ai.rebuildPreference(snapshot));
        server.verify();
    }

    @Test
    void preferenceTimeoutReturnsNullForWorkerRetry() {
        server.expect(requestTo("http://ai.invalid/internal/preferences/snapshot"))
                .andRespond(req -> { throw new SocketTimeoutException("mock timeout"); });
        assertNull(ai.rebuildPreference(snapshot));
        server.verify();
    }

    @Test
    void parsesActualPreferenceResponseIncludingMetadata() {
        server.expect(requestTo("http://ai.invalid/internal/preferences/snapshot"))
                .andRespond(withSuccess("""
                        {"user_id":1,"status":"cold_start","reason":"insufficient_ratings",
                         "profile_version":"ratings-v1","last_updated":"2026-10-14T00:00:00Z",
                         "rating_count":0,"usable_rating_count":0,"skipped_movies":[]}
                        """, MediaType.APPLICATION_JSON));
        var result = ai.rebuildPreference(snapshot);
        assertNotNull(result);
        assertEquals("cold_start", result.status());
        server.verify();
    }

    @Test
    void recommendationTimeoutAndUnavailableReturnNull() {
        server.expect(requestTo("http://ai.invalid/internal/recommendations"))
                .andRespond(req -> { throw new SocketTimeoutException("mock timeout"); });
        server.expect(requestTo("http://ai.invalid/internal/recommendations"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertNull(ai.recommendMovies(request));
        assertNull(ai.recommendMovies(request));
        server.verify();
    }

    @Test
    void searchTimeoutPreservesLexicalFallbackSignal() {
        server.expect(requestTo("http://ai.invalid/internal/qdrant/search"))
                .andRespond(req -> { throw new SocketTimeoutException("mock timeout"); });
        assertNull(ai.searchSimilarMovies("space exploration", 10));
        server.verify();
    }

    @Test
    void unusedFiltersAreAbsentFromTheJsonNotNull() {
        server.expect(requestTo("http://ai.invalid/internal/recommendations"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("filters"))))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo("http://ai.invalid/internal/recommendations"))
                .andExpect(content().json("{\"filters\":{\"year_min\":2025}}"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("null"))))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        ai.recommendMoviesForHome(request);
        ai.recommendMoviesForHome(new AiRecommendationContracts.RecommendationRequest(1L, 10, "final", List.of(),
                new AiRecommendationContracts.Filters(2025, null)));
        server.verify();
    }

    @Test
    void chatStreamReportsStagesThenReturnsTheResult() {
        server.expect(requestTo("http://ai.invalid/internal/chat/stream")).andRespond(
                org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess("""
                        event: stage
                        data: {"stage": "searching"}

                        event: result
                        data: {"status": "answered", "answer": "Hi", "reply": "Hi", "movies": [], "tool_name": null}

                        """, org.springframework.http.MediaType.TEXT_EVENT_STREAM));
        java.util.List<String> stages = new java.util.ArrayList<>();
        assertEquals("Hi", ai.streamChatMessage("hello", java.util.List.of(), null, stages::add).getReply());
        assertEquals(java.util.List.of("searching"), stages);
        server.verify();
    }
}
