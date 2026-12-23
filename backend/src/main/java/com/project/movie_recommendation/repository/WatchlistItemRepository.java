package com.project.movie_recommendation.repository;

import com.project.movie_recommendation.entity.WatchlistItem;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WatchlistItemRepository extends JpaRepository<WatchlistItem, Long> {
    boolean existsByWatchlistIdAndMovieId(Long watchlistId, Long movieId);

    Optional<WatchlistItem> findByWatchlistIdAndMovieId(Long watchlistId, Long movieId);

    void deleteByWatchlistIdAndMovieId(Long watchlistId, Long movieId);

    Page<WatchlistItem> findByWatchlistIdOrderByCreatedAtDesc(Long watchlistId, Pageable pageable);

    long countByWatchlistId(Long watchlistId);

    boolean existsByWatchlistUserIdAndMovieId(Long userId, Long movieId);

    @Query("select i.movie.id from WatchlistItem i where i.watchlist.id = :watchlistId order by i.createdAt desc, i.id desc")
    List<Long> findMovieIds(@Param("watchlistId") Long watchlistId);
}