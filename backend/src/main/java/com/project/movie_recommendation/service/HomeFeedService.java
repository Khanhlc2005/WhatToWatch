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
import com.project.movie_recommendation.repository.GenreName;
import com.project.movie_recommendation.repository.GenreStat;
import com.project.movie_recommendation.repository.MovieGenre;
import com.project.movie_recommendation.repository.MovieRepository;
import com.project.movie_recommendation.repository.RatedMovie;
import com.project.movie_recommendation.repository.RatingRepository;
import com.project.movie_recommendation.repository.UserRepository;
import com.project.movie_recommendation.repository.WatchlistItemRepository;
import com.project.movie_recommendation.repository.WatchlistRepository;
import com.project.movie_recommendation.entity.Watchlist;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Builds the Browse page. Deliberately not transactional: each query releases its connection,
 * so none is held while the AI service works. Rows are built one at a time in priority order, so a row
 * that turns out too short is replaced by the next one and no AI call is made for rows that will not be shown.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HomeFeedService {
    static final int ROW_SIZE = 20;
    static final int TOP_SIZE = 10;
    static final int MIN_PERSONAL_ROW = 5;
    static final int MAX_PERSONAL_ROWS = 5;
    private static final int MIN_RATINGS = 3;
    private static final int MAX_EXCLUDED = 10000;
    private static final double LIKED = 4.0;
    // The AI profile gives this rating no weight, so it cannot help build one.
    private static final double NEUTRAL = 3.0;
    private static final int MAX_SEEDS = 3;
    // The same size as the /for-you page, so both list the movies in the same order.
    private static final int FOR_YOU_CANDIDATES = 100;
    private static final int FILTERED_CANDIDATES = 100;
    private static final int SIMILAR_CANDIDATES = 50;
    private static final int NEW_MONTHS = 18;
    private static final int FAVORITE_MIN_RATINGS = 2;
    private static final double FAVORITE_MIN_AVERAGE = 3.5;
    private static final double GEM_MIN_RATING = 7.0;
    private static final long GEM_MAX_VOTES = 25000;

    private record GenreRow(String id, List<Long> genreIds) {}

    private static final List<GenreRow> GENRE_ROWS = List.of(
            new GenreRow("genre_action", List.of(28L, 12L)),
            new GenreRow("genre_comedy", List.of(35L)),
            new GenreRow("genre_scifi", List.of(878L, 14L)));

    UserRepository userRepository;
    RatingRepository ratingRepository;
    MovieRepository movieRepository;
    WatchlistRepository watchlistRepository;
    WatchlistItemRepository watchlistItemRepository;
    MovieMapper movieMapper;
    MovieService movieService;
    AiServiceClient aiServiceClient;
    PreferenceSyncService preferenceSyncService;
    Clock clock;

    /** State of one request. */
    private static final class Page {
        Long userId;
        String status = "guest";
        boolean aiDown;
        List<RatedMovie> ratings = List.of();
        Set<Long> rated = Set.of();
        /** Watch later, not yet rated: shown in its own row and nowhere in the recommendations. */
        List<Long> saved = List.of();
        final Set<Long> shown = new HashSet<>();
        final List<HomeFeedResponse.Row> rows = new ArrayList<>();
        final Map<Long, Movie> movies = new HashMap<>();
        private GenreChoice genres;

        boolean ready() {
            return "ready".equals(status);
        }

        boolean wanted(Long id) {
            return !rated.contains(id) && !saved.contains(id);
        }
    }

    private record GenreChoice(GenreName favorite, GenreName unusual) {}

    public HomeFeedResponse getHomeFeed(Long previousHero, Long keepHero) {
        Page page = new Page();
        User user = currentUser();
        if (user != null) {
            page.userId = user.getId();
            page.status = "cold_start";
            page.ratings = ratingRepository.findRatedMoviesByUserId(page.userId);
            page.rated = page.ratings.stream().map(RatedMovie::movieId).collect(Collectors.toSet());
            page.saved = watchLater(page.userId).stream().filter(id -> !page.rated.contains(id)).toList();
        }
        long informative = page.ratings.stream().filter(rating -> rating.rating() != NEUTRAL).count();
        List<AiRecommendationContracts.Hit> picks = informative < MIN_RATINGS ? List.of() : firstPicks(page);
        load(page, picks.stream().map(AiRecommendationContracts.Hit::movieId).toList());
        List<HomeFeedResponse.Item> forYou = items(page, picks, movie -> page.wanted(movie.getId()));

        List<MovieSummaryResponse> topRated = movieService.getTopRatedMovies().stream().limit(TOP_SIZE).toList();
        Long heroId = forYou.isEmpty()
                ? fallbackHero(topRated, page, previousHero, keepHero)
                : forYou.get(0).movie().getId();
        if (heroId != null) page.shown.add(heroId);

        if (user != null) addPersonalRows(page, forYou);

        // Top 10 keeps the true ranking, so it is never de-duplicated.
        if (!topRated.isEmpty()) {
            page.rows.add(new HomeFeedResponse.Row("top_rated", "top_rated", null, null,
                    topRated.stream().map(HomeFeedService::item).toList()));
            topRated.forEach(movie -> page.shown.add(movie.getId()));
        }
        addSharedRow(page, "newest", "newest", null, movieService.getNewestMovies());
        for (GenreRow genreRow : GENRE_ROWS) {
            addSharedRow(page, genreRow.id(), "genre", new HomeFeedResponse.Genre(genreRow.genreIds(), null),
                    movieService.getGenreCandidates(genreRow.genreIds()));
        }

        MovieDetailResponse hero = heroId == null ? null : movieService.getMovieDetail(heroId);
        return new HomeFeedResponse(page.status, hero, page.rows, myRatings(page, heroId));
    }

    private User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        return userRepository.findByEmail(auth.getName()).orElse(null);
    }

    /** Read only: the list behind the Watch later button, found the way that button finds it but never created. */
    private List<Long> watchLater(Long userId) {
        List<Watchlist> lists = watchlistRepository.findAllByUserIdOrderByCreatedAtDesc(userId);
        Watchlist target = lists.stream()
                .filter(list -> WatchlistService.DEFAULT_WATCHLIST_NAME.equals(list.getName()))
                .findFirst()
                .orElse(lists.size() == 1 ? lists.get(0) : null);
        return target == null ? List.of() : watchlistItemRepository.findMovieIds(target.getId());
    }

    /** The recommendations call that also decides the status. */
    private List<AiRecommendationContracts.Hit> firstPicks(Page page) {
        var response = page.ratings.size() > MAX_EXCLUDED ? null : recommend(page, FOR_YOU_CANDIDATES, null);
        if (response == null) {
            page.status = "unavailable";
            page.aiDown = true;
            return List.of();
        }
        if ("cold_start".equals(response.status())) {
            // Enough ratings but no profile yet: queue it (again).
            preferenceSyncService.enqueue(page.userId);
            page.status = "preparing";
            return List.of();
        }
        page.status = "ready";
        return response.hits();
    }

    private AiRecommendationContracts.RecommendationResponse recommend(
            Page page, int limit, AiRecommendationContracts.Filters filters) {
        var response = aiServiceClient.recommendMoviesForHome(new AiRecommendationContracts.RecommendationRequest(
                page.userId, limit, "final", List.copyOf(page.rated), filters));
        return response == null || response.hits() == null ? null : response;
    }

    /** Priority order is also the order on the page; the first five that have enough movies are shown. */
    private void addPersonalRows(Page page, List<HomeFeedResponse.Item> forYou) {
        List<RatedMovie> seeds = page.ratings.stream()
                .filter(seed -> seed.rating() >= LIKED && !Boolean.TRUE.equals(seed.adult()))
                .limit(MAX_SEEDS)
                .toList();
        List<Runnable> discovery = List.of(
                () -> newForYou(page), () -> hiddenGems(page), () -> outsideUsual(page));
        int today = (int) Math.floorMod(LocalDate.now(clock).toEpochDay(), (long) discovery.size());

        List<Runnable> queue = new ArrayList<>();
        queue.add(() -> addRow(page, "for_you", "for_you", null, null, forYou, MIN_PERSONAL_ROW));
        queue.add(() -> watchLaterRow(page));
        if (seeds.size() > 0) queue.add(() -> becauseYouLiked(page, seeds.get(0)));
        queue.add(() -> favoriteGenre(page));
        queue.add(discovery.get(today));
        if (seeds.size() > 1) queue.add(() -> becauseYouLiked(page, seeds.get(1)));
        queue.add(discovery.get((today + 1) % discovery.size()));
        queue.add(discovery.get((today + 2) % discovery.size()));
        if (seeds.size() > 2) queue.add(() -> becauseYouLiked(page, seeds.get(2)));

        for (Runnable row : queue) {
            if (page.rows.size() >= MAX_PERSONAL_ROWS) return;
            row.run();
        }
    }

    // The user's own list, so even a single movie is worth showing.
    private void watchLaterRow(Page page) {
        load(page, page.saved);
        List<HomeFeedResponse.Item> items = page.saved.stream()
                .map(page.movies::get)
                .filter(Objects::nonNull)
                .map(movie -> item(movieMapper.toMovieSummaryResponse(movie)))
                .toList();
        addRow(page, "watch_later", "watch_later", null, null, items, 1);
    }

    private void becauseYouLiked(Page page, RatedMovie seed) {
        if (page.aiDown) return;
        AiSimilarResponse response = aiServiceClient.similarMoviesForHome(seed.movieId(), SIMILAR_CANDIDATES);
        if (response == null || response.hits() == null) {
            page.aiDown = true;
            return;
        }
        List<Long> ids = response.hits().stream()
                .map(AiSimilarResponse.Hit::movieId)
                .filter(id -> id != null && page.wanted(id))
                .distinct()
                .toList();
        load(page, ids);
        Set<Long> withSeed = new HashSet<>(ids);
        withSeed.add(seed.movieId());
        Map<Long, Set<Long>> genres = new HashMap<>();
        for (MovieGenre link : movieRepository.findGenreIds(withSeed)) {
            genres.computeIfAbsent(link.movieId(), id -> new HashSet<>()).add(link.genreId());
        }
        Set<Long> seedGenres = genres.getOrDefault(seed.movieId(), Set.of());
        List<HomeFeedResponse.Item> items = ids.stream()
                // A shared genre guards against neighbours that only share words in the title.
                .filter(id -> !Collections.disjoint(seedGenres, genres.getOrDefault(id, Set.of())))
                .map(page.movies::get)
                .filter(Objects::nonNull)
                .map(movie -> item(movieMapper.toMovieSummaryResponse(movie)))
                .toList();
        addRow(page, "because_you_liked_" + seed.movieId(), "because_you_liked",
                new HomeFeedResponse.Seed(seed.movieId(), seed.title()), null, items, MIN_PERSONAL_ROW);
    }

    private void favoriteGenre(Page page) {
        if (!page.ready()) return;
        GenreName favorite = genres(page).favorite();
        if (favorite == null) return;
        // The Qdrant payload holds the same TMDB genre names as the genres table.
        recommendationRow(page, "favorite_genre", genreOf(favorite),
                new AiRecommendationContracts.Filters(null, null, List.of(favorite.name()), null),
                movie -> true);
    }

    private void newForYou(Page page) {
        LocalDate today = LocalDate.now(clock);
        LocalDate since = today.minusMonths(NEW_MONTHS);
        recommendationRow(page, "new_for_you", null,
                new AiRecommendationContracts.Filters(since.getYear(), today.getYear()),
                movie -> movie.getReleaseDate() != null
                        && !movie.getReleaseDate().isBefore(since) && !movie.getReleaseDate().isAfter(today));
    }

    // The vote count is not in the Qdrant payload, so that half of the rule is applied here.
    private void hiddenGems(Page page) {
        recommendationRow(page, "hidden_gems", null,
                new AiRecommendationContracts.Filters(null, null, null, GEM_MIN_RATING),
                movie -> movie.getImdbRating() != null && movie.getImdbRating() >= GEM_MIN_RATING
                        && movie.getImdbVoteCount() != null && movie.getImdbVoteCount() < GEM_MAX_VOTES);
    }

    private void recommendationRow(Page page, String id, HomeFeedResponse.Genre genre,
                                   AiRecommendationContracts.Filters filters, Predicate<Movie> rule) {
        if (!page.ready() || page.aiDown) return;
        var response = recommend(page, FILTERED_CANDIDATES, filters);
        if (response == null) {
            page.aiDown = true;
            return;
        }
        load(page, response.hits().stream().map(AiRecommendationContracts.Hit::movieId).toList());
        addRow(page, id, id, null, genre,
                items(page, response.hits(), movie -> page.wanted(movie.getId()) && rule.test(movie)),
                MIN_PERSONAL_ROW);
    }

    /** A genre the user has rated least, ordered like the rest of the catalogue. Needs no AI. */
    private void outsideUsual(Page page) {
        if (page.ratings.size() < MIN_RATINGS) return;
        GenreName unusual = genres(page).unusual();
        if (unusual == null) return;
        List<HomeFeedResponse.Item> items = movieService.getGenreCandidates(List.of(unusual.id())).stream()
                .filter(movie -> page.wanted(movie.getId()))
                .map(HomeFeedService::item)
                .toList();
        addRow(page, "outside_usual", "outside_usual", null, genreOf(unusual), items, MIN_PERSONAL_ROW);
    }

    private GenreChoice genres(Page page) {
        if (page.genres != null) return page.genres;
        Map<Long, GenreName> all = movieRepository.findAllGenres().stream()
                .collect(Collectors.toMap(GenreName::id, Function.identity()));
        Map<Long, GenreStat> stats = ratingRepository.findGenreStats(page.userId).stream()
                .collect(Collectors.toMap(GenreStat::genreId, Function.identity()));

        GenreName favorite = stats.values().stream()
                .filter(stat -> stat.ratings() >= FAVORITE_MIN_RATINGS && stat.average() >= FAVORITE_MIN_AVERAGE
                        && all.containsKey(stat.genreId()))
                .min(Comparator.comparing(GenreStat::average).reversed()
                        .thenComparing(Comparator.comparingLong(GenreStat::ratings).reversed())
                        .thenComparing(GenreStat::latest,
                                Comparator.nullsFirst(Comparator.<LocalDateTime>naturalOrder()).reversed())
                        .thenComparing(GenreStat::genreId))
                .map(stat -> all.get(stat.genreId()))
                .orElse(null);

        List<GenreName> others = all.values().stream()
                .filter(genre -> !"TV Movie".equals(genre.name()) && !genre.equals(favorite))
                .sorted(Comparator.comparing(GenreName::id))
                .toList();
        long fewest = others.stream().mapToLong(genre -> ratingsOf(stats, genre)).min().orElse(0);
        List<GenreName> least = others.stream().filter(genre -> ratingsOf(stats, genre) == fewest).toList();
        // Prefer genres that have no fixed row further down the page.
        List<GenreName> fresh = least.stream()
                .filter(genre -> GENRE_ROWS.stream().noneMatch(row -> row.genreIds().contains(genre.id())))
                .toList();
        List<GenreName> choices = fresh.isEmpty() ? least : fresh;
        GenreName unusual = choices.isEmpty() ? null : choices.get(
                (int) Math.floorMod(LocalDate.now(clock).toEpochDay() + page.userId, (long) choices.size()));

        page.genres = new GenreChoice(favorite, unusual);
        return page.genres;
    }

    private static long ratingsOf(Map<Long, GenreStat> stats, GenreName genre) {
        GenreStat stat = stats.get(genre.id());
        return stat == null ? 0 : stat.ratings();
    }

    private static HomeFeedResponse.Genre genreOf(GenreName genre) {
        return new HomeFeedResponse.Genre(List.of(genre.id()), genre.name());
    }

    /** Fetches the movies not seen yet in this request; adult titles are never kept. */
    private void load(Page page, List<Long> ids) {
        List<Long> missing = ids.stream()
                .filter(id -> id != null && !page.movies.containsKey(id))
                .distinct()
                .toList();
        if (missing.isEmpty()) return;
        for (Movie movie : movieRepository.findAllById(missing)) {
            if (MovieService.isVisible(movie)) page.movies.put(movie.getId(), movie);
        }
    }

    /** Keeps the AI ranking, drops duplicates and movies that are unknown, hidden or not wanted. */
    private List<HomeFeedResponse.Item> items(Page page, List<AiRecommendationContracts.Hit> hits,
                                              Predicate<Movie> wanted) {
        Set<Long> seen = new HashSet<>();
        return hits.stream()
                .filter(hit -> hit.movieId() != null && page.movies.containsKey(hit.movieId())
                        && wanted.test(page.movies.get(hit.movieId())))
                .filter(hit -> seen.add(hit.movieId()))
                .map(hit -> new HomeFeedResponse.Item(
                        movieMapper.toMovieSummaryResponse(page.movies.get(hit.movieId())),
                        hit.reasons() == null ? List.of() : hit.reasons()))
                .toList();
    }

    /** Current choice for visitors without recommendations: a random unrated movie of the Top 10. */
    private static Long fallbackHero(List<MovieSummaryResponse> topRated, Page page,
                                     Long previousHero, Long keepHero) {
        List<Long> choices = new ArrayList<>(topRated.stream()
                .map(MovieSummaryResponse::getId)
                .filter(id -> !page.rated.contains(id))
                .toList());
        List<Long> unsaved = choices.stream().filter(id -> !page.saved.contains(id)).toList();
        if (!unsaved.isEmpty()) choices = new ArrayList<>(unsaved);
        if (keepHero != null && choices.contains(keepHero)) return keepHero;
        if (choices.size() > 1) choices.remove(previousHero);
        return choices.isEmpty() ? null : choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
    }

    /** A row too short to be useful is dropped, and its movies stay available to later rows. */
    private static void addRow(Page page, String id, String type, HomeFeedResponse.Seed seed,
                               HomeFeedResponse.Genre genre, List<HomeFeedResponse.Item> candidates, int minimum) {
        List<HomeFeedResponse.Item> items = candidates.stream()
                .filter(item -> !page.shown.contains(item.movie().getId()))
                .limit(ROW_SIZE)
                .toList();
        if (items.size() < minimum) return;
        items.forEach(item -> page.shown.add(item.movie().getId()));
        page.rows.add(new HomeFeedResponse.Row(id, type, seed, genre, items));
    }

    private static void addSharedRow(Page page, String id, String type, HomeFeedResponse.Genre genre,
                                     List<MovieSummaryResponse> candidates) {
        addRow(page, id, type, null, genre, candidates.stream().map(HomeFeedService::item).toList(), 1);
    }

    private static Map<Long, Double> myRatings(Page page, Long heroId) {
        Set<Long> onPage = new HashSet<>();
        if (heroId != null) onPage.add(heroId);
        page.rows.forEach(row -> row.items().forEach(item -> onPage.add(item.movie().getId())));
        return page.ratings.stream()
                .filter(rating -> onPage.contains(rating.movieId()))
                .collect(Collectors.toMap(RatedMovie::movieId, RatedMovie::rating, (first, second) -> first));
    }

    private static HomeFeedResponse.Item item(MovieSummaryResponse movie) {
        return new HomeFeedResponse.Item(movie, List.of());
    }
}
