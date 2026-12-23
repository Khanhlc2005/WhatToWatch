"""Deterministic handling of turns that only make sense with the conversation so far."""

import re
from dataclasses import dataclass, field

from pydantic import ValidationError

from app.schemas.chat import ChatHistoryMessage
from app.schemas.rag import AnswerMovie, MovieContext, RAGAnswer
from app.schemas.retrieval import MovieFilters
from app.services.chat_filters import (
    GENRES,
    NEGATION,
    NEGATION_GAP,
    ExtractedChatFilters,
    extract_chat_filters,
)
from app.services.chat_tools import is_comparison, is_detail

# A position in the list the assistant showed last. The word after the ordinal matters:
# "the first film by Nolan" is a new search, not a reference.
ORDINALS = {"first": 0, "1st": 0, "second": 1, "2nd": 1, "third": 2, "3rd": 2, "last": -1,
            "đầu tiên": 0, "thứ nhất": 0, "thứ 1": 0, "thứ hai": 1, "thứ 2": 1,
            "thứ ba": 2, "thứ 3": 2, "cuối cùng": -1}
ORDINAL_REFERENCE = re.compile(
    r"\bthe (first|1st|second|2nd|third|3rd|last) (?:one\b|(?:movie|film)\b(?!\s+(?:by|of|from|in|about)\b))"
    r"|(?:phim|cái) (đầu tiên|thứ nhất|thứ 1|thứ hai|thứ 2|thứ ba|thứ 3|cuối cùng)(?!\s+(?:của|về|do)\b)"
)
# One movie mentioned without its name or position.
SINGULAR_REFERENCE = re.compile(
    r"\b(?:that|this) (?:movie|film|one)\b"
    r"|\bthe (?:movie|film)\b(?=\s*(?:[?.!]|$))"
    r"|\b(?:who directed|about|like|similar to) it\b"
    r"|\bwhat(?: is|'s) it about\b|\b(?:what year|when) (?:was|did) it\b|\bhow long is it\b|\bwhat genre is it\b"
    r"|(?:phim|bộ phim) (?:đó|này|ấy)(?!\w)"
)
SIMILAR_REQUEST = re.compile(r"\b(?:like|similar)\b|tương tự|giống")
START_OF_CONVERSATION = re.compile(
    r"\bfirst (?:movie|film|one) (?:we|you) (?:talked|discussed|mentioned|recommended|suggested|compared)"
)

# A turn that narrows or extends the previous request instead of starting a new one.
REFINEMENT = re.compile(
    r"^(?:(?:ok(?:ay)?|and|but|now|then|also)\b[, ]*)?(?:"
    r"only\b|just\b|another\b|what about\b|how about\b|without\b|no\b|not\b|after\b|before\b|from\b"
    r"|something (?:shorter|newer|older|else|similar|lighter|darker|funnier|scarier|more|less)\b"
    r"|(?:shorter|newer|older)\b"
    r"|(?:(?:show|give) (?:me )?)?(?:(?:\d|one|two|three|four|five|some|any) )?more\b(?! (?:about|info|detail))"
    r")|\bones\s*(?:please)?[.!?]*$"
)
MORE_REQUEST = re.compile(r"\b(?:more|another|else)\b")
MORE_COUNT = re.compile(r"\b([1-5]|one|two|three|four|five) more\b|\b(another)\b(?! (?:\d|one|two|three))")
COUNTS = {"one": 1, "two": 2, "three": 3, "four": 4, "five": 5}

SUPERLATIVE = re.compile(
    r"\bwhich (?:one|movie|film|of (?:them|these|those))\b.*?"
    r"\b(longer|longest|shorter|shortest|newer|newest|latest|older|oldest|highest|higher|best[- ]rated|better rated)\b"
)

CHITCHAT = (
    (re.compile(r"^(?:hi|hello|hey|good (?:morning|afternoon|evening)|xin chào|chào bạn)(?: there)?[\s!.,]*$"),
     "Hello! Tell me what you would like to watch, or ask about a movie."),
    (re.compile(r"^(?:ok(?:ay)?[, ]+)?(?:thanks|thank you|thx|cảm ơn(?: bạn)?)"
                r"(?:[, ]+(?:so much|a lot|that(?:'?s| is) all|bye|for (?:the|your) help))*[\s!.]*$"),
     "You're welcome! Ask me any time you want another movie."),
    (re.compile(r"^(?:bye|goodbye|see you|tạm biệt)[\s!.]*$"), "Goodbye, and enjoy your movie!"),
)


def chitchat_reply(message: str) -> RAGAnswer | None:
    text = message.casefold().strip()
    for pattern, answer in CHITCHAT:
        if pattern.match(text):
            return RAGAnswer(status="insufficient_context", answer=answer, movies=[])
    return None


