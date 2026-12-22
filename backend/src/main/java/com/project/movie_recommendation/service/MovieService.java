package com.project.movie_recommendation.service;

import com.project.movie_recommendation.client.AiServiceClient;
import com.project.movie_recommendation.dto.ai.AiMovieSearchResponse;
import com.project.movie_recommendation.dto.ai.AiSimilarResponse;
import com.project.movie_recommendation.dto.request.MovieFilterRequest;
import com.project.movie_recommendation.dto.response.HomeFeedResponse;
import com.project.movie_recommendation.dto.response.MovieDetailResponse;
import com.project.movie_recommendation.dto.response.MovieSummaryResponse;
import com.project.movie_recommendation.dto.response.MovieTitleMatchResponse;
import com.project.movie_recommendation.dto.response.PageResponse;
import com.project.movie_recommendation.dto.response.RecommendationMovieResponse;
import com.project.movie_recommendation.dto.response.SimilarMoviesResponse;
import com.project.movie_recommendation.dto.response.TrailerResponse;
import com.project.movie_recommendation.entity.Genre;
import com.project.movie_recommendation.entity.Movie;
import com.project.movie_recommendation.exception.AppException;
import com.project.movie_recommendation.exception.ErrorCode;
import com.project.movie_recommendation.mapper.MovieMapper;
import com.project.movie_recommendation.repository.MovieRepository;
import com.project.movie_recommendation.repository.specification.MovieRanking;
import com.project.movie_recommendation.repository.specification.MovieSpecification;
import lombok.AccessLevel;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE, makeFinal = true)
public class MovieService {
    MovieRepository movieRepository;
    MovieMapper movieMapper;
    AiServiceClient aiServiceClient;
    MovieRanking movieRanking;

    private static final int HOME_FEED_GENRE_COUNT = 6;
    private static final int SIMILAR_COUNT = 12;

    @Transactional(readOnly = true)
    public HomeFeedResponse getHomeFeed(RecommendationMovieResponse recommendation, int rowLimit) {
        String recStatus = recommendation != null && recommendation.status() != null
                ? recommendation.status()
                : "guest";

        List<MovieSummaryResponse> recommendedForYou = recommendation != null && recommendation.hits() != null
                ? recommendation.hits().stream()
                .map(RecommendationMovieResponse.Hit::movie)
                .filter(Objects::nonNull)
                .limit(rowLimit)
                .toList()
                : List.of();

        List<MovieSummaryResponse> topRated = getTopRatedMovies().stream()
                .limit(rowLimit)
                .toList();

        List<MovieSummaryResponse> newest = getNewestMovies().stream()
                .limit(rowLimit)
                .toList();

        List<Genre> popularGenres = movieRepository.findPopularGenres(PageRequest.of(0, HOME_FEED_GENRE_COUNT));
        List<HomeFeedResponse.GenreRowResponse> genreRows = popularGenres.stream()
                .map(genre -> {
                    MovieFilterRequest byGenre = new MovieFilterRequest();
                    byGenre.setGenreIds(List.of(genre.getId()));
                    List<MovieSummaryResponse> movies = movieRepository
                            .findBy(MovieSpecification.filterMovies(byGenre, movieRanking),
                                    q -> q.limit(rowLimit).all())
                            .stream()
                            .map(movieMapper::toMovieSummaryResponse)
                            .toList();
                    return HomeFeedResponse.GenreRowResponse.builder()
                            .genreId(genre.getId())
                            .genreName(genre.getName())
                            .movies(movies)
                            .build();
                })
                .filter(row -> !row.getMovies().isEmpty())
                .toList();

        Long heroMovieId = !recommendedForYou.isEmpty() ? recommendedForYou.get(0).getId()
                : !topRated.isEmpty() ? topRated.get(0).getId()
                : !newest.isEmpty() ? newest.get(0).getId()
                : null;

        MovieDetailResponse heroMovie = heroMovieId != null
                ? movieRepository.findById(heroMovieId).filter(MovieService::isVisible)
                        .map(this::toDetailWithSimilar).orElse(null)
                : null;

        return HomeFeedResponse.builder()
                .heroMovie(heroMovie)
                .recommendationStatus(recStatus)
                .recommendedForYou(recommendedForYou)
                .topRated(topRated)
                .newest(newest)
                .genreRows(genreRows)
                .build();
    }

