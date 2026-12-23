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
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
 * so none is held while the AI service works. Order of work: database, AI, database, assembly.
 */
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class HomeFeedService {
    static final int ROW_SIZE = 20;
    static final int TOP_SIZE = 10;
    static final int MIN_PERSONAL_ROW = 5;
    private static final int MIN_RATINGS = 3;
    private static final int MAX_EXCLUDED = 10000;
    private static final double LIKED = 4.0;
    private static final int MAX_SEEDS = 3;
    private static final int FOR_YOU_CANDIDATES = 40;
    private static final int NEW_CANDIDATES = 100;
    private static final int SIMILAR_CANDIDATES = 50;
    private static final int NEW_MONTHS = 18;

    private record GenreRow(String id, List<Long> genreIds) {}

    private static final List<GenreRow> GENRE_ROWS = List.of(
            new GenreRow("genre_action", List.of(28L, 12L)),
            new GenreRow("genre_comedy", List.of(35L)),
            new GenreRow("genre_scifi", List.of(878L, 14L)));

    UserRepository userRepository;
    RatingRepository ratingRepository;
    MovieRepository movieRepository;
    MovieMapper movieMapper;
    MovieService movieService;
    AiServiceClient aiServiceClient;
    PreferenceSyncService preferenceSyncService;
    Clock clock;

    private record Personal(String status,
                            List<AiRecommendationContracts.Hit> forYou,
                            Map<RatedMovie, List<Long>> similar,
                            List<AiRecommendationContracts.Hit> fresh) {}

    public HomeFeedResponse getHomeFeed(Long previousHero, Long keepHero) {
        User user = currentUser();
        List<RatedMovie> ratings = user == null ? List.of() : ratingRepository.findRatedMoviesByUserId(user.getId());
        Set<Long> rated = ratings.stream().map(RatedMovie::movieId).collect(Collectors.toSet());
        Personal personal = user == null
                ? new Personal("guest", List.of(), Map.of(), List.of())
                : askAi(user.getId(), ratings, rated);
        return assemble(personal, rated, previousHero, keepHero);
    }

    private User currentUser() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) return null;
        return userRepository.findByEmail(auth.getName()).orElse(null);
    }

    /** The first failed call ends all AI work for this request, so a dead service costs one timeout. */
    private Personal askAi(Long userId, List<RatedMovie> ratings, Set<Long> rated) {
        String status = "cold_start";
        List<AiRecommendationContracts.Hit> forYou = List.of();
        Map<RatedMovie, List<Long>> similar = new LinkedHashMap<>();
        List<AiRecommendationContracts.Hit> fresh = List.of();
        List<Long> excluded = List.copyOf(rated);

        if (ratings.size() >= MIN_RATINGS) {
            var response = ratings.size() > MAX_EXCLUDED ? null : aiServiceClient.recommendMoviesForHome(
                    new AiRecommendationContracts.RecommendationRequest(
                            userId, FOR_YOU_CANDIDATES, "final", excluded));
            if (response == null || response.hits() == null) {
                return new Personal("unavailable", forYou, similar, fresh);
            }
            if ("cold_start".equals(response.status())) {
                // Enough ratings but no profile yet: queue it (again).
                preferenceSyncService.enqueue(userId);
                status = "preparing";
            } else {
                status = "ready";
                forYou = response.hits();
            }
        }

        List<RatedMovie> seeds = ratings.stream()
                .filter(seed -> seed.rating() >= LIKED && !Boolean.TRUE.equals(seed.adult()))
                .limit(MAX_SEEDS)
                .toList();
        for (RatedMovie seed : seeds) {
            AiSimilarResponse response = aiServiceClient.similarMoviesForHome(seed.movieId(), SIMILAR_CANDIDATES);
            if (response == null || response.hits() == null) {
                // With three ratings this is only reached after the recommendations call succeeded.
                return new Personal(status, forYou, similar, fresh);
            }
            similar.put(seed, response.hits().stream()
                    .map(AiSimilarResponse.Hit::movieId)
                    .filter(Objects::nonNull)
                    .toList());
        }

        if ("ready".equals(status)) {
            LocalDate today = LocalDate.now(clock);
            var response = aiServiceClient.recommendMoviesForHome(new AiRecommendationContracts.RecommendationRequest(
                    userId, NEW_CANDIDATES, "final", excluded,
                    new AiRecommendationContracts.Filters(
                            today.minusMonths(NEW_MONTHS).getYear(), today.getYear())));
            if (response != null && response.hits() != null) fresh = response.hits();
        }
        return new Personal(status, forYou, similar, fresh);
    }

    private HomeFeedResponse assemble(Personal personal, Set<Long> rated, Long previousHero, Long keepHero) {
        Set<Long> candidates = new LinkedHashSet<>();
        personal.forYou().forEach(hit -> candidates.add(hit.movieId()));
        personal.fresh().forEach(hit -> candidates.add(hit.movieId()));
        personal.similar().forEach((seed, ids) -> candidates.addAll(ids));
        candidates.remove(null);
        Map<Long, Movie> movies = candidates.isEmpty() ? Map.of()
                : movieRepository.findAllById(candidates).stream()
                .filter(MovieService::isVisible)
                .collect(Collectors.toMap(Movie::getId, Function.identity()));

        Set<Long> genreIdsNeeded = new HashSet<>();
        personal.similar().forEach((seed, ids) -> {
            genreIdsNeeded.add(seed.movieId());
            genreIdsNeeded.addAll(ids);
        });
        Map<Long, Set<Long>> genres = new HashMap<>();
        if (!genreIdsNeeded.isEmpty()) {
            for (MovieGenre link : movieRepository.findGenreIds(genreIdsNeeded)) {
                genres.computeIfAbsent(link.movieId(), id -> new HashSet<>()).add(link.genreId());
            }
        }

        List<MovieSummaryResponse> topRated = movieService.getTopRatedMovies().stream().limit(TOP_SIZE).toList();
        Set<Long> shown = new HashSet<>();

        List<HomeFeedResponse.Item> forYou = hydrate(personal.forYou(), movies,
                movie -> !rated.contains(movie.getId()));
        Long heroId = forYou.isEmpty()
                ? fallbackHero(topRated, rated, previousHero, keepHero)
                : forYou.get(0).movie().getId();
        if (heroId != null) shown.add(heroId);

        List<HomeFeedResponse.Row> rows = new ArrayList<>();
        addPersonalRow(rows, shown, "for_you", "for_you", null, forYou);

        personal.similar().forEach((seed, ids) -> {
            Set<Long> seedGenres = genres.getOrDefault(seed.movieId(), Set.of());
            List<HomeFeedResponse.Item> items = ids.stream()
                    .distinct()
                    .filter(id -> !rated.contains(id))
                    // A shared genre guards against neighbours that only share words in the title.
                    .filter(id -> !Collections.disjoint(seedGenres, genres.getOrDefault(id, Set.of())))
                    .map(movies::get)
                    .filter(Objects::nonNull)
                    .map(movie -> item(movieMapper.toMovieSummaryResponse(movie)))
                    .toList();
            addPersonalRow(rows, shown, "because_you_liked_" + seed.movieId(), "because_you_liked",
                    new HomeFeedResponse.Seed(seed.movieId(), seed.title()), items);
        });

        LocalDate today = LocalDate.now(clock);
        LocalDate since = today.minusMonths(NEW_MONTHS);
        addPersonalRow(rows, shown, "new_for_you", "new_for_you", null, hydrate(personal.fresh(), movies,
                movie -> !rated.contains(movie.getId()) && movie.getReleaseDate() != null
                        && !movie.getReleaseDate().isBefore(since) && !movie.getReleaseDate().isAfter(today)));

        // Top 10 keeps the true ranking, so it is never de-duplicated.
        if (!topRated.isEmpty()) {
            rows.add(new HomeFeedResponse.Row("top_rated", "top_rated", null,
                    topRated.stream().map(HomeFeedService::item).toList()));
            topRated.forEach(movie -> shown.add(movie.getId()));
        }

        addSharedRow(rows, shown, "newest", "newest", movieService.getNewestMovies());
        for (GenreRow genreRow : GENRE_ROWS) {
            addSharedRow(rows, shown, genreRow.id(), "genre", movieService.getGenreCandidates(genreRow.genreIds()));
        }

        MovieDetailResponse hero = heroId == null ? null : movieService.getMovieDetail(heroId);
        return new HomeFeedResponse(personal.status(), hero, rows);
    }

    /** Keeps the AI ranking, drops duplicates and movies that are unknown, hidden or not wanted. */
    private List<HomeFeedResponse.Item> hydrate(List<AiRecommendationContracts.Hit> hits, Map<Long, Movie> movies,
                                                Predicate<Movie> wanted) {
        Set<Long> seen = new HashSet<>();
        return hits.stream()
                .filter(hit -> hit.movieId() != null && movies.containsKey(hit.movieId()) && wanted.test(movies.get(hit.movieId())))
                .filter(hit -> seen.add(hit.movieId()))
                .map(hit -> new HomeFeedResponse.Item(
                        movieMapper.toMovieSummaryResponse(movies.get(hit.movieId())),
                        hit.reasons() == null ? List.of() : hit.reasons()))
                .toList();
    }

    /** Current choice for visitors without recommendations: a random unrated movie of the Top 10. */
    private static Long fallbackHero(List<MovieSummaryResponse> topRated, Set<Long> rated,
                                     Long previousHero, Long keepHero) {
        List<Long> choices = new ArrayList<>(topRated.stream()
                .map(MovieSummaryResponse::getId)
                .filter(id -> !rated.contains(id))
                .toList());
        if (keepHero != null && choices.contains(keepHero)) return keepHero;
        if (choices.size() > 1) choices.remove(previousHero);
        return choices.isEmpty() ? null : choices.get(ThreadLocalRandom.current().nextInt(choices.size()));
    }

    /** A row too short to be useful is dropped, and its movies stay available to later rows. */
    private static void addPersonalRow(List<HomeFeedResponse.Row> rows, Set<Long> shown, String id, String type,
                                       HomeFeedResponse.Seed seed, Collection<HomeFeedResponse.Item> candidates) {
        List<HomeFeedResponse.Item> items = candidates.stream()
                .filter(item -> !shown.contains(item.movie().getId()))
                .limit(ROW_SIZE)
                .toList();
        if (items.size() < MIN_PERSONAL_ROW) return;
        items.forEach(item -> shown.add(item.movie().getId()));
        rows.add(new HomeFeedResponse.Row(id, type, seed, items));
    }

    private static void addSharedRow(List<HomeFeedResponse.Row> rows, Set<Long> shown, String id, String type,
                                     List<MovieSummaryResponse> candidates) {
        List<HomeFeedResponse.Item> items = candidates.stream()
                .filter(movie -> !shown.contains(movie.getId()))
                .limit(ROW_SIZE)
                .map(HomeFeedService::item)
                .toList();
        if (items.isEmpty()) return;
        items.forEach(item -> shown.add(item.movie().getId()));
        rows.add(new HomeFeedResponse.Row(id, type, null, items));
    }

    private static HomeFeedResponse.Item item(MovieSummaryResponse movie) {
        return new HomeFeedResponse.Item(movie, List.of());
    }
}