def _lists(history: list[ChatHistoryMessage]) -> list[list[int]]:
    """Movie lists the assistant has shown, newest first."""
    return [turn.movie_ids for turn in reversed(history) if turn.role == "assistant" and turn.movie_ids]


@dataclass
class Reference:
    movie_ids: list[int] = field(default_factory=list)
    question: str | None = None  # set when the user has to clarify
    similar: bool = False
    from_start: bool = False


WHICH_ONE = "Which one do you mean?"
ORDINAL_ONLY = re.compile(r"^(?:i mean )?the (?:first|second|third|last)(?: one| movie| film)?[\s.!?]*$")


def complete_clarification(message: str, history: list[ChatHistoryMessage]) -> str:
    """Join "the first one" to the question that made the assistant ask which movie."""
    asked = bool(history) and history[-1].role == "assistant" and history[-1].content.startswith(WHICH_ONE)
    if not asked or not ORDINAL_ONLY.match(message.casefold().strip()):
        return message
    question = next((turn.content for turn in reversed(history) if turn.role == "user"), "")
    return f"{question} ({message})" if question else message


def resolve_reference(message: str, history: list[ChatHistoryMessage], summary: str | None = None) -> Reference | None:
    """Which earlier movie the message points at, or None when it points at none."""
    text = message.casefold()
    lists = _lists(history)
    if START_OF_CONVERSATION.search(text):
        if summary:
            return Reference(question="I can only look back at the recent messages here. "
                                      "Which movie do you mean? Please give its title.")
        if lists:
            return Reference(movie_ids=lists[-1][:1], from_start=True)
        return Reference(question="We have not talked about any movie yet. Which title do you mean?")
    similar = SIMILAR_REQUEST.search(text) is not None
    ordinal = ORDINAL_REFERENCE.search(text)
    if ordinal:
        position = ORDINALS[ordinal[1] or ordinal[2]]
        # A detail reply shows one movie; positions still count in the last real list.
        listed = next((ids for ids in lists if len(ids) > 1), lists[0] if lists else [])
        if position < len(listed):
            return Reference(movie_ids=[listed[position]], similar=similar)
        return Reference(question="Which movie do you mean? Please give its title.")
    if not SINGULAR_REFERENCE.search(text):
        return None
    if not lists:
        return Reference(question="Which movie do you mean? Please give its title.")
    if len(lists[0]) > 1:
        return Reference(question=f"{WHICH_ONE} Say the first one, the second one, or the title.")
    return Reference(movie_ids=lists[0][:1], similar=similar)


def _is_request(message: str) -> bool:
    """A turn that asked for movies, as opposed to a question about one or small talk."""
    text = message.casefold()
    return not (ORDINAL_REFERENCE.search(text) or SINGULAR_REFERENCE.search(text) or SUPERLATIVE.search(text)
                or is_comparison(text) or is_detail(text) or chitchat_reply(text))


def _is_refinement(message: str) -> bool:
    return REFINEMENT.search(message.casefold().strip()) is not None


@dataclass
class SearchPlan:
    query: str
    question: str
    filters: ExtractedChatFilters
    exclude_ids: set[int] = field(default_factory=set)
    # "shorter", "newer" or "older" than what is already on screen
    relative: str | None = None


def _merge(turns: list[str]) -> dict:
    values: dict = {}
    excluded: list[str] = []
    for turn in turns:
        try:
            found = extract_chat_filters(turn)
        except ValidationError:
            continue  # that turn was already rejected; it must not break the later ones
        update = found.retrieval.model_dump(exclude_defaults=True)
        new_excluded = update.pop("exclude_genres", [])
        excluded = [genre for genre in excluded if genre not in update.get("genres", [])]
        excluded += [genre for genre in new_excluded if genre not in excluded]
        if new_excluded and "genres" in values:
            values["genres"] = [genre for genre in values["genres"] if genre not in new_excluded]
        # A new year range replaces the old one as a whole.
        if "year_min" in update or "year_max" in update:
            values.pop("year_min", None)
            values.pop("year_max", None)
        values.update(update)
        for person in ("director", "actor"):
            if getattr(found, person):
                values[person] = getattr(found, person)
    if excluded:
        values["exclude_genres"] = excluded
    return values


# A rejected genre must not be searched for: the words would pull in exactly what the user refused.
REJECTED_GENRE = re.compile(
    NEGATION + NEGATION_GAP + r"?\s+(?:" + "|".join(map(re.escape, GENRES)) + r")(?!\w)(?:\s+(?:movies?|films?))?",
    re.IGNORECASE,
)
FILLER = {"i", "me", "a", "an", "the", "please", "thanks", "movie", "movies", "film", "films", "and", "but", "any"}


