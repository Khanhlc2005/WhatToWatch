package com.project.movie_recommendation.repository;

import com.project.movie_recommendation.entity.Movie;
import com.project.movie_recommendation.entity.Rating;
import com.project.movie_recommendation.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.List;

@Repository
public interface RatingRepository extends JpaRepository<Rating, Long> {
    Optional<Rating> findByUserAndMovie(User user, Movie movie);

    Optional<Rating> findByUserAndMovieId(User user, Long movieId);

    Page<Rating> findByUserOrderByCreatedAtDesc(User user, Pageable pageable);

    List<Rating> findByUser(User user);

    void deleteByUserAndMovie(User user, Movie movie);

    @Query("select r.movie.id from Rating r where r.user.id = :userId")
    List<Long> findMovieIdsByUserId(@Param("userId") Long userId);

    @Query("select new com.project.movie_recommendation.repository.RatedMovie(r.movie.id, r.movie.title, r.movie.adult, r.rating) "
            + "from Rating r where r.user.id = :userId order by r.createdAt desc, r.id desc")
    List<RatedMovie> findRatedMoviesByUserId(@Param("userId") Long userId);

    @Query("select new com.project.movie_recommendation.repository.GenreStat(g.id, count(r), avg(r.rating), max(r.createdAt)) "
            + "from Rating r join r.movie m join m.genres g where r.user.id = :userId group by g.id")
    List<GenreStat> findGenreStats(@Param("userId") Long userId);

    @Query("select r.user.id from Rating r group by r.user.id having count(r) >= :minimum")
    List<Long> findUserIdsWithAtLeast(@Param("minimum") long minimum);
}
