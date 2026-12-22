package com.project.movie_recommendation.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiSimilarResponse(List<Hit> hits) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Hit(@JsonProperty("movie_id") Long movieId) {
    }
}
