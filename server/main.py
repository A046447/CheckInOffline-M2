"""API local de demonstração para o CheckIn Offline."""

from contextlib import closing, contextmanager
from datetime import date
import hashlib
import os
from pathlib import Path
import sqlite3
from typing import Annotated, Literal
from uuid import UUID

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, ConfigDict, Field, StringConstraints, field_validator

Outcome = Literal["ACCEPTED", "USED", "UNKNOWN"]
Status = Literal["SYNCED", "CONFLICT"]
Name = Annotated[str, StringConstraints(strip_whitespace=True, min_length=1, max_length=100)]
Token = Annotated[str, StringConstraints(min_length=1, max_length=4096)]
Millis = Annotated[int, Field(strict=True, ge=0, le=253402300799999)]


class Input(BaseModel):
    model_config = ConfigDict(extra="forbid")


class Event(Input):
    id: UUID
    name: Name
    date: date
    venue: Name
    updatedAt: Millis


class Ticket(Input):
    id: UUID
    eventId: UUID
    participant: Name
    token: Token
    createdAt: Millis
    usedAt: Millis | None = None

    @field_validator("token")
    @classmethod
    def opaque_token(cls, value: str) -> str:
        if not value.startswith("CIO1-") or len(value) != 41:
            raise ValueError("O token deve ser um código CIO1 seguido de um UUID.")
        UUID(value[5:])
        return value


class Operation(Input):
    id: UUID
    eventId: UUID
    createdAt: Millis


class OnlineRequest(Operation):
    token: Token


class SyncRequest(Operation):
    ticketId: UUID | None = None
    outcome: Outcome


class Receipt(BaseModel):
    id: UUID
    eventId: UUID
    ticketId: UUID | None
    participant: str | None
    outcome: Outcome
    status: Status
    usedAt: Millis | None


class Catalog(BaseModel):
    events: list[Event]
    tickets: list[Ticket]


SCHEMA = """
CREATE TABLE IF NOT EXISTS events (
    id TEXT PRIMARY KEY, name TEXT NOT NULL, date TEXT NOT NULL, venue TEXT NOT NULL, updatedAt INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS tickets (
    id TEXT PRIMARY KEY, eventId TEXT NOT NULL REFERENCES events(id), participant TEXT NOT NULL,
    token TEXT NOT NULL UNIQUE, createdAt INTEGER NOT NULL, usedAt INTEGER
);
CREATE INDEX IF NOT EXISTS tickets_event ON tickets(eventId);
CREATE TABLE IF NOT EXISTS entries (
    id TEXT PRIMARY KEY, eventId TEXT NOT NULL REFERENCES events(id), ticketId TEXT REFERENCES tickets(id),
    participant TEXT, outcome TEXT NOT NULL, status TEXT NOT NULL, usedAt INTEGER, createdAt INTEGER NOT NULL,
    mode TEXT NOT NULL, fingerprint TEXT NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS unique_admission ON entries(ticketId)
    WHERE outcome = 'ACCEPTED' AND status = 'SYNCED';
CREATE INDEX IF NOT EXISTS event_history ON entries(eventId, createdAt);
"""

DEMO_EVENT = "11111111-1111-4111-8111-111111111111"


