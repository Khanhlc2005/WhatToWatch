package com.project.movie_recommendation.repository;

public record RatedMovie(Long movieId, String title, Boolean adult, Double rating) {}
