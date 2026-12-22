package com.project.movie_recommendation.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.project.movie_recommendation.client.AiServiceClient;
import com.project.movie_recommendation.dto.ai.AiMovieSearchRequest;
import com.project.movie_recommendation.dto.ai.AiMovieSearchResponse;
import com.project.movie_recommendation.dto.ai.AiSimilarResponse;
import com.project.movie_recommendation.dto.response.MovieSummaryResponse;
import com.project.movie_recommendation.entity.Movie;
import com.project.movie_recommendation.mapper.MovieMapper;
import com.project.movie_recommendation.repository.MovieRepository;
import com.project.movie_recommendation.repository.specification.MovieRanking;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class MovieSearchIntegrationTest {
    private static final MovieRanking RANKING = new MovieRanking(25000, 6.25);

    @Test
    void pagesAreOneBasedAndDoNotOverlapOrSkipResults() {
        MovieRepository movies = mock(MovieRepository.class);
        MovieMapper mapper = mock(MovieMapper.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        var ids = java.util.stream.LongStream.rangeClosed(1, 25).boxed().toList();
        when(ai.searchSimilarMovies("space", 50)).thenReturn(AiMovieSearchResponse.builder()
                .hits(ids.stream().map(this::hit).toList()).build());
        when(movies.findAllById(any())).thenReturn(ids.stream()
                .map(id -> Movie.builder().id(id).title("Film " + id).build()).toList());
        when(mapper.toMovieSummaryResponse(any())).thenAnswer(invocation -> MovieSummaryResponse.builder()
                .id(((Movie) invocation.getArgument(0)).getId()).build());
        MovieService service = new MovieService(movies, mapper, ai, RANKING);

        var seen = new java.util.ArrayList<Long>();
        for (int page = 1; page <= 3; page++) {
            var result = service.searchMovies("space", page, 10);
            assertEquals(3, result.getTotalPages());
            assertEquals("hybrid", result.getSearchMode());
            result.getData().forEach(movie -> seen.add(movie.getId()));
        }
        assertEquals(ids, seen);
    }

    @Test
    void similarMoviesFollowVectorOrderAndFallBackWhenTheAiCannotAnswer() {
        MovieRepository movies = mock(MovieRepository.class);
        MovieMapper mapper = mock(MovieMapper.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        Movie source = Movie.builder().id(1L).originalLanguage("en")
                .releaseDate(java.time.LocalDate.of(2014, 11, 5)).build();
        when(movies.findById(1L)).thenReturn(java.util.Optional.of(source));
        when(movies.findAllById(any())).thenReturn(List.of(
                Movie.builder().id(2L).build(), Movie.builder().id(3L).build()));
        when(mapper.toMovieSummaryResponse(any())).thenAnswer(invocation -> MovieSummaryResponse.builder()
                .id(((Movie) invocation.getArgument(0)).getId()).build());
        when(ai.similarMovies(1L, 12)).thenReturn(new AiSimilarResponse(List.of(
                new AiSimilarResponse.Hit(3L), new AiSimilarResponse.Hit(1L), new AiSimilarResponse.Hit(2L))), (AiSimilarResponse) null);
        when(movies.findRelatedByLanguageAndDate(eq(1L), eq("en"), any(), any()))
                .thenReturn(List.of(Movie.builder().id(9L).build()));
        MovieService service = new MovieService(movies, mapper, ai, RANKING);

        var byVector = service.getSimilarMovies(1L);
        assertEquals("vector", byVector.source());
        assertEquals(List.of(3L, 2L), byVector.movies().stream().map(MovieSummaryResponse::getId).toList());

        when(movies.findAllById(any())).thenReturn(List.of());
        var fallback = service.getSimilarMovies(1L);
        assertEquals("language", fallback.source());
        assertEquals(List.of(9L), fallback.movies().stream().map(MovieSummaryResponse::getId).toList());
    }

    @Test
    void adultMoviesAreDroppedFromAiResults() {
        MovieRepository movies = mock(MovieRepository.class);
        MovieMapper mapper = mock(MovieMapper.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        when(ai.searchSimilarMovies("space", 50)).thenReturn(AiMovieSearchResponse.builder()
                .hits(List.of(hit(1L), hit(2L))).build());
        when(movies.findAllById(any())).thenReturn(List.of(
                Movie.builder().id(1L).adult(true).build(), Movie.builder().id(2L).adult(false).build()));
        when(mapper.toMovieSummaryResponse(any())).thenAnswer(invocation -> MovieSummaryResponse.builder()
                .id(((Movie) invocation.getArgument(0)).getId()).build());

        var page = new MovieService(movies, mapper, ai, RANKING).searchMovies("space", 1, 10);
        assertEquals(List.of(2L), page.getData().stream().map(MovieSummaryResponse::getId).toList());
    }

    @Test
    void serializesHybridRerankerContract() throws Exception {
        String body = new ObjectMapper().writeValueAsString(AiMovieSearchRequest.builder()
                .query("space").limit(10).candidateK(50).build());
        assertTrue(body.contains("\"mode\":\"hybrid\""));
        assertTrue(body.contains("\"rerank\":true"));
        assertTrue(body.contains("\"candidate_k\":50"));
    }

    @Test
    void preservesAiRankingAfterHydrationAndDropsMissingIdsBeforePagination() {
        MovieRepository movies = mock(MovieRepository.class);
        MovieMapper mapper = mock(MovieMapper.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        MovieService service = new MovieService(movies, mapper, ai, RANKING);
        when(ai.searchSimilarMovies("space", 50)).thenReturn(AiMovieSearchResponse.builder()
                .hits(List.of(hit(2L), hit(999L), hit(1L), hit(2L))).build());
        Movie first = Movie.builder().id(1L).title("First").build();
        Movie second = Movie.builder().id(2L).title("Second").build();
        when(movies.findAllById(any())).thenReturn(List.of(first, second));
        when(mapper.toMovieSummaryResponse(any())).thenAnswer(invocation -> {
            Movie movie = invocation.getArgument(0);
            return MovieSummaryResponse.builder().id(movie.getId()).title(movie.getTitle()).build();
        });

        var page = service.searchMovies("space", 1, 10);
        assertEquals(List.of(2L, 1L), page.getData().stream().map(MovieSummaryResponse::getId).toList());
        assertEquals(2, page.getTotalElements());
        verify(movies, never()).searchByTitle(any(), any());
    }

    @Test
    void emptyAiResultsStayEmpty() {
        MovieRepository movies = mock(MovieRepository.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        when(ai.searchSimilarMovies("no match", 50)).thenReturn(
                AiMovieSearchResponse.builder().hits(List.of()).build());

        var page = new MovieService(movies, mock(MovieMapper.class), ai, RANKING)
                .searchMovies("no match", 1, 10);
        assertEquals(List.of(), page.getData());
        verify(movies, never()).searchByTitle(any(), any());
    }

    @Test
    void unavailableAiFallsBackToLexicalSearch() {
        MovieRepository movies = mock(MovieRepository.class);
        MovieMapper mapper = mock(MovieMapper.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        Movie movie = Movie.builder().id(8L).title("Space Film").build();
        when(ai.searchSimilarMovies("space", 50)).thenReturn(null);
        when(movies.searchByTitle(eq("space"), any())).thenReturn(new PageImpl<>(List.of(movie)));
        when(mapper.toMovieSummaryResponse(movie)).thenReturn(
                MovieSummaryResponse.builder().id(8L).build());

        var page = new MovieService(movies, mapper, ai, RANKING).searchMovies("space", 1, 10);
        assertEquals(List.of(8L), page.getData().stream().map(MovieSummaryResponse::getId).toList());
        assertEquals("title", page.getSearchMode());
        verify(movies).searchByTitle(eq("space"), any());
    }

    @Test
    void exactTitleLookupUsesMysqlAndIncludesOriginalTitle() {
        MovieRepository movies = mock(MovieRepository.class);
        AiServiceClient ai = mock(AiServiceClient.class);
        Movie film = Movie.builder().id(42L).title("Spirited Away")
                .originalTitle("Sen to Chihiro no Kamikakushi")
                .releaseDate(java.time.LocalDate.of(2001, 7, 20)).build();
        when(movies.findExactTitleMatches(eq("Sen to Chihiro no Kamikakushi"), any()))
                .thenReturn(List.of(film));

        var matches = new MovieService(movies, mock(MovieMapper.class), ai, RANKING)
                .findExactTitleMatches(" Sen to Chihiro no Kamikakushi ");

        assertEquals(1, matches.size());
        assertEquals(42L, matches.get(0).id());
        assertEquals("Spirited Away", matches.get(0).title());
        assertEquals(2001, matches.get(0).releaseYear());
        verifyNoInteractions(ai);
    }

    private AiMovieSearchResponse.Hit hit(Long id) {
        return AiMovieSearchResponse.Hit.builder().movieId(id).build();
    }
}
