package com.project.movie_recommendation.repository;

import java.time.LocalDateTime;

/** How one user has rated the movies of one genre; latest is when they last rated a new one. */
public record GenreStat(Long genreId, long ratings, Double average, LocalDateTime latest) {}
