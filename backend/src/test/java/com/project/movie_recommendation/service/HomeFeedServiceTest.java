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
import com.project.movie_recommendation.entity.Watchlist;
import com.project.movie_recommendation.repository.GenreName;
import com.project.movie_recommendation.repository.GenreStat;
import com.project.movie_recommendation.repository.MovieGenre;
import com.project.movie_recommendation.repository.MovieRepository;
import com.project.movie_recommendation.repository.RatedMovie;
import com.project.movie_recommendation.repository.RatingRepository;
import com.project.movie_recommendation.repository.UserRepository;
import com.project.movie_recommendation.repository.WatchlistItemRepository;
import com.project.movie_recommendation.repository.WatchlistRepository;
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
    final WatchlistRepository lists = mock(WatchlistRepository.class);
    final WatchlistItemRepository listItems = mock(WatchlistItemRepository.class);
    // The discovery row of each day, by epoch day % 3.
    static final String OUTSIDE_DAY = "2026-12-23";
    static final String NEW_DAY = "2026-12-24";
    static final String GEMS_DAY = "2026-12-25";
    Clock clock;
    HomeFeedService service;

    void on(String day) {
        clock = Clock.fixed(Instant.parse(day + "T00:00:00Z"), ZoneOffset.UTC);
        service = new HomeFeedService(
                users, ratings, movies, lists, listItems, mapper, movieService, ai, sync, clock);
    }

    /** Catalogue ids with these properties; every movie has genre 1 and was released a month ago. */
    Set<Long> adult = Set.of();
    Set<Long> otherGenre = Set.of();
    Set<Long> old = Set.of();
    java.util.Map<Long, Long> votes = new java.util.HashMap<>();

    @BeforeEach
    void catalogue() {
        on(NEW_DAY);
        when(movies.findAllGenres()).thenReturn(List.of(new GenreName(28L, "Action"), new GenreName(35L, "Comedy"),
                new GenreName(99L, "Documentary"), new GenreName(10770L, "TV Movie")));
        when(movieService.getGenreCandidates(List.of(99L))).thenReturn(summaries(4001, 4100));
        when(movies.findAllById(any())).thenAnswer(call -> {
            List<Movie> found = new ArrayList<>();
            for (Long id : call.<Iterable<Long>>getArgument(0)) {
                found.add(Movie.builder().id(id).adult(adult.contains(id))
                        .imdbRating(8.0).imdbVoteCount(votes.containsKey(id) ? votes.get(id) : Long.valueOf(100))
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

    void save(Long... ids) {
        when(lists.findAllByUserIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(
                Watchlist.builder().id(3L).name("Default Watchlist").build()));
        when(listItems.findMovieIds(3L)).thenReturn(List.of(ids));
    }

    /** Action is the favourite: two ratings averaging 4.5; Comedy is below the threshold. */
    void likesAction() {
        when(ratings.findGenreStats(7L)).thenReturn(List.of(
                new GenreStat(28L, 2, 4.5, null), new GenreStat(35L, 3, 3.4, null)));
    }

    static boolean filteredByGenre(AiRecommendationContracts.RecommendationRequest request) {
        return request != null && request.filters() != null && request.filters().genres() != null;
    }

    /** Answers each recommendations call by what it asks for. */
    void recommendations() {
        when(ai.recommendMoviesForHome(any())).thenAnswer(call -> {
            AiRecommendationContracts.RecommendationRequest request = call.getArgument(0);
            var filters = request.filters();
            if (filters == null) return hits(100, 139);
            if (filters.genres() != null) return hits(200, 239);
            if (filters.yearMin() != null) return hits(300, 339);
            return hits(400, 439);
        });
    }

    static final List<String> SHARED = List.of("top_rated", "newest", "genre_action", "genre_comedy", "genre_scifi");

    static List<String> withShared(String... personal) {
        List<String> all = new ArrayList<>(List.of(personal));
        all.addAll(SHARED);
        return all;
    }

    @Test
    void guestGetsSharedRowsAndNoAiCall() {
        var feed = service.getHomeFeed(null, null);
        assertEquals("guest", feed.status());
        assertEquals(SHARED, rowIds(feed));
        assertTrue(feed.hero().getId() >= 901 && feed.hero().getId() <= 910);
        assertTrue(feed.myRatings().isEmpty());
        verifyNoInteractions(ai, lists);
    }

    @Test
    void oneFiveStarRatingIsEnoughForALikedRow() {
        signIn(rated(1, 5));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(100, 149));
        var feed = service.getHomeFeed(null, null);
        assertEquals("cold_start", feed.status());
        assertEquals(withShared("because_you_liked_1"), rowIds(feed));
        assertEquals("Film 1", feed.rows().get(0).seed().title());
        assertEquals(range(100, 119), ids(feed, "because_you_liked_1"));
        verify(ai, never()).recommendMoviesForHome(any());
    }

    @Test
    void readyFeedShowsFiveRowsByPriorityAndAsksForNoMore() {
        signIn(rated(1, 5), rated(2, 4), rated(3, 3.5), rated(4, 4));
        save(500L);
        likesAction();
        recommendations();
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(600, 649));

        var feed = service.getHomeFeed(null, null);

        assertEquals("ready", feed.status());
        assertEquals(100L, feed.hero().getId());
        assertEquals(withShared("for_you", "watch_later", "because_you_liked_1", "favorite_genre", "new_for_you"),
                rowIds(feed));
        assertEquals(range(101, 120), ids(feed, "for_you"));
        assertEquals(List.of(500L), ids(feed, "watch_later"));
        assertEquals(range(200, 219), ids(feed, "favorite_genre"));
        assertEquals("Action", feed.rows().get(3).genre().name());
        // The sixth and later candidates are never built.
        verify(ai, times(1)).similarMoviesForHome(anyLong(), anyInt());
        var requests = ArgumentCaptor.forClass(AiRecommendationContracts.RecommendationRequest.class);
        verify(ai, times(3)).recommendMoviesForHome(requests.capture());
        assertNull(requests.getAllValues().get(0).filters());
        assertEquals(100, requests.getAllValues().get(0).limit());
        assertEquals(List.of("Action"), requests.getAllValues().get(1).filters().genres());
        assertEquals(2025, requests.getAllValues().get(2).filters().yearMin());
        assertEquals(2026, requests.getAllValues().get(2).filters().yearMax());
    }

    @Test
    void theDiscoveryRowRotatesByDay() {
        signIn(rated(1, 2), rated(2, 2), rated(3, 2));
        recommendations();

        on(NEW_DAY);
        assertEquals(withShared("for_you", "new_for_you", "hidden_gems", "outside_usual"),
                rowIds(service.getHomeFeed(null, null)));
        on(GEMS_DAY);
        assertEquals(withShared("for_you", "hidden_gems", "outside_usual", "new_for_you"),
                rowIds(service.getHomeFeed(null, null)));
        on(OUTSIDE_DAY);
        assertEquals(withShared("for_you", "outside_usual", "new_for_you", "hidden_gems"),
                rowIds(service.getHomeFeed(null, null)));
    }

    @Test
    void aShortRowIsReplacedByTheNextInLine() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 5));
        recommendations();
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(600, 603));
        when(ai.similarMoviesForHome(2L, 50)).thenReturn(similar(700, 749));
        when(ai.similarMoviesForHome(3L, 50)).thenReturn(similar(750, 799));

        // No saved movie, a short first liked row and no favourite genre: the queue moves up.
        assertEquals(withShared("for_you", "new_for_you", "because_you_liked_2", "hidden_gems", "outside_usual"),
                rowIds(service.getHomeFeed(null, null)));
    }

    @Test
    void savedMoviesStayOutOfTheHeroAndRecommendations() {
        signIn(rated(1, 5), rated(2, 2), rated(3, 2));
        save(100L, 901L, 1L);
        recommendations();
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(100, 149));

        var feed = service.getHomeFeed(null, null);

        assertEquals(101L, feed.hero().getId());
        assertEquals(List.of(100L, 901L), ids(feed, "watch_later"));
        assertTrue(ids(feed, "for_you").stream().noneMatch(Set.of(100L, 901L)::contains));
        assertTrue(ids(feed, "because_you_liked_1").stream().noneMatch(Set.of(100L, 901L)::contains));
    }

    @Test
    void preparingShowsOnlyRowsThatNeedNoProfile() {
        signIn(rated(1, 5), rated(2, 2), rated(3, 2));
        save(500L);
        when(ai.recommendMoviesForHome(any())).thenReturn(
                new AiRecommendationContracts.RecommendationResponse("cold_start", List.of()));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(100, 149));
        var feed = service.getHomeFeed(null, null);
        assertEquals("preparing", feed.status());
        assertEquals(withShared("watch_later", "because_you_liked_1", "outside_usual"), rowIds(feed));
        verify(sync).enqueue(7L);
        verify(ai, times(1)).recommendMoviesForHome(any());
    }

    @Test
    void aFailedFirstCallIsTheOnlyAiCall() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 5));
        save(500L);
        var feed = service.getHomeFeed(null, null);
        assertEquals("unavailable", feed.status());
        assertEquals(withShared("watch_later", "outside_usual"), rowIds(feed));
        verify(ai, times(1)).recommendMoviesForHome(any());
        verify(ai, never()).similarMoviesForHome(any(), anyInt());
    }

    @Test
    void aLaterFailureStopsAiButKeepsReady() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 5));
        likesAction();
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(100, 139));

        var feed = service.getHomeFeed(null, null);

        assertEquals("ready", feed.status());
        assertEquals(withShared("for_you", "outside_usual"), rowIds(feed));
        verify(ai, times(1)).similarMoviesForHome(anyLong(), anyInt());
        verify(ai, times(1)).recommendMoviesForHome(any());
    }

    @Test
    void aGenreBelowTheAverageOrWithOneRatingIsNotAFavourite() {
        signIn(rated(1, 2), rated(2, 2), rated(3, 2));
        recommendations();
        when(ratings.findGenreStats(7L)).thenReturn(List.of(
                new GenreStat(28L, 1, 5.0, null), new GenreStat(35L, 2, 3.49, null)));
        assertFalse(rowIds(service.getHomeFeed(null, null)).contains("favorite_genre"));
        verify(ai, never()).recommendMoviesForHome(argThat(HomeFeedServiceTest::filteredByGenre));
    }

    @Test
    void outsideUsualPicksAnUnratedGenreWithoutAFixedRow() {
        signIn(rated(1, 2), rated(2, 2), rated(3, 2));
        var feed = service.getHomeFeed(null, null);
        var row = feed.rows().stream().filter(r -> r.id().equals("outside_usual")).findFirst().orElseThrow();
        assertEquals("Documentary", row.genre().name());
        assertEquals(range(4001, 4020), ids(feed, "outside_usual"));
    }

    @Test
    void hiddenGemsNeedFewerThan25000Votes() {
        on(GEMS_DAY);
        signIn(rated(1, 2), rated(2, 2), rated(3, 2));
        recommendations();
        votes.put(400L, 25000L);
        votes.put(401L, 24999L);
        votes.put(402L, null);

        var feed = service.getHomeFeed(null, null);

        assertEquals(List.of(401L, 403L), ids(feed, "hidden_gems").subList(0, 2));
        verify(ai).recommendMoviesForHome(argThat(request -> request != null && request.filters() != null
                && Double.valueOf(7.0).equals(request.filters().ratingMin())));
    }

    @Test
    void aMovieAppearsOnceExceptInTheTopTen() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 1));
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
    void shortRecommendationRowsAreDroppedAndTheirMoviesStayAvailable() {
        signIn(rated(1, 5), rated(2, 1), rated(3, 1));
        when(ai.recommendMoviesForHome(any())).thenReturn(hits(801, 805), hits(2000, 2003));
        when(ai.similarMoviesForHome(1L, 50)).thenReturn(similar(3000, 3003));

        var feed = service.getHomeFeed(null, null);

        // Five hits, one is the hero: four are left, so the row is dropped and newest keeps them.
        assertEquals(801L, feed.hero().getId());
        assertFalse(rowIds(feed).contains("for_you"));
        assertTrue(ids(feed, "newest").containsAll(range(802, 805)));
    }

    @Test
    void ratedAdultAndUnrelatedMoviesAreLeftOut() {
        signIn(rated(100, 5), rated(101, 2), rated(901, 1));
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
    void myRatingsCoverOnlyMoviesOnThePage() {
        signIn(rated(901, 2), rated(77, 5));
        assertEquals(java.util.Map.of(901L, 2.0), service.getHomeFeed(null, null).myRatings());
    }

    @Test
    void anotherUsersListIsNeverGuessedWhenSeveralListsExist() {
        signIn(rated(1, 2));
        when(lists.findAllByUserIdOrderByCreatedAtDesc(7L)).thenReturn(List.of(
                Watchlist.builder().id(4L).name("A").build(), Watchlist.builder().id(5L).name("B").build()));
        assertFalse(rowIds(service.getHomeFeed(null, null)).contains("watch_later"));
        verifyNoInteractions(listItems);
        verify(lists, never()).save(any());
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

    @Test
    void neutralRatingsDoNotCountTowardsAProfile() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 3), rated(4, 3));
        when(ai.similarMoviesForHome(anyLong(), anyInt())).thenReturn(similar(100, 149));

        var feed = service.getHomeFeed(null, null);

        // Not "preparing": no profile can ever be built from these, so nothing is queued or asked for.
        assertEquals("cold_start", feed.status());
        assertTrue(rowIds(feed).contains("because_you_liked_1"));
        assertTrue(rowIds(feed).contains("outside_usual"));
        verify(ai, never()).recommendMoviesForHome(any());
        verifyNoInteractions(sync);
    }

    @Test
    void equalFavouritesGoToTheMostRecentlyRatedGenre() {
        signIn(rated(1, 5), rated(2, 5), rated(3, 5));
        recommendations();
        when(ai.similarMoviesForHome(anyLong(), anyInt())).thenReturn(similar(600, 649));
        var older = java.time.LocalDateTime.of(2026, 1, 1, 0, 0);
        when(ratings.findGenreStats(7L)).thenReturn(List.of(
                new GenreStat(28L, 2, 5.0, older), new GenreStat(35L, 2, 5.0, older.plusDays(1))));

        var row = service.getHomeFeed(null, null).rows().stream()
                .filter(r -> r.id().equals("favorite_genre")).findFirst().orElseThrow();

        assertEquals("Comedy", row.genre().name());
    }
}
