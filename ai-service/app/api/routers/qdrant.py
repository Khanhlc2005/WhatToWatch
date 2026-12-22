import logging

from fastapi import APIRouter, HTTPException, Path, Query

from app.core.qdrant import QdrantConnectionError, check_qdrant_connection
from app.schemas.retrieval import (
    MovieSearchRequest,
    MovieSearchResponse,
    QdrantHealthResponse,
    SampleRetrievalResponse,
    SimilarResponse,
)
from app.services.retrieval import fetch_sample_movies, search_movies
from app.services.similar import similar_movies

logger = logging.getLogger(__name__)

router = APIRouter(
    prefix="/internal/qdrant",
    tags=["Qdrant"],
)


@router.post("/search", response_model=MovieSearchResponse, response_model_exclude_unset=True)
def qdrant_search(request: MovieSearchRequest) -> MovieSearchResponse:
    try:
        return search_movies(request)
    except Exception as exc:
        logger.exception("Movie retrieval failed")
        raise HTTPException(status_code=503, detail="Movie retrieval is unavailable") from exc


@router.get("/similar/{movie_id}", response_model=SimilarResponse)
def qdrant_similar(movie_id: int = Path(ge=1), limit: int = Query(default=12, ge=1, le=50)) -> SimilarResponse:
    try:
        return similar_movies(movie_id, limit)
    except Exception as exc:
        logger.exception("Similar movie retrieval failed")
        raise HTTPException(status_code=503, detail="Movie retrieval is unavailable") from exc


@router.get("/health", response_model=QdrantHealthResponse)
def qdrant_health() -> QdrantHealthResponse:
    try:
        status = check_qdrant_connection()
    except QdrantConnectionError as exc:
        raise HTTPException(status_code=503, detail=str(exc)) from exc

    return QdrantHealthResponse(**status)


@router.get("/sample", response_model=SampleRetrievalResponse)
def qdrant_sample(limit: int = 5) -> SampleRetrievalResponse:
    try:
        return fetch_sample_movies(limit=limit)
    except Exception as exc:
        raise HTTPException(
            status_code=503,
            detail=f"Không truy xuất được dữ liệu mẫu từ Qdrant: {exc}",
        ) from exc
