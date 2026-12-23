package com.project.movie_recommendation.dto.response;

import com.project.movie_recommendation.dto.ai.AiRecommendationContracts;

import java.util.List;
import java.util.Map;

/**
 * @param status    guest, cold_start, preparing, ready or unavailable
 * @param hero      banner movie, never one the user has rated; null when there is nothing to feature
 * @param rows      in page order
 * @param myRatings the user's own stars for movies on this page
 */
public record HomeFeedResponse(String status, MovieDetailResponse hero, List<Row> rows, Map<Long, Double> myRatings) {
    public record Row(String id, String type, Seed seed, Genre genre, List<Item> items) {}

    /** The rated movie a "because you liked" row is based on. */
    public record Seed(Long id, String title) {}

    /** What a genre row is filtered by; the name is only set when the heading needs it. */
    public record Genre(List<Long> ids, String name) {}

    public record Item(MovieSummaryResponse movie, List<AiRecommendationContracts.Reason> reasons) {}
}
