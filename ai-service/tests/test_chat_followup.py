import pytest
from fastapi.testclient import TestClient

from app.api.routers import chat as chat_router
from app.llm_client import OllamaClient
from app.main import app
from app.schemas.chat import ChatHistoryMessage
from app.schemas.rag import MovieContext
from app.schemas.retrieval import MovieFilters, MovieSearchResponse
from app.services import chat_tools
from app.services.chat_filters import extract_chat_filters
from app.services.chat_followup import (
    chitchat_reply,
    complete_clarification,
    plan_search,
    resolve_reference,
)
from app.services.rag import answer_question


def _history(*turns):
    return [ChatHistoryMessage(role=role, content=content, movie_ids=ids) for role, content, ids in turns]


@pytest.mark.parametrize("message", [
    "no horror please", "I don't like horror movies", "I hate horror", "not a horror movie",
])
def test_english_negation_excludes_the_genre(message):
    filters = extract_chat_filters(message).retrieval
    assert filters.exclude_genres == ["Horror"] and filters.genres == []


@pytest.mark.parametrize("message, years", [
    ("horror movies from 1990 to 1999", (1990, 1999)),
    ("movies from the 90s", (1990, 1999)),
    ("documentaries from 1850", (1850, 1850)),
    ("thrillers since 2010", (2010, None)),
])
def test_english_year_phrases(message, years):
    filters = extract_chat_filters(message).retrieval
    assert (filters.year_min, filters.year_max) == years


def test_short_director_name_is_a_valid_answer():
    movie = MovieContext(movie_id="1", title="Big Fish", director="Tim Burton", genres=["Drama"])
    raw = ('{"status":"answered","answer":"It was Tim Burton.",'
           '"movies":[{"movie_id":"1","title":"Big Fish","reason":"Director"}]}')
    result = answer_question("Who directed Big Fish?", [movie], lambda *_: raw)
    assert result.answer == "Big Fish was directed by Tim Burton."


def test_follow_up_keeps_earlier_request_and_preference():
    history = _history(
        ("user", "No horror please", []),
        ("user", "Recommend science fiction movies", []),
        ("assistant", "Three movies", [1, 2, 3]),
        ("user", "Who directed the first one?", []),
        ("assistant", "Someone", [1]),
    )
    plan = plan_search("only Korean ones", history, MovieFilters())
    assert plan.filters.retrieval.genres == ["Science Fiction"]
    assert plan.filters.retrieval.languages == ["ko"]
    assert plan.filters.retrieval.exclude_genres == ["Horror"]
    more = plan_search("3 more", history, MovieFilters())
    assert more.query == "Recommend science fiction movies"
    assert more.question == "Recommend 3 movies. 3 more"
    assert more.exclude_ids == {1, 2, 3}


def test_new_request_does_not_inherit_the_old_genre():
    history = _history(("user", "Recommend science fiction movies", []))
    plan = plan_search("Something short and funny for tonight", history, MovieFilters())
    assert plan.filters.retrieval.genres == []


def test_singular_reference_asks_when_it_is_unclear():
    several = _history(("assistant", "Three", [1, 2, 3]))
    assert "Which one" in resolve_reference("What year was that movie released?", several).question
    assert "title" in resolve_reference("What year was that movie released?", []).question
    one = _history(("assistant", "One", [7]))
    assert resolve_reference("What is it about?", one).movie_ids == [7]
    assert resolve_reference("Recommend a film about the movie industry", one) is None


def test_small_talk_is_not_searched(monkeypatch):
    assert chitchat_reply("Thanks, recommend a comedy") is None
    monkeypatch.setattr(chat_router, "search_movies", lambda _: pytest.fail("retrieval called"))
    for message in ("Hello!", "Thanks, that's all", "Thanks, that is all"):
        response = TestClient(app).post("/internal/chat", json={"message": message})
        assert response.status_code == 200 and response.json()["movies"] == []
        assert response.json()["tool_name"] == "conversation"


def test_which_one_is_longer_uses_the_shown_movies(monkeypatch):
    movies = [MovieContext(movie_id="1", title="Short", runtime_minutes=90),
              MovieContext(movie_id="2", title="Long", runtime_minutes=170)]
    monkeypatch.setattr(chat_router, "build_context_for_movie_ids", lambda ids: movies)
    monkeypatch.setattr(chat_router, "search_movies", lambda _: pytest.fail("retrieval called"))
    response = TestClient(app).post("/internal/chat", json={
        "message": "Which one is longer?",
        "history": [{"role": "assistant", "content": "Two movies", "movie_ids": [1, 2]}],
    })
    assert response.json()["movies"][0]["title"] == "Long"


