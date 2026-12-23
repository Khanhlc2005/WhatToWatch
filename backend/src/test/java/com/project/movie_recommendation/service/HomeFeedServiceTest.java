package com.project.movie_recommendation.service;

import com.project.movie_recommendation.client.AiServiceClient;
import com.project.movie_recommendation.dto.ai.AiRecommendationContracts;
import com.project.movie_recommendation.dto.ai.AiSimilarResponse;
import com.project.movie_recommendation.dto.response.HomeFeedResponse;
import com.project.movie_recommendation.dto.response.MovieDetailResponse;
import com.project.movie_recommendation.dto.response.MovieSummaryResponse;
import com.project.movie_recommendation.entity.Movie;
import com.project.movie_recommendation.entity.User;
import com.project.movie_recommendation.mapper.MovieMapper;
import com.project.movie_recommendation.repository.MovieGenre;
import com.project.movie_recommendation.repository.MovieRepository;
import com.project.movie_recommendation.repository.RatedMovie;
import com.project.movie_recommendation.repository.RatingRepository;
import com.project.movie_recommendation.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HomeFeedServiceTest {
    final UserRepository users = mock(UserRepository.class);
    final RatingRepository ratings = mock(RatingRepository.class);
    final MovieRepository movies = mock(MovieRepository.class);
    final MovieMapper mapper = mock(MovieMapper.class);
    final MovieService movieService = mock(MovieService.class);
    final AiServiceClient ai = mock(AiServiceClient.class);
    final PreferenceSyncService sync = mock(PreferenceSyncService.class);
    final Clock clock = Clock.fixed(Instant.parse("2026-12-23T00:00:00Z"), ZoneOffset.UTC);
    final HomeFeedService service = new HomeFeedService(
            users, ratings, movies, mapper, movieService, ai, sync, clock);

    /** Catalogue ids with these properties; every movie has genre 1 and was released a month ago. */
    Set<Long> adult = Set.of();
    Set<Long> otherGenre = Set.of();
    Set<Long> old = Set.of();

    @BeforeEach
    void catalogue() {
        when(movies.findAllById(any())).thenAnswer(call -> {
            List<Movie> found = new ArrayList<>();
            for (Long id : call.<Iterable<Long>>getArgument(0)) {
                found.add(Movie.builder().id(id).adult(adult.contains(id))
                        .releaseDate(LocalDate.now(clock).minusMonths(old.contains(id) ? 19 : 1)).build());
            }
            return found;
        });
        when(movies.findGenreIds(any())).thenAnswer(call -> call.<Collection<Long>>getArgument(0).stream()
                .map(id -> new MovieGenre(id, otherGenre.contains(id) ? 2L : 1L)).toList());
        when(mapper.toMovieSummaryResponse(any())).thenAnswer(call -> summary(call.<Movie>getArgument(0).getId()));
        when(movieService.getMovieDetail(any())).thenAnswer(call ->
                MovieDetailResponse.builder().id(call.getArgument(0)).build());
        when(movieService.getTopRatedMovies()).thenReturn(summaries(901, 950));
        when(movieService.getNewestMovies()).thenReturn(summaries(801, 850));
        when(movieService.getGenreCandidates(List.of(28L, 12L))).thenReturn(summaries(601, 700));
        when(movieService.getGenreCandidates(List.of(35L))).thenReturn(summaries(701, 800));
        when(movieService.getGenreCandidates(List.of(878L, 14L))).thenReturn(summaries(501, 600));
    }

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    static MovieSummaryResponse summary(long id) {
        return MovieSummaryResponse.builder().id(id).build();
    }

    static List<MovieSummaryResponse> summaries(long from, long to) {
        return LongStream.rangeClosed(from, to).mapToObj(HomeFeedServiceTest::summary).toList();
    }

    static AiRecommendationContracts.RecommendationResponse hits(long from, long to) {
        return new AiRecommendationContracts.RecommendationResponse("ready", LongStream.rangeClosed(from, to)
                .mapToObj(id -> new AiRecommendationContracts.Hit(id, 0.9, null,
                        List.of(new AiRecommendationContracts.Reason("profile_similarity", 0.9))))
                .toList());
    }

    static AiSimilarResponse similar(long from, long to) {
        return new AiSimilarResponse(LongStream.rangeClosed(from, to).mapToObj(AiSimilarResponse.Hit::new).toList());
    }

    static RatedMovie rated(long id, double value) {
        return new RatedMovie(id, "Film " + id, false, value);
    }

    void signIn(RatedMovie... rows) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("user@example.com", null, List.of()));
        when(users.findByEmail("user@example.com"))
                .thenReturn(Optional.of(User.builder().id(7L).email("user@example.com").build()));
        when(ratings.findRatedMoviesByUserId(7L)).thenReturn(List.of(rows));
    }

    static List<String> rowIds(HomeFeedResponse feed) {
        return feed.rows().stream().map(HomeFeedResponse.Row::id).toList();
    }

    static List<Long> ids(HomeFeedResponse feed, String rowId) {
        return feed.rows().stream().filter(row -> row.id().equals(rowId)).findFirst().orElseThrow()
                .items().stream().map(item -> item.movie().getId()).toList();
    }

    static List<Long> range(long from, long to) {
        return LongStream.rangeClosed(from, to).boxed().toList();
    }

    @Test
    void guestGetsSharedRowsAndNoAiCall() {
        var feed = service.getHomeFeed(null, null);
        assertEquals("guest", feed.status());
        assertEquals(List.of("top_rated", "newest", "genre_action", "genre_comedy", "genre_scifi"), rowIds(feed));
        assertTrue(feed.hero().getId() >= 901 && feed.hero().getId() <= 910);
        verifyNoInteractions(ai);
    }

    @Test
    void oneFiveStarRatingIsEnoughForALikedRow() {
        signIn(rated(1, 5));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(100, 149));
        var feed = service.getHomeFeed(null, null);
        assertEquals("cold_start", feed.status());
        assertEquals("because_you_liked_1", rowIds(feed).get(0));
        assertEquals("Film 1", feed.rows().get(0).seed().title());
        assertEquals(range(100, 119), ids(feed, "because_you_liked_1"));
        verify(ai, never()).recommendMoviesForHome(any());
    }

    @Test
    void readyFeedHasTheHeroAndRowsInOrder() {
        signIn(rated(1, 5), rated(2, 4), rated(3, 3.5), rated(4, 4), rated(5, 5));
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(100, 139), hits(200, 299));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(300, 349));
        when(ai.similarMoviesForHome(2L, 50)).thenReturn(similar(350, 399));
        when(ai.similarMoviesForHome(4L, 50)).thenReturn(similar(400, 449));
        old = Set.of(200L);

        var feed = service.getHomeFeed(null, null);

        assertEquals("ready", feed.status());
        assertEquals(100L, feed.hero().getId());
        assertEquals(List.of("for_you", "because_you_liked_1", "because_you_liked_2", "because_you_liked_4",
                "new_for_you", "top_rated", "newest", "genre_action", "genre_comedy", "genre_scifi"), rowIds(feed));
        assertEquals(range(101, 120), ids(feed, "for_you"));
        assertEquals(range(201, 220), ids(feed, "new_for_you"));
        assertFalse(feed.rows().get(0).items().get(0).reasons().isEmpty());
        assertTrue(feed.rows().get(1).items().get(0).reasons().isEmpty());
        var requests = ArgumentCaptor.forClass(AiRecommendationContracts.RecommendationRequest.class);
        verify(ai, times(2)).recommendMoviesForHome(requests.capture());
        assertNull(requests.getAllValues().get(0).filters());
        assertEquals(2025, requests.getAllValues().get(1).filters().yearMin());
        assertEquals(2026, requests.getAllValues().get(1).filters().yearMax());
    }

    @Test
    void preparingWhenTheProfileIsMissing() {
        signIn(rated(1, 5), rated(2, 2), rated(3, 2));
        when(ai.recommendMoviesForHome(any())).thenReturn(
                new AiRecommendationContracts.RecommendationResponse("cold_start", List.of()));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(100, 149));
        var feed = service.getHomeFeed(null, null);
        assertEquals("preparing", feed.status());
        assertEquals("because_you_liked_1", rowIds(feed).get(0));
        verify(sync).enqueue(7L);
        verify(ai, times(1)).recommendMoviesForHome(any());
    }

    @Test
    void aFailedFirstCallIsTheOnlyAiCall() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 5));
        var feed = service.getHomeFeed(null, null);
        assertEquals("unavailable", feed.status());
        assertEquals(List.of("top_rated", "newest", "genre_action", "genre_comedy", "genre_scifi"), rowIds(feed));
        verify(ai, times(1)).recommendMoviesForHome(any());
        verify(ai, never()).similarMoviesForHome(any(), anyInt());
    }

    @Test
    void aMovieAppearsOnceExceptInTheTopTen() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 1));
        // For you overlaps the Top 10, the liked rows overlap For you, the shared rows overlap both.
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(901, 940), hits(901, 1000));
        when(ai.similarMoviesForHome(anyLong(), anyInt())).thenReturn(similar(901, 950));
        when(movieService.getNewestMovies()).thenReturn(summaries(901, 1100));

        var feed = service.getHomeFeed(null, null);

        assertEquals(range(901, 910), ids(feed, "top_rated"));
        List<Long> elsewhere = new ArrayList<>(List.of(feed.hero().getId()));
        feed.rows().stream().filter(row -> !row.id().equals("top_rated"))
                .forEach(row -> elsewhere.addAll(row.items().stream().map(item -> item.movie().getId()).toList()));
        assertEquals(elsewhere.size(), elsewhere.stream().distinct().count());
        assertTrue(ids(feed, "newest").stream().noneMatch(id -> id <= 910));
    }

    @Test
    void shortPersonalRowsAreDroppedAndTheirMoviesStayAvailable() {
        signIn(rated(1, 5), rated(2, 1), rated(3, 1));
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(801, 805), hits(2000, 2003));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(3000, 3003));

        var feed = service.getHomeFeed(null, null);

        // Five hits, one is the hero: four are left, so the row is dropped and newest keeps them.
        assertEquals(801L, feed.hero().getId());
        assertEquals("top_rated", rowIds(feed).get(0));
        assertTrue(ids(feed, "newest").containsAll(range(802, 805)));
    }

    @Test
    void ratedAdultAndUnrelatedMoviesAreLeftOut() {
        signIn(rated(100, 5), rated(101, 2), rated(901, 3));
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(100, 130), hits(100, 130));
        when(ai.similarMoviesForHome(100L, 50)).thenReturn(similar(101, 180));
        adult = Set.of(102L, 140L);
        otherGenre = Set.of(141L);

        var feed = service.getHomeFeed(null, null);

        assertEquals(103L, feed.hero().getId());
        List<Long> liked = ids(feed, "because_you_liked_100");
        assertTrue(liked.stream().noneMatch(Set.of(101L, 102L, 140L, 141L)::contains));
        assertTrue(ids(feed, "for_you").stream().noneMatch(Set.of(100L, 101L, 102L)::contains));
    }

    @Test
    void fallbackHeroSkipsRatedMoviesAndKeepsTheRequestedOne() {
        signIn(rated(901, 2));
        assertEquals(905L, service.getHomeFeed(null, 905L).hero().getId());
        for (int attempt = 0; attempt < 50; attempt++) {
            long hero = service.getHomeFeed(902L, 901L).hero().getId();
            assertTrue(hero != 901 && hero != 902);
        }
    }
}
