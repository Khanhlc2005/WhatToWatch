package com.project.movie_recommendation.repository;

import com.project.movie_recommendation.entity.Movie;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

@Repository
public interface MovieRepository extends JpaRepository<Movie, Long>, JpaSpecificationExecutor<Movie> {
    @Query(value = "SELECT * FROM movies WHERE adult IS NOT TRUE AND imdb_rating IS NOT NULL AND imdb_vote_count >= 50000 ORDER BY imdb_rating DESC, imdb_vote_count DESC, id ASC LIMIT 50", nativeQuery = true)
    List<Movie> findTop50ByImdbRating();

    @Query(value = "SELECT * FROM movies WHERE adult IS NOT TRUE ORDER BY release_date DESC, id DESC LIMIT 50", nativeQuery = true)
    List<Movie> findTop50ByOrderByReleaseDateDesc();

    @Query(value = "SELECT * FROM movies WHERE adult IS NOT TRUE AND (LOWER(title) LIKE LOWER(CONCAT('%', :query, '%')) OR LOWER(original_title) LIKE LOWER(CONCAT('%', :query, '%'))) ORDER BY COALESCE(NULLIF(tmdb_vote_average, 0), imdb_rating, 0) DESC, id ASC",
            countQuery = "SELECT COUNT(*) FROM movies WHERE adult IS NOT TRUE AND (LOWER(title) LIKE LOWER(CONCAT('%', :query, '%')) OR LOWER(original_title) LIKE LOWER(CONCAT('%', :query, '%')))",
            nativeQuery = true)
    Page<Movie> searchByTitle(String query, Pageable pageable);

    @Query("SELECT m FROM Movie m WHERE (m.adult IS NULL OR m.adult = false) AND (LOWER(m.title) = LOWER(:title) OR LOWER(m.originalTitle) = LOWER(:title)) ORDER BY m.id ASC")
    List<Movie> findExactTitleMatches(@Param("title") String title, Pageable pageable);

    @Query(value = "SELECT * FROM movies WHERE id <> :id AND adult IS NOT TRUE AND original_language = :language AND release_date BETWEEN :fromDate AND :toDate ORDER BY COALESCE(NULLIF(tmdb_vote_average, 0), imdb_rating, 0) DESC, id ASC LIMIT 6", nativeQuery = true)
    List<Movie> findRelatedByLanguageAndDate(Long id, String language, LocalDate fromDate, LocalDate toDate);

    @Query("select new com.project.movie_recommendation.repository.MovieGenre(m.id, g.id) from Movie m join m.genres g where m.id in :ids")
    List<MovieGenre> findGenreIds(@Param("ids") Collection<Long> ids);

    @Query("select new com.project.movie_recommendation.repository.GenreName(g.id, g.name) from Genre g order by g.id")
    List<GenreName> findAllGenres();
}