    @Transactional(readOnly = true)
    public MovieDetailResponse getMovieDetail(Long id) {
        return toDetailWithSimilar(findVisible(id));
    }

    private MovieDetailResponse toDetailWithSimilar(Movie movie) {
        MovieDetailResponse detail = movieMapper.toMovieDetailResponse(movie);
        if (movie.getReleaseDate() != null && movie.getOriginalLanguage() != null) {
            detail.setSimilarMovies(sameLanguageAndEra(movie));
        }
        return detail;
    }

    private List<MovieSummaryResponse> sameLanguageAndEra(Movie movie) {
        LocalDate date = movie.getReleaseDate();
        if (date == null || movie.getOriginalLanguage() == null) return List.of();
        return movieRepository.findRelatedByLanguageAndDate(
                        movie.getId(), movie.getOriginalLanguage(), date.minusYears(5), date.plusYears(5))
                .stream().map(movieMapper::toMovieSummaryResponse).toList();
    }

    /** Separate from the detail endpoint, which the chat service calls once per candidate movie. */
    public SimilarMoviesResponse getSimilarMovies(Long id) {
        Movie movie = findVisible(id);
        AiSimilarResponse response = aiServiceClient.similarMovies(id, SIMILAR_COUNT);
        List<Long> rankedIds = response == null || response.hits() == null ? List.of()
                : response.hits().stream()
                .map(AiSimilarResponse.Hit::movieId)
                .filter(other -> other != null && !other.equals(id))
                .distinct()
                .toList();
        Map<Long, Movie> found = movieRepository.findAllById(rankedIds).stream()
                .collect(Collectors.toMap(Movie::getId, other -> other));
        List<MovieSummaryResponse> similar = rankedIds.stream()
                .map(found::get)
                .filter(Objects::nonNull)
                .filter(MovieService::isVisible)
                .map(movieMapper::toMovieSummaryResponse)
                .toList();
        return similar.isEmpty()
                ? new SimilarMoviesResponse("language", sameLanguageAndEra(movie))
                : new SimilarMoviesResponse("vector", similar);
    }

    public TrailerResponse getMovieTrailer(Long id) {
        Movie movie = findVisible(id);

        if (movie.getTrailerKey() == null || movie.getTrailerKey().isBlank()) {
            throw new AppException(ErrorCode.TRAILER_NOT_FOUND);
        }

        return TrailerResponse.builder()
                .trailerKey(movie.getTrailerKey())
                .embedUrl("https://www.youtube.com/embed/" + movie.getTrailerKey())
                .build();
    }

    /** Adult titles stay in the catalogue but are never shown. */
    public static boolean isVisible(Movie movie) {
        return !Boolean.TRUE.equals(movie.getAdult());
    }

    private Movie findVisible(Long id) {
        return movieRepository.findById(id)
                .filter(MovieService::isVisible)
                .orElseThrow(() -> new AppException(ErrorCode.MOVIE_NOT_FOUND));
    }

    @Cacheable("topRatedMovies")
    public List<MovieSummaryResponse> getTopRatedMovies() {
        return movieRepository.findTop50ByImdbRating().stream()
                .map(movieMapper::toMovieSummaryResponse)
                .collect(Collectors.toList());
    }

    @Cacheable("newestMovies")
    public List<MovieSummaryResponse> getNewestMovies() {
        return movieRepository.findTop50ByOrderByReleaseDateDesc().stream()
                .map(movieMapper::toMovieSummaryResponse)
                .collect(Collectors.toList());
    }

