from types import SimpleNamespace

from fastapi.testclient import TestClient

from app.main import app
from app.services import similar


class FakeClient:
    def __init__(self, vector):
        self.vector = vector
        self.query = None

    def scroll(self, **kwargs):
        points = [SimpleNamespace(vector={"dense": self.vector})] if self.vector else []
        return points, None

    def query_points(self, **kwargs):
        self.query = kwargs
        return SimpleNamespace(points=[
            SimpleNamespace(payload={"movie_id": movie_id}, score=score)
            for movie_id, score in ((7, 1.0), (2, 0.9), (2, 0.8), (3, 0.7), (None, 0.6))
        ])


def test_excludes_itself_duplicates_and_adult_titles(monkeypatch):
    client = FakeClient([1.0, 0.0])
    monkeypatch.setattr(similar, "get_qdrant_client", lambda: client)

    response = TestClient(app).get("/internal/qdrant/similar/7?limit=5")

    assert response.status_code == 200
    assert [hit["movie_id"] for hit in response.json()["hits"]] == [2, 3]
    excluded = {condition.key: condition.match.value for condition in client.query["query_filter"].must_not}
    assert excluded == {"adult": True, "movie_id": 7}


def test_movie_without_a_vector_has_no_similar_movies(monkeypatch):
    client = FakeClient(None)
    monkeypatch.setattr(similar, "get_qdrant_client", lambda: client)

    assert similar.similar_movies(7, 5).hits == []
    assert client.query is None
