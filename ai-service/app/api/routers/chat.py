import json
import logging
import queue
import re
import threading
from collections.abc import Callable

from fastapi import APIRouter, HTTPException
from fastapi.responses import StreamingResponse
from pydantic import ValidationError
from requests import RequestException

from app.llm_client import OllamaClient
from app.schemas.chat import ChatFilterRequest, ChatRequest, ChatResponse
from app.schemas.rag import AnswerMovie, RAGAnswer
from app.schemas.retrieval import MovieSearchRequest
from app.services.chat_filters import ExtractedChatFilters, extract_chat_filters
from app.services.chat_followup import (
    SearchPlan,
    answer_superlative,
    apply_relative,
    chitchat_reply,
    complete_clarification,
    plan_search,
    resolve_reference,
    shown_ids,
    superlative_ids,
)
from app.services.chat_tools import (
    answer_with_comparison_tool,
    answer_with_detail_tool,
    has_fact,
    is_comparison,
    is_detail,
)
from app.services.context_builder import (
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

# tool_name of a reply that is the assistant talking (greeting, "which one?"), not a failed lookup.
CONVERSATION = "conversation"

router = APIRouter(
    prefix="/internal/chat",
    tags=["Chatbot"],
)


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
    return _answer(request, lambda stage: None)


@router.post("/stream")
def chat_stream(request: ChatRequest) -> StreamingResponse:
    """The same answer as server-sent events: progress stages, then one result or error.

    The model's own tokens are not forwarded: its output is only usable after it has been validated.
    """
    events: queue.Queue = queue.Queue()

    def work() -> None:
        try:
            response = _answer(request, lambda stage: events.put(("stage", {"stage": stage})))
            events.put(("result", response.model_dump(mode="json")))
        except HTTPException as exc:
            events.put(("error", {"status": exc.status_code, "detail": exc.detail}))
        except Exception:
            logger.exception("Chat stream failed")
            events.put(("error", {"status": 500, "detail": "Chat failed"}))

    def body():
        threading.Thread(target=work, daemon=True).start()
        while True:
            name, data = events.get()
            yield f"event: {name}\ndata: {json.dumps(data)}\n\n"
            if name != "stage":
                return

    return StreamingResponse(body(), media_type="text/event-stream", headers={"Cache-Control": "no-cache"})


def _answer(request: ChatRequest, progress: Callable[[str], None]) -> ChatResponse:
    progress("understanding")
    extracted = _validated_filters(request.message, request.filters)
    # Callers that pass their own context get exactly that; conversation handling applies to real chats.
    live = request.movie_context is None
    if live and (small_talk := chitchat_reply(request.message)):
        return _response(small_talk, extracted, CONVERSATION)

    comparison = is_comparison(request.message)
    context = request.movie_context if request.movie_context is not None else []
    message = complete_clarification(request.message, request.history) if live else request.message
    question = message
    filters = None
    search = None
    reference = None
    try:
        if live and not comparison and (ids := superlative_ids(request.message, request.history)) is not None:
            if not ids:
                return _response(RAGAnswer(status="insufficient_context",
                                           answer="Which movies should I compare? Please give two titles.",
                                           movies=[]), extracted, CONVERSATION)
            return _response(answer_superlative(request.message, build_context_for_movie_ids(ids)),
                             extracted, "compare_movies")
        if live and not comparison:
            reference = resolve_reference(message, request.history, request.summary)
        if reference and reference.question:
            return _response(RAGAnswer(status="insufficient_context", answer=reference.question, movies=[]),
                             extracted, CONVERSATION)
        if reference:
            # The question is about one movie already shown: new search results would only distract the model.
            context = build_context_for_movie_ids(reference.movie_ids)
            if reference.from_start and context:
                movie = context[0]
                return _response(RAGAnswer(
                    status="answered", answer=f"The first movie we talked about was {movie.title}.",
                    movies=[AnswerMovie(movie_id=movie.movie_id, title=movie.title,
                                        reason="First movie shown in this conversation")],
                ), extracted)
    except MovieCatalogUnavailable as exc:
        logger.exception("Chat catalog lookup failed")
        raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc

    if live and not comparison and (reference is None or (reference.similar and context)):
        try:
            if reference:
                source = context[0]
                plan = SearchPlan(
                    query=f"{source.title}. {', '.join(source.genres)}. {source.overview or ''}"[:1000],
                    question=f"Recommend movies similar to {source.title}.",
                    filters=extracted, exclude_ids=set(reference.movie_ids),
                )
            else:
                plan = plan_search(request.message, request.history, request.filters)
            if plan.relative:
                apply_relative(plan, build_context_for_movie_ids(shown_ids(request.history)))
        except MovieCatalogUnavailable as exc:
            logger.exception("Chat catalog lookup failed")
            raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc
        except ValidationError as exc:
            raise HTTPException(status_code=422, detail="Invalid filters in the question") from exc
        extracted, question, filters = plan.filters, plan.question, plan.filters.retrieval
        try:
            progress("searching")
            # Ask for enough extra hits to still fill the list after the shown ones are removed.
            limit = min(100, MAX_RETRIEVAL_CANDIDATES + len(plan.exclude_ids))
            search = search_movies(MovieSearchRequest(
                query=plan.query, mode="hybrid",
                rerank=True, candidate_k=max(20, limit), limit=limit, filters=filters,
            ))
        except Exception as exc:
            logger.exception("Chat retrieval failed")
            raise HTTPException(status_code=503, detail="Movie retrieval is unavailable") from exc
        if plan.exclude_ids:
            search = search.model_copy(update={
                "hits": [hit for hit in search.hits if hit.movie_id not in plan.exclude_ids],
            })
        try:
            progress("reading")
            context = build_movie_context(search, director=extracted.director, actor=extracted.actor)
        except MovieCatalogUnavailable as exc:
            logger.exception("Chat catalog lookup failed")
            raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc

    try:
        tool_name = None
        if comparison:
            result = answer_with_comparison_tool(request.message, context, request.history)
            tool_name = "compare_movies"
        elif live and not context and (search is None or not search.hits):
            result = RAGAnswer(
                status="no_match", answer="No matching movies were found in the available data.", movies=[],
            )
        elif (reference is None or not reference.similar) and (
            is_detail(message) or (reference is not None and context and has_fact(message, context[0]))
        ):
            # A resolved reference is already the only movie in context; its facts need no model.
            result = answer_with_detail_tool(message, context, [] if reference else request.history)
            tool_name = "movie_detail"
        else:
            def generate(prompt: str, system: str) -> str:
                progress("writing")
                return OllamaClient().generate(
                    prompt, system_prompt=system, response_format=RAGAnswer.model_json_schema(),
                )

            result = answer_question(
                question,
                context,
                generate,
                history=request.history,
                summary=request.summary,
                filters=filters,
            )
    except MovieCatalogUnavailable as exc:
        raise HTTPException(status_code=503, detail="Movie catalog is unavailable") from exc
    except RAGInputError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    except (RAGFormatError, RAGGroundingError) as exc:
        logger.warning("Chat answer rejected: %s", exc)
        raise HTTPException(status_code=502, detail=str(exc)) from exc
    except RequestException as exc:
        raise HTTPException(status_code=503, detail="Ollama is unavailable") from exc

    return _response(result, extracted, tool_name)


def _response(result: RAGAnswer, extracted: ExtractedChatFilters, tool_name: str | None = None) -> ChatResponse:
    details = "\n".join(f"- {movie.title}: {movie.reason}" for movie in result.movies)
    reply = result.answer + ("\n" + details if details else "")
    return ChatResponse(**result.model_dump(), reply=reply,
                        applied_filters=extracted, tool_name=tool_name)
