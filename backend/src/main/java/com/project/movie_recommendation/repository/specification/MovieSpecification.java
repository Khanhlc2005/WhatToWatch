package com.project.movie_recommendation.repository.specification;

import com.project.movie_recommendation.dto.request.MovieFilterRequest;
import com.project.movie_recommendation.entity.Genre;
import com.project.movie_recommendation.entity.Movie;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class MovieSpecification {

    /** @param ranking default order to apply, or null when the caller asked for its own sort. */
    public static Specification<Movie> filterMovies(MovieFilterRequest request, MovieRanking ranking) {
        return (root, query, criteriaBuilder) -> {
            List<Predicate> predicates = new ArrayList<>();

            predicates.add(criteriaBuilder.or(
                    criteriaBuilder.isNull(root.get("adult")),
                    criteriaBuilder.isFalse(root.get("adult"))));

            // A subquery rather than a join, so a movie in several selected genres is returned once.
            if (request.getGenreIds() != null && !request.getGenreIds().isEmpty()) {
                Subquery<Long> inGenres = query.subquery(Long.class);
                Root<Movie> movie = inGenres.from(Movie.class);
                Join<Movie, Genre> genre = movie.join("genres");
                inGenres.select(movie.get("id")).where(
                        criteriaBuilder.equal(movie.get("id"), root.get("id")),
                        genre.get("id").in(request.getGenreIds()));
                predicates.add(criteriaBuilder.exists(inGenres));
            }

            if (request.getYearFrom() != null) {
                LocalDate startOfYear = LocalDate.of(request.getYearFrom(), 1, 1);
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("releaseDate"), startOfYear));
            }
            if (request.getYearTo() != null) {
                LocalDate endOfYear = LocalDate.of(request.getYearTo(), 12, 31);
                predicates.add(criteriaBuilder.lessThanOrEqualTo(root.get("releaseDate"), endOfYear));
            }

            // Same score the cards show (MovieMapper): IMDb when positive, otherwise TMDB.
            Expression<Double> displayedRating = criteriaBuilder.<Double>selectCase()
                    .when(criteriaBuilder.greaterThan(root.<Double>get("imdbRating"), 0.0), root.<Double>get("imdbRating"))
                    .otherwise(root.<Double>get("tmdbVoteAverage"));
            if (request.getMinRating() != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(displayedRating, request.getMinRating()));
            }
            if (request.getMaxRating() != null) {
                predicates.add(criteriaBuilder.lessThanOrEqualTo(displayedRating, request.getMaxRating()));
            }

            if (request.getLanguage() != null && !request.getLanguage().isBlank()) {
                predicates.add(criteriaBuilder.equal(root.get("originalLanguage"), request.getLanguage()));
            }

            if (request.getMinRuntime() != null) {
                predicates.add(criteriaBuilder.greaterThanOrEqualTo(root.get("runtimeMinutes"), request.getMinRuntime()));
            }
            if (request.getMaxRuntime() != null) {
                predicates.add(criteriaBuilder.lessThanOrEqualTo(root.get("runtimeMinutes"), request.getMaxRuntime()));
            }

            boolean countQuery = query.getResultType() == Long.class || query.getResultType() == long.class;
            if (ranking != null && !countQuery) {
                Expression<Double> votes = criteriaBuilder.coalesce(
                        criteriaBuilder.toDouble(root.<Long>get("imdbVoteCount")), 0.0);
                Expression<Double> score = criteriaBuilder.<Double>coalesce(displayedRating, ranking.meanRating());
                Expression<Double> weighted = criteriaBuilder.sum(
                        criteriaBuilder.prod(votes, score), ranking.minVotes() * ranking.meanRating());
                query.orderBy(
                        criteriaBuilder.desc(criteriaBuilder.quot(weighted,
                                criteriaBuilder.sum(votes, ranking.minVotes()))),
                        criteriaBuilder.asc(root.get("id")));
            }

            return criteriaBuilder.and(predicates.toArray(new Predicate[0]));
        };
    }
}