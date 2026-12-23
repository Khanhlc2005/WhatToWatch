package com.project.movie_recommendation.dto.response;

import com.project.movie_recommendation.dto.ai.AiRecommendationContracts;

import java.util.List;

/**
 * @param status guest, cold_start, preparing, ready or unavailable
 * @param hero   banner movie, never one the user has rated; null when there is nothing to feature
 * @param rows   in page order
 */
public record HomeFeedResponse(String status, MovieDetailResponse hero, List<Row> rows) {
    public record Row(String id, String type, Seed seed, List<Item> items) {}

    /** The rated movie a "because you liked" row is based on. */
    public record Seed(Long id, String title) {}

    public record Item(MovieSummaryResponse movie, List<AiRecommendationContracts.Reason> reasons) {}
}
