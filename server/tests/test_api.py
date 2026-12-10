from concurrent.futures import ThreadPoolExecutor
from uuid import uuid4

import pytest
from fastapi.testclient import TestClient

from server.main import create_app, DEMO_EVENT


@pytest.fixture
def api(tmp_path):
    with TestClient(create_app(tmp_path / "checkin.sqlite3")) as client:
        yield client


def issue(api):
    event_id, ticket_id = str(uuid4()), str(uuid4())
    event = dict(id=event_id, name="Evento de teste", date="2026-12-17", venue="Auditório", updatedAt=100)
    ticket = dict(id=ticket_id, eventId=event_id, participant="Pessoa Exemplo",
                  token=f"CIO1-{uuid4()}", createdAt=101)
    assert api.put(f"/events/{event_id}", json=event).status_code == 200
    assert api.put(f"/tickets/{ticket_id}", json=ticket).status_code == 200
    return event, ticket


def request_for(event, **extra):
    return dict(id=str(uuid4()), eventId=event["id"], createdAt=120, **extra)


def test_catalog_edit_and_demo(api):
    assert api.get("/health").json() == {"status": "ok"}
    assert any(event["id"] == DEMO_EVENT for event in api.get("/events").json())
    event, ticket = issue(api)
    assert len(api.get(f"/events/{event['id']}/tickets").json()) == 1
    updated = dict(event, name="Evento revisto", updatedAt=102)
    path = f"/events/{event['id']}"
    assert api.put(path, json=updated).json()["name"] == "Evento revisto"
    assert api.put(path, json=event).json()["name"] == "Evento revisto"
    assert api.get("/catalog").json()["tickets"][-1]["id"] == ticket["id"]


def test_online_acceptance_duplicate_and_unknown(api):
    event, ticket = issue(api)
    req = request_for(event, token=ticket["token"])
    first = api.post("/checkins/validate", json=req)
    assert first.status_code == 200
    assert first.json()["outcome"] == "ACCEPTED"
    assert api.post("/checkins/validate", json=req).json() == first.json()
    repeat = api.post("/checkins/validate", json=dict(req, id=str(uuid4())))
    assert repeat.json()["outcome"] == "USED"
    unknown = api.post("/checkins/validate", json=request_for(event, token="outro QR"))
    assert unknown.json()["outcome"] == "UNKNOWN"
    assert api.get(f"/checkins/{req['id']}").json() == first.json()
    assert len(api.get(f"/events/{event['id']}/history").json()) == 3


def test_offline_sync_replay_and_cross_device_conflict(api):
    event, ticket = issue(api)
    request = request_for(event, ticketId=ticket["id"], outcome="ACCEPTED")
    receipt = api.post("/checkins/sync", json=request).json()
    assert receipt["status"] == "SYNCED"
    assert api.post("/checkins/sync", json=request).json() == receipt
    conflict = api.post("/checkins/sync", json=dict(request, id=str(uuid4()), createdAt=130)).json()
    assert (conflict["status"], conflict["usedAt"]) == ("CONFLICT", 120)
    assert api.post("/checkins/sync", json=dict(request, outcome="USED")).status_code == 409
    assert len(api.get(f"/events/{event['id']}/history").json()) == 2


def test_rejected_attempts_are_sent_and_scoped_to_event(api):
    event, ticket = issue(api)
    other, _ = issue(api)
    unknown = request_for(other, outcome="UNKNOWN")
    assert api.post("/checkins/sync", json=unknown).json()["status"] == "SYNCED"
    assert api.post("/checkins/validate", json=request_for(other, token=ticket["token"])).json()["outcome"] == "UNKNOWN"
    wrong_event = request_for(other, ticketId=ticket["id"], outcome="ACCEPTED")
    assert api.post("/checkins/sync", json=wrong_event).status_code == 404
    assert not api.get(f"/events/{event['id']}/history").json()


def test_failed_sync_is_retryable_after_catalog_is_recovered(api):
    event, ticket = issue(api)
    missing_ticket = dict(ticket, id=str(uuid4()), token=f"CIO1-{uuid4()}")
    request = request_for(event, ticketId=missing_ticket["id"], outcome="ACCEPTED")
    assert api.post("/checkins/sync", json=request).status_code == 404
    assert api.get(f"/checkins/{request['id']}").status_code == 404
    assert api.put(f"/tickets/{missing_ticket['id']}", json=missing_ticket).status_code == 200
    assert api.post("/checkins/sync", json=request).json()["status"] == "SYNCED"
    assert api.post("/checkins/sync", json=request).json()["status"] == "SYNCED"
    assert len(api.get(f"/events/{event['id']}/history").json()) == 1


def test_concurrent_online_requests_admit_once(api):
    event, ticket = issue(api)
    def send(_):
        return api.post("/checkins/validate", json=request_for(event, token=ticket["token"])).json()["outcome"]
    with ThreadPoolExecutor(max_workers=5) as pool:
        decisions = list(pool.map(send, range(8)))
    assert decisions.count("ACCEPTED") == 1
    assert decisions.count("USED") == 7


def test_server_restart_keeps_receipt_and_usage(tmp_path):
    database = tmp_path / "checkin.sqlite3"
    with TestClient(create_app(database)) as first:
        event, ticket = issue(first)
        req = request_for(event, token=ticket["token"])
        saved = first.post("/checkins/validate", json=req).json()
    with TestClient(create_app(database)) as second:
        assert second.post("/checkins/validate", json=req).json() == saved
        assert second.post("/checkins/validate", json=dict(req, id=str(uuid4()))).json()["outcome"] == "USED"
        assert len(second.get(f"/events/{event['id']}/history").json()) == 2


def test_validates_dates_tokens_and_operation_shape(api):
    event, ticket = issue(api)
    assert api.put(f"/events/{event['id']}", json=dict(event, date="2026-02-31")).status_code == 422
    assert api.put(f"/tickets/{ticket['id']}", json=dict(ticket, token="Ana")).status_code == 422
    assert api.post("/checkins/sync", json=request_for(event, outcome="ACCEPTED")).status_code == 422