def _search_words(turns: list[str]) -> str:
    kept = [REJECTED_GENRE.sub("", turn.replace("’", "'")).strip(" .,;!?") for turn in turns]
    kept = [turn for turn in kept if set(re.findall(r"\w+", turn.casefold())) - FILLER]
    return ". ".join(kept)[-1000:]


def plan_search(message: str, history: list[ChatHistoryMessage], explicit: MovieFilters) -> SearchPlan:
    """Build the retrieval request, carrying over what the user already asked for."""
    text = message.casefold().strip()
    earlier = [turn.content for turn in history if turn.role == "user"]
    chain: list[str] = []
    if _is_refinement(message):
        for turn in reversed(earlier):
            if not _is_request(turn):
                continue
            chain.insert(0, turn)
            if not _is_refinement(turn):
                break

    values = _merge(chain + [message])
    # "No horror" keeps applying to later requests until the user asks for that genre again.
    lasting = _merge(earlier + [message]).get("exclude_genres")
    if lasting:
        values["exclude_genres"] = lasting
    director, actor = values.pop("director", None), values.pop("actor", None)
    values.update(explicit.model_dump(include=explicit.model_fields_set))
    filters = ExtractedChatFilters(retrieval=MovieFilters.model_validate(values), director=director, actor=actor)

    if not chain:
        if not REJECTED_GENRE.search(message.replace("’", "'")):
            return SearchPlan(query=message, question=message, filters=filters)
        words = _search_words([message])
        return SearchPlan(query=words or "popular highly rated movies",
                          question=message if words else f"Recommend movies. {message}", filters=filters)

    # "3 more" carries no search words of its own.
    words = [turn for turn in chain + [message] if not MORE_COUNT.search(turn.casefold())]
    query = _search_words(words or chain) or "popular highly rated movies"
    count = MORE_COUNT.search(text)
    wanted = 1 if count and count[2] else (int(COUNTS.get(count[1], count[1])) if count else None)
    plan = SearchPlan(query=query, filters=filters,
                      question=f"Recommend {wanted or ''} movies. {message}".replace("  ", " "))
    if MORE_REQUEST.search(text):
        plan.exclude_ids = {movie_id for ids in _lists(history) for movie_id in ids}
    plan.relative = next((word for word in ("shorter", "newer", "older") if word in text), None)
    return plan


def apply_relative(plan: SearchPlan, shown: list[MovieContext]) -> None:
    """Turn "shorter"/"newer"/"older" into a bound based on the movies on screen."""
    values = plan.filters.retrieval.model_dump(exclude_defaults=True)
    runtimes = [movie.runtime_minutes for movie in shown if movie.runtime_minutes]
    years = [movie.year for movie in shown if movie.year]
    if plan.relative == "shorter" and runtimes and min(runtimes) > 1:
        values["runtime_max"] = min(runtimes) - 1
    elif plan.relative == "newer" and years:
        values.pop("year_max", None)
        values["year_min"] = max(years) + 1
    elif plan.relative == "older" and years:
        values.pop("year_min", None)
        values["year_max"] = min(years) - 1
    plan.filters = plan.filters.model_copy(update={"retrieval": MovieFilters.model_validate(values)})


def shown_ids(history: list[ChatHistoryMessage]) -> list[int]:
    lists = _lists(history)
    return lists[0] if lists else []


def superlative_ids(message: str, history: list[ChatHistoryMessage]) -> list[int] | None:
    """Movies a "which one is longer?" question chooses between; None for other messages."""
    if not SUPERLATIVE.search(message.casefold()):
        return None
    return next((ids for ids in _lists(history) if len(ids) > 1), [])


def answer_superlative(message: str, movies: list[MovieContext]) -> RAGAnswer:
    word = SUPERLATIVE.search(message.casefold())[1]
    if word in ("longer", "longest", "shorter", "shortest"):
        attribute, label, unit = "runtime_minutes", "Runtime", " minutes"
    elif word in ("newer", "newest", "latest", "older", "oldest"):
        attribute, label, unit = "year", "Release year", ""
    else:
        attribute, label, unit = "imdb_rating", "IMDb rating", ""
    known = [movie for movie in movies if getattr(movie, attribute) is not None]
    if len(known) < 2:
        return RAGAnswer(status="insufficient_context",
                         answer="The catalog does not have enough facts to compare those movies.", movies=[])
    pick = min if word in ("shorter", "shortest", "older", "oldest") else max
    best = pick(known, key=lambda movie: getattr(movie, attribute))
    value = f"{getattr(best, attribute)}{unit}"
    return RAGAnswer(
        status="answered", answer=f"{label} decides it: {best.title}, with {value}.",
        movies=[AnswerMovie(movie_id=best.movie_id, title=best.title, reason=f"{label}: {value}")],
    )
