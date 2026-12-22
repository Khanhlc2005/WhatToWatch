import logging
import re

from fastapi import APIRouter, HTTPException
from pydantic import ValidationError
from requests import RequestException

from app.llm_client import OllamaClient
from app.schemas.chat import ChatFilterRequest, ChatRequest, ChatResponse
from app.schemas.rag import RAGAnswer
from app.schemas.retrieval import MovieSearchRequest
from app.services.chat_filters import ExtractedChatFilters, extract_chat_filters
from app.services.chat_tools import (
    answer_with_comparison_tool,
    answer_with_detail_tool,
    is_comparison,
    is_detail,
)
from app.services.context_builder import (
    MAX_CONTEXT_MOVIES,
    MAX_RETRIEVAL_CANDIDATES,
    MovieCatalogUnavailable,
    build_context_for_movie_ids,
    build_movie_context,
)
from app.services.rag import (
    RAGFormatError,
    RAGGroundingError,
    RAGInputError,
    answer_question,
)
from app.services.retrieval import search_movies

logger = logging.getLogger(__name__)

router = APIRouter(
    prefix="/internal/chat",
    tags=["Chatbot"],
)


# "the first one", "phim thứ hai": a position in the list the assistant showed last.
# The word after the ordinal matters: "the first film by Nolan" is a new search, not a reference.
ORDINALS = {"first": 0, "1st": 0, "second": 1, "2nd": 1, "third": 2, "3rd": 2, "last": -1,
            "đầu tiên": 0, "thứ nhất": 0, "thứ 1": 0, "thứ hai": 1, "thứ 2": 1,
            "thứ ba": 2, "thứ 3": 2, "cuối cùng": -1}
ORDINAL_REFERENCE = re.compile(
    r"\bthe (first|1st|second|2nd|third|3rd|last) (?:one\b|(?:movie|film)\b(?!\s+(?:by|of|from|in|about)\b))"
    r"|(?:phim|cái) (đầu tiên|thứ nhất|thứ 1|thứ hai|thứ 2|thứ ba|thứ 3|cuối cùng)(?!\s+(?:của|về|do)\b)"
)


def _referenced_movie_id(request: ChatRequest) -> int | None:
    match = ORDINAL_REFERENCE.search(request.message.casefold())
    if match is None:
        return None
    position = ORDINALS[match[1] or match[2]]
    for turn in reversed(request.history):
        if turn.role == "assistant" and turn.movie_ids:
            return turn.movie_ids[position] if position < len(turn.movie_ids) else None
    return None


def _follow_up_movie_ids(request: ChatRequest) -> list[int]:
    question = request.message.casefold()
    references = ("phim đó", "phim này", "bộ phim đó", "bộ phim này", "phim ấy", "the movie", "that film", "this film")
    if not any(reference in question for reference in references):
        return []
    for turn in reversed(request.history):
        if turn.role == "assistant" and turn.movie_ids:
            return turn.movie_ids[:MAX_CONTEXT_MOVIES]
    return []


def _validated_filters(message: str, filters) -> ExtractedChatFilters:
    try:
        return extract_chat_filters(message, filters)
    except ValidationError as exc:
        raise HTTPException(status_code=422, detail="Invalid filters in the question") from exc


@router.post("/filters", response_model=ExtractedChatFilters)
def chat_filters(request: ChatFilterRequest) -> ExtractedChatFilters:
    """Inspect validated natural-language filters without calling retrieval or Ollama."""
    return _validated_filters(request.message, request.filters)


@router.post("", response_model=ChatResponse)
def chat(request: ChatRequest) -> ChatResponse:
    """Retrieve real movies, hydrate them from MySQL, then generate a grounded answer."""
    extracted = _validated_filters(request.message, request.filters)
    comparison = is_comparison(request.message)
    context = request.movie_context if request.movie_context is not None else []
    referenced_id = None if comparison else _referenced_movie_id(request)
    search = None
    if request.movie_context is None and referenced_id is not None:
        # The question is about one movie already shown: new search results would only distract the model.
        try:
            context = build_context_for_movie_ids([referenced_id])
        except MovieCatalogUnavailable as exc:
            logger.exception("Chat catalog lookup failed")
            raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc
    elif request.movie_context is None and not comparison:
        prior_ids = _follow_up_movie_ids(request)
        try:
            search = search_movies(MovieSearchRequest(
                query=request.message, mode="hybrid",
                rerank=True, candidate_k=20,
                limit=MAX_RETRIEVAL_CANDIDATES, filters=extracted.retrieval,
            ))
        except Exception as exc:
            logger.exception("Chat retrieval failed")
            raise HTTPException(status_code=503, detail="Movie retrieval is unavailable") from exc
        try:
            context = build_movie_context(search, director=extracted.director, actor=extracted.actor)
            if prior_ids:
                prior_context = build_context_for_movie_ids(prior_ids)
                retrieved_by_id = {movie.movie_id: movie for movie in context}
                prior_context = [
                    movie.model_copy(update={"genres": retrieved_by_id[movie.movie_id].genres})
                    if movie.movie_id in retrieved_by_id else movie
                    for movie in prior_context
                ]
                seen = {movie.movie_id for movie in prior_context}
                context = (prior_context + [movie for movie in context if movie.movie_id not in seen])[:MAX_CONTEXT_MOVIES]
        except MovieCatalogUnavailable as exc:
            logger.exception("Chat catalog lookup failed")
            raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc

    try:
        tool_name = None
        if comparison:
            result = answer_with_comparison_tool(request.message, context, request.history)
            tool_name = "compare_movies"
        elif request.movie_context is None and not context and (search is None or not search.hits):
            result = RAGAnswer(
                status="no_match", answer="No matching movies were found in the available data.", movies=[],
            )
        elif is_detail(request.message):
            result = answer_with_detail_tool(request.message, context, request.history)
            tool_name = "movie_detail"
        else:
            result = answer_question(
                request.message,
                context,
                lambda prompt, system: OllamaClient().generate(
                    prompt,
                    system_prompt=system,
                    response_format=RAGAnswer.model_json_schema(),
                ),
                history=request.history,
                summary=request.summary,
            )
    except MovieCatalogUnavailable as exc:
        raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc
    except RAGInputError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    except (RAGFormatError, RAGGroundingError) as exc:
        raise HTTPException(status_code=502, detail=str(exc)) from exc
    except RequestException as exc:
        raise HTTPException(status_code=503, detail="Ollama is unavailable") from exc

    details = "\n".join(f"- {movie.title}: {movie.reason}" for movie in result.movies)
    reply = result.answer + ("\n" + details if details else "")
    return ChatResponse(**result.model_dump(), reply=reply,
                        applied_filters=extracted, tool_name=tool_name)
