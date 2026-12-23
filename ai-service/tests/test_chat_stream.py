import json

from fastapi.testclient import TestClient

from app.main import app


def _events(body: str) -> list[tuple[str, dict]]:
    return [(block.split("\n")[0][7:], json.loads(block.split("\n")[1][6:])) for block in body.strip().split("\n\n")]


def test_stream_reports_progress_then_the_result() -> None:
    response = TestClient(app).post("/internal/chat/stream", json={"message": "Hello!"})
    assert response.headers["content-type"].startswith("text/event-stream")
    events = _events(response.text)
    assert events[0] == ("stage", {"stage": "understanding"})
    assert events[-1][0] == "result" and events[-1][1]["reply"].startswith("Hello!")


def test_stream_reports_failures_as_an_error_event() -> None:
    response = TestClient(app).post("/internal/chat/stream", json={"message": "Phim từ năm 2020 đến 2010"})
    assert _events(response.text)[-1][0] == "error"
    assert _events(response.text)[-1][1]["status"] == 422
