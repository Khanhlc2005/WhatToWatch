package com.project.movie_recommendation.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class PageResponse<T> {
    int currentPage;
    int pageSize;
    int totalPages;
    long totalElements;

    @Builder.Default
    List<T> data = Collections.emptyList();

    /** Set by movie search only: "hybrid", or "title" when the AI service could not answer. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    String searchMode;
}