def test_an_earlier_invalid_turn_does_not_break_later_ones():
    history = _history(("user", "Movies from 2020 to 2010", []))
    assert plan_search("Recommend comedies", history, MovieFilters()).filters.retrieval.genres == ["Comedy"]


def test_rejected_genre_is_not_searched_for():
    plan = plan_search("No horror please", [], MovieFilters())
    assert plan.query == "popular highly rated movies"
    assert plan.filters.retrieval.exclude_genres == ["Horror"]


def test_recommendation_falls_back_to_search_results_when_the_model_invents_movies():
    movie = MovieContext(movie_id="1", title="Real Film", genres=["Drama"])
    invented = ('{"status":"answered","answer":"Here is one movie.",'
                '"movies":[{"movie_id":"9","title":"Invented","reason":"Drama"}]}')
    result = answer_question("Recommend movies", [movie], lambda *_: invented, filters=MovieFilters())
    assert [item.title for item in result.movies] == ["Real Film"]


def test_more_keeps_rerank_pool_as_large_as_the_limit(monkeypatch):
    captured = []

    def search(request):
        captured.append(request)
        return MovieSearchResponse(collection="movies", mode="hybrid", hits=[])

    monkeypatch.setattr(chat_router, "search_movies", search)
    response = TestClient(app).post("/internal/chat", json={"message": "3 more", "history": [
        {"role": "user", "content": "Recommend comedies"},
        {"role": "assistant", "content": "Many", "movie_ids": list(range(1, 9))},
        {"role": "assistant", "content": "More", "movie_ids": list(range(9, 14))},
    ]})
    assert response.status_code == 200
    assert captured[0].candidate_k >= captured[0].limit == 25


def test_ordinals_count_in_the_list_even_after_a_detail_answer():
    history = _history(("assistant", "Three", [1, 2, 3]), ("assistant", "About the second", [2]))
    assert resolve_reference("Who directed the first one?", history).movie_ids == [1]
    assert resolve_reference("Who directed the third one?", history).movie_ids == [3]
    assert resolve_reference("What year was that movie released?", history).movie_ids == [2]


def test_answer_to_which_one_keeps_the_original_question():
    history = _history(
        ("user", "What year was that movie released?", []),
        ("assistant", "Which one do you mean? Say the first one, the second one, or the title.", []),
    )
    assert complete_clarification("the first one", history) == "What year was that movie released? (the first one)"
    assert complete_clarification("Recommend comedies", history) == "Recommend comedies"


@pytest.mark.parametrize("message, genres, excluded", [
    ("I hate horror but love comedy", ["Comedy"], ["Horror"]),
    ("No horror just comedies", ["Comedy"], ["Horror"]),
    ("I don’t like horror", [], ["Horror"]),
    ("no horror or thriller", [], ["Horror", "Thriller"]),
])
def test_negation_stops_at_a_change_of_mind(message, genres, excluded):
    filters = extract_chat_filters(message).retrieval
    assert (filters.genres, filters.exclude_genres) == (genres, excluded)


def test_from_a_year_to_now_is_open_ended():
    filters = extract_chat_filters("movies from 2010 to now").retrieval
    assert (filters.year_min, filters.year_max) == (2010, None)


def test_fact_about_a_referenced_movie_needs_no_model(monkeypatch):
    movie = MovieContext(movie_id="1", title="Old Film", year=1996)
    monkeypatch.setattr(chat_router, "build_context_for_movie_ids", lambda ids: [movie])
    monkeypatch.setattr(chat_tools, "build_context_for_movie_ids", lambda ids: [movie])
    monkeypatch.setattr(OllamaClient, "generate", lambda *args, **kwargs: pytest.fail("Ollama called"))
    response = TestClient(app).post("/internal/chat", json={
        "message": "the first one",
        "history": [
            {"role": "assistant", "content": "Two", "movie_ids": [1, 2]},
            {"role": "user", "content": "What year was that movie released?"},
            {"role": "assistant", "content": "Which one do you mean? Say the first one."},
        ],
    })
    assert response.json()["answer"] == "Release year for Old Film: 1996."