    public PageResponse<MovieSummaryResponse> filterMovies(MovieFilterRequest request, Pageable pageable) {
        Specification<Movie> spec = MovieSpecification.filterMovies(
                request, pageable.getSort().isSorted() ? null : movieRanking);
        Page<Movie> movies = movieRepository.findAll(spec, pageable);

        List<MovieSummaryResponse> data = movies.getContent().stream()
                .map(movieMapper::toMovieSummaryResponse)
                .toList();

        return PageResponse.<MovieSummaryResponse>builder()
                .currentPage(pageable.getPageNumber() + 1)
                .pageSize(pageable.getPageSize())
                .totalPages(movies.getTotalPages())
                .totalElements(movies.getTotalElements())
                .data(data)
                .build();
    }

    public PageResponse<MovieSummaryResponse> searchMovies(String query, int page, int size) {
        String cleanQuery = query.trim();
        int fetchLimit = 50;
        int queryPage = page - 1;

        long t0 = System.nanoTime();
        AiMovieSearchResponse vectorResponse = aiServiceClient.searchSimilarMovies(cleanQuery, fetchLimit);
        long aiMs = (System.nanoTime() - t0) / 1_000_000;

        if (vectorResponse == null || vectorResponse.getHits() == null) {
            Page<Movie> fallbackPage = movieRepository.searchByTitle(cleanQuery, PageRequest.of(queryPage, size));
            return PageResponse.<MovieSummaryResponse>builder()
                    .currentPage(page)
                    .pageSize(size)
                    .totalPages(fallbackPage.getTotalPages())
                    .totalElements(fallbackPage.getTotalElements())
                    .data(fallbackPage.getContent().stream().map(movieMapper::toMovieSummaryResponse).toList())
                    .searchMode("title")
                    .build();
        }

        List<Long> rankedIds = vectorResponse.getHits().stream()
                .map(AiMovieSearchResponse.Hit::getMovieId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        Map<Long, Movie> movieMap = movieRepository.findAllById(rankedIds).stream()
                .collect(Collectors.toMap(Movie::getId, movie -> movie));

        long t1 = System.nanoTime();
        List<MovieSummaryResponse> hydrated = rankedIds.stream()
                .map(movieMap::get)
                .filter(Objects::nonNull)
                .filter(MovieService::isVisible)
                .map(movieMapper::toMovieSummaryResponse)
                .toList();

        log.info("search timing qlen={} ai_ms={} hydrate_ms={}", cleanQuery.length(), aiMs, (System.nanoTime() - t1) / 1_000_000);
        int totalElements = hydrated.size();
        int totalPages = (int) Math.ceil((double) totalElements / size);
        long fromIndex = (long) queryPage * size;

        List<MovieSummaryResponse> pagedData = fromIndex >= totalElements ? List.of()
                : hydrated.subList((int) fromIndex, (int) Math.min(fromIndex + size, totalElements));

        return PageResponse.<MovieSummaryResponse>builder()
                .currentPage(page)
                .pageSize(size)
                .totalPages(totalPages)
                .totalElements(totalElements)
                .data(pagedData)
                .searchMode("hybrid")
                .build();
    }

    @Transactional(readOnly = true)
    public List<MovieTitleMatchResponse> findExactTitleMatches(String title) {
        String requested = title.trim();
        return movieRepository.findExactTitleMatches(requested, PageRequest.of(0, 20)).stream()
                .filter(movie -> requested.equalsIgnoreCase(movie.getTitle())
                        || requested.equalsIgnoreCase(movie.getOriginalTitle()))
                .map(movie -> new MovieTitleMatchResponse(
                        movie.getId(), movie.getTitle(), movie.getOriginalTitle(),
                        movie.getReleaseDate() == null ? null : movie.getReleaseDate().getYear()))
                .toList();
    }
}
