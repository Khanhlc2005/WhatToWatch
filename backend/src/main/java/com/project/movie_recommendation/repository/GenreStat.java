package com.project.movie_recommendation.repository;

/** How one user has rated the movies of one genre. */
public record GenreStat(Long genreId, long ratings, Double average) {}
