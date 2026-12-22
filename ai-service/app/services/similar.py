"""Movies closest to one movie, using the dense vector already stored for it."""

from qdrant_client import models

from app.core.config import settings
from app.core.qdrant import get_qdrant_client
from app.schemas.retrieval import MovieFilters, SimilarHit, SimilarResponse
from app.services.filters import build_payload_filter


def similar_movies(movie_id: int, limit: int) -> SimilarResponse:
    client = get_qdrant_client()
    this_movie = models.FieldCondition(key="movie_id", match=models.MatchValue(value=movie_id))
    points, _ = client.scroll(
        collection_name=settings.qdrant_collection,
        scroll_filter=models.Filter(must=[this_movie]),
        limit=1, with_vectors=["dense"], with_payload=False,
    )
    vector = points[0].vector.get("dense") if points and isinstance(points[0].vector, dict) else None
    if not vector:
        return SimilarResponse(movie_id=movie_id, hits=[])

    query_filter = build_payload_filter(MovieFilters())
    query_filter.must_not.append(this_movie)
    result = client.query_points(
        collection_name=settings.qdrant_collection, query=vector, using="dense",
        query_filter=query_filter, limit=limit, with_payload=["movie_id"], with_vectors=False,
    )
    hits = []
    seen = {movie_id}
    for point in result.points:
        other = (point.payload or {}).get("movie_id")
        if type(other) is int and other > 0 and other not in seen:
            seen.add(other)
            hits.append(SimilarHit(movie_id=other, score=point.score))
    return SimilarResponse(movie_id=movie_id, hits=hits)
