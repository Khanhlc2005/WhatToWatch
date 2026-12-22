package com.project.movie_recommendation.repository.specification;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Parameters of the default browse order, a vote-weighted rating:
 * {@code (v*R + m*C) / (v + m)} with R = displayed rating, v = IMDb votes, m = {@code minVotes}, C = {@code meanRating}.
 * Sorting by rating alone puts films with a handful of votes on top.
 */
@Component
public record MovieRanking(
        @Value("${app.ranking.min-votes:25000}") double minVotes,
        @Value("${app.ranking.mean-rating:6.25}") double meanRating) {
}