def create_app(db_path: str | Path) -> FastAPI:
    path = Path(db_path)
    path.parent.mkdir(parents=True, exist_ok=True)
    app = FastAPI(title="CheckIn Offline", version="1.0")

    def connect() -> sqlite3.Connection:
        conn = sqlite3.connect(path, timeout=10)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA foreign_keys = ON")
        return conn

    @contextmanager
    def transaction():
        with closing(connect()) as conn, conn:
            # A leitura e a alteração do bilhete acontecem com o mesmo bloqueio de escrita.
            conn.execute("BEGIN IMMEDIATE")
            yield conn

    with closing(connect()) as conn:
        conn.execute("PRAGMA journal_mode = WAL")
        conn.executescript(SCHEMA)
    with transaction() as conn:
        conn.execute("INSERT OR IGNORE INTO events VALUES (?, ?, ?, ?, ?)",
                     (DEMO_EVENT, "Encontro de demonstração", "2026-12-17", "Auditório", 0))
        participants = ("Ana Exemplo", "Rui Exemplo", "Inês Exemplo", "Leonor Exemplo")
        for index, participant in enumerate(participants, 1):
            ticket_id = f"22222222-2222-4222-8222-22222222222{index}"
            conn.execute("INSERT OR IGNORE INTO tickets VALUES (?, ?, ?, ?, ?, NULL)",
                         (ticket_id, DEMO_EVENT, participant, f"CIO1-{ticket_id}", index - 1))

    def require_event(conn, event_id: str) -> None:
        if conn.execute("SELECT 1 FROM events WHERE id = ?", (event_id,)).fetchone() is None:
            raise HTTPException(404, "Evento desconhecido")

    @app.get("/health")
    def health():
        return {"status": "ok"}

    @app.get("/catalog", response_model=Catalog)
    def catalog():
        with closing(connect()) as conn:
            conn.execute("BEGIN")
            events = [dict(r) for r in conn.execute("SELECT * FROM events ORDER BY date, name")]
            tickets = [dict(r) for r in conn.execute("SELECT * FROM tickets ORDER BY createdAt, id")]
            return {"events": events, "tickets": tickets}

    @app.get("/events", response_model=list[Event])
    def list_events():
        return catalog()["events"]

    @app.put("/events/{event_id}", response_model=Event)
    def put_event(event_id: UUID, event: Event):
        if event_id != event.id:
            raise HTTPException(422, "Identificadores do evento diferentes")
        with transaction() as conn:
            conn.execute("""
                INSERT INTO events VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                    name = excluded.name, date = excluded.date, venue = excluded.venue, updatedAt = excluded.updatedAt
                WHERE excluded.updatedAt > events.updatedAt
                """, (str(event_id), event.name, event.date.isoformat(), event.venue, event.updatedAt))
            return dict(conn.execute("SELECT * FROM events WHERE id = ?", (str(event_id),)).fetchone())

    @app.get("/events/{event_id}/tickets", response_model=list[Ticket])
    def list_tickets(event_id: UUID):
        with closing(connect()) as conn:
            require_event(conn, str(event_id))
            return [dict(r) for r in conn.execute("SELECT * FROM tickets WHERE eventId = ?", (str(event_id),))]

    @app.put("/tickets/{ticket_id}", response_model=Ticket)
    def put_ticket(ticket_id: UUID, ticket: Ticket):
        if ticket_id != ticket.id:
            raise HTTPException(422, "Identificadores do bilhete diferentes")
        with transaction() as conn:
            require_event(conn, str(ticket.eventId))
            previous = conn.execute("SELECT * FROM tickets WHERE id = ?", (str(ticket_id),)).fetchone()
            if previous is not None:
                if previous["token"] != ticket.token or previous["eventId"] != str(ticket.eventId):
                    raise HTTPException(409, "Identidade do bilhete em conflito")
                return dict(previous)
            try:
                conn.execute("INSERT INTO tickets VALUES (?, ?, ?, ?, ?, NULL)",
                             (str(ticket_id), str(ticket.eventId), ticket.participant, ticket.token, ticket.createdAt))
            except sqlite3.IntegrityError as error:
                raise HTTPException(409, "O token já pertence a outro bilhete") from error
            return dict(conn.execute("SELECT * FROM tickets WHERE id = ?", (str(ticket_id),)).fetchone())

    def record(request: OnlineRequest | SyncRequest, online: bool) -> dict:
        mode = "ONLINE" if online else "LOCAL"
        fingerprint = hashlib.sha256(request.model_dump_json().encode()).hexdigest()
        operation_id, event_id = str(request.id), str(request.eventId)
        with transaction() as conn:
            old = conn.execute("SELECT * FROM entries WHERE id = ?", (operation_id,)).fetchone()
            if old is not None:
                if old["mode"] != mode or old["fingerprint"] != fingerprint:
                    raise HTTPException(409, "Identificador reutilizado para outra operação")
                return dict(old)
            require_event(conn, event_id)
            if isinstance(request, OnlineRequest):
                ticket = conn.execute("SELECT * FROM tickets WHERE eventId = ? AND token = ?",
                                      (event_id, request.token)).fetchone()
                outcome: Outcome = (
                    "UNKNOWN" if ticket is None else "USED" if ticket["usedAt"] is not None else "ACCEPTED"
                )
            else:
                ticket = None
                if request.ticketId is not None:
                    ticket = conn.execute("SELECT * FROM tickets WHERE eventId = ? AND id = ?",
                                          (event_id, str(request.ticketId))).fetchone()
                outcome = request.outcome
                if (outcome == "UNKNOWN") != (request.ticketId is None):
                    raise HTTPException(422, "O bilhete deve corresponder ao resultado")
                if request.ticketId is not None and ticket is None:
                    raise HTTPException(404, "Bilhete desconhecido neste evento")

            status: Status = "SYNCED"
            used_at = ticket["usedAt"] if ticket is not None else None
            if outcome == "ACCEPTED":
                if used_at is not None:
                    status = "CONFLICT"
                else:
                    used_at = request.createdAt
                    conn.execute("UPDATE tickets SET usedAt = ? WHERE id = ?", (used_at, ticket["id"]))

            conn.execute("INSERT INTO entries VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                         (operation_id, event_id, ticket["id"] if ticket else None,
                          ticket["participant"] if ticket else None, outcome, status,
                          used_at, request.createdAt, mode, fingerprint))
            return dict(conn.execute("SELECT * FROM entries WHERE id = ?", (operation_id,)).fetchone())

    @app.post("/checkins/validate", response_model=Receipt)
    def validate(request: OnlineRequest):
        return record(request, online=True)

    @app.post("/checkins/sync", response_model=Receipt)
    def synchronize(request: SyncRequest):
        return record(request, online=False)

    @app.get("/checkins/{operation_id}", response_model=Receipt)
    def confirmation(operation_id: UUID):
        with closing(connect()) as conn:
            row = conn.execute("SELECT * FROM entries WHERE id = ?", (str(operation_id),)).fetchone()
            if row is None:
                raise HTTPException(404, "Operação desconhecida")
            return dict(row)

    @app.get("/events/{event_id}/history")
    def history(event_id: UUID):
        with closing(connect()) as conn:
            require_event(conn, str(event_id))
            return [dict(r) for r in conn.execute("""
                SELECT id, eventId, ticketId, participant, outcome, status, usedAt, createdAt, mode
                FROM entries WHERE eventId = ? ORDER BY createdAt DESC, id
                """, (str(event_id),))]

    return app


def app_factory() -> FastAPI:
    default_path = Path(__file__).parent / "data" / "checkin.sqlite3"
    return create_app(os.getenv("CHECKIN_DB", str(default_path)))
