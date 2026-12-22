package com.project.movie_recommendation.dto.response;

import java.util.List;

/** @param source "vector" for content similarity, "language" for the same-language, same-era fallback. */
public record SimilarMoviesResponse(String source, List<MovieSummaryResponse> movies) {
}
