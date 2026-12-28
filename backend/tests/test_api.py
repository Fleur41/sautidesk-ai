import asyncio
import uuid
from datetime import UTC, datetime, timedelta

import pytest
from sqlalchemy import func, select

from app.core.config import get_settings
from app.database.session import SessionFactory
from app.models import Appointment, Business, Call, CallAction, CallMessage
from app.services.booking import BookingService, SlotUnavailableError
from app.workers.jobs import close_abandoned_calls, erase_old_transcripts, send_reminders
from tests.conftest import next_monday


def booking(clinic, start, **extra):
    return {
        "customer_id": str(clinic["customer"].id),
        "service_id": str(clinic["service"].id),
        "starts_at": start.isoformat(),
        **extra,
    }


async def test_book_and_list(owner, clinic):
    created = await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    assert created.status_code == 201, created.text
    page = (await owner.get("/appointments")).json()
    assert page["total"] == 1
    assert page["items"][0]["customer"]["name"] == "Grace Wanjiku"
    notifications = (await owner.get("/notifications")).json()
    assert notifications["items"][0]["type"] == "appointment_created"
    assert notifications["items"][0]["data"]["appointment_id"] == created.json()["id"]


async def test_booking_rules(owner, clinic):
    assert (
        await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    ).status_code == 201
    cases = {
        "slot_unavailable": next_monday(10, 15),
        "outside_opening_hours": next_monday(17, 45),  # Would finish after closing at 18:00.
        "in_the_past": datetime.now(UTC) - timedelta(hours=1),
        "too_far_ahead": next_monday() + timedelta(days=364),
    }
    for code, start in cases.items():
        response = await owner.post("/appointments", json=booking(clinic, start))
        assert response.status_code == 409
        assert response.json()["error"]["code"] == code
    sunday = next_monday() + timedelta(days=6)
    closed = await owner.post("/appointments", json=booking(clinic, sunday))
    assert closed.json()["error"]["code"] == "outside_opening_hours"
    # Back to back is fine.
    assert (
        await owner.post("/appointments", json=booking(clinic, next_monday(10, 30)))
    ).status_code == 201


async def test_simultaneous_bookings_cannot_share_a_slot(clinic):
    """The second booking has to wait for the first to commit, and then see it."""

    async def book(session):
        return await BookingService(session, clinic["business"]).book(
            customer=clinic["customer"], service=clinic["service"], starts_at=next_monday(11)
        )

    async with SessionFactory() as first, SessionFactory() as second:
        await book(first)  # Not committed yet, so the second session cannot see it.
        waiting = asyncio.create_task(book(second))
        await asyncio.sleep(0.3)
        assert not waiting.done()
        await first.commit()
        with pytest.raises(SlotUnavailableError):
            await waiting


async def test_capacity_counts_what_overlaps_at_the_same_moment(owner, clinic):
    await owner.patch("/business", json={"capacity": 2})
    long = (await owner.post("/services", json={"name": "Long", "duration_minutes": 60})).json()
    # Two short bookings one after the other use one chair, so an hour-long one still fits.
    for start in (next_monday(9), next_monday(9, 30)):
        assert (await owner.post("/appointments", json=booking(clinic, start))).status_code == 201
    hour = {**booking(clinic, next_monday(9)), "service_id": long["id"]}
    assert (await owner.post("/appointments", json=hour)).status_code == 201
    assert (await owner.post("/appointments", json=hour)).status_code == 409


async def test_availability_matches_what_can_be_booked(owner, clinic):
    await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    params = {"service_id": str(clinic["service"].id), "day": next_monday().date().isoformat()}
    slots = (await owner.get("/appointments/availability", params=params)).json()["slots"]
    times = [slot[11:16] for slot in slots]
    assert times[0] == "08:00" and times[-1] == "17:30"
    assert "10:00" not in times and "10:30" in times


async def test_moving_a_booking_is_not_blocked_by_itself(owner, clinic):
    booked = await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    params = {
        "service_id": str(clinic["service"].id),
        "day": next_monday().date().isoformat(),
        "appointment_id": booked.json()["id"],
    }
    slots = (await owner.get("/appointments/availability", params=params)).json()["slots"]
    assert "10:00" in [slot[11:16] for slot in slots]


async def test_break_between_opening_hours(owner, clinic):
    hours = [
        {"weekday": 0, "opens_at": "08:00", "closes_at": "12:00"},
        {"weekday": 0, "opens_at": "13:00", "closes_at": "17:00"},
    ]
    assert (await owner.put("/business/hours", json={"hours": hours})).status_code == 200
    lunch = await owner.post("/appointments", json=booking(clinic, next_monday(12)))
    assert lunch.json()["error"]["code"] == "outside_opening_hours"
    hours[1]["opens_at"] = "11:00"
    assert (await owner.put("/business/hours", json={"hours": hours})).status_code == 422


async def test_move_cancel_and_stale_updates(owner, clinic):
    appointment = (await owner.post("/appointments", json=booking(clinic, next_monday(10)))).json()
    url = f"/appointments/{appointment['id']}"
    moved = await owner.patch(url, json={"starts_at": next_monday(10, 15).isoformat()})
    assert moved.status_code == 200, moved.text  # Its own old time does not block it.
    stale = await owner.patch(
        url, json={"notes": "offline edit", "expected_updated_at": appointment["updated_at"]}
    )
    assert stale.json()["error"]["code"] == "stale_record"
    assert (await owner.patch(url, json={"status": "cancelled"})).json()["status"] == "cancelled"
    revive = await owner.patch(url, json={"status": "confirmed"})
    assert revive.json()["error"]["code"] == "invalid_transition"
    # The time is free again.
    assert (
        await owner.post("/appointments", json=booking(clinic, next_monday(10, 15)))
    ).status_code == 201


async def test_other_businesses_are_invisible(owner, stranger, clinic):
    appointment = (await owner.post("/appointments", json=booking(clinic, next_monday(10)))).json()
    customer, service = clinic["customer"].id, clinic["service"].id
    for request in (
        stranger.get(f"/appointments/{appointment['id']}"),
        stranger.patch(f"/appointments/{appointment['id']}", json={"status": "cancelled"}),
        stranger.get(f"/customers/{customer}"),
        stranger.patch(f"/customers/{customer}", json={"name": "Hacked"}),
        stranger.patch(f"/services/{service}", json={"active": False}),
        stranger.post("/appointments", json=booking(clinic, next_monday(12))),
    ):
        assert (await request).status_code == 404
    for path in ("/customers", "/appointments", "/calls", "/notifications"):
        assert (await stranger.get(path)).json()["total"] == 0


async def test_customer_phone_is_normalised_and_unique(owner):
    first = await owner.post("/customers", json={"name": "Brian", "phone": "0712 345 678"})
    assert first.json()["phone"] == "+254712345678"
    second = await owner.post("/customers", json={"name": "Brian", "phone": "+254712345678"})
    assert second.status_code == 409
    assert (await owner.post("/customers", json={"name": "X", "phone": "hello"})).status_code == 400
    assert (await owner.get("/customers", params={"q": "bri"})).json()["total"] == 1
    assert (await owner.get("/customers", params={"q": "%"})).json()["total"] == 0


async def test_pagination(owner):
    for n in range(5):
        await owner.post("/customers", json={"name": f"C{n}", "phone": f"071234567{n}"})
    page = (await owner.get("/customers", params={"page": 2, "page_size": 2})).json()
    assert [c["name"] for c in page["items"]] == ["C2", "C3"]
    assert page["total"] == 5


async def test_agent_settings(owner):
    updated = await owner.patch(
        "/agent", json={"agent_name": "Amani", "escalation_phone": "0711000000"}
    )
    assert updated.json()["escalation_phone"] == "+254711000000"
    assert (await owner.patch("/agent", json={"voice": "made-up"})).status_code == 422
    cleared = await owner.patch("/agent", json={"escalation_phone": None})
    assert cleared.json()["escalation_phone"] is None
    assert cleared.json()["agent_name"] == "Amani"


async def test_twilio_number_cannot_be_claimed_through_the_api(owner):
    claim = await owner.patch("/business", json={"twilio_number": "+14155550100"})
    assert claim.status_code == 422


async def test_dashboard_and_analytics(owner, clinic):
    await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    dashboard = (await owner.get("/dashboard")).json()
    assert dashboard["agent_online"] is True
    assert dashboard["bookings_made"] == {"today": 1, "yesterday": 0}
    assert dashboard["unread_notifications"] == 1
    analytics = (await owner.get("/analytics", params={"days": 7})).json()
    assert len(analytics["days"]) == 7
    assert analytics["days"][-1]["bookings"] == 1
    assert (await owner.post("/notifications/read-all")).status_code == 204
    assert (await owner.get("/notifications/unread-count")).json() == {"unread": 0}


async def test_reminders_go_out_once(owner, clinic):
    start = datetime.now(UTC) + timedelta(minutes=30)
    async with SessionFactory() as session:
        session.add(
            Appointment(
                business_id=clinic["business"].id,
                customer_id=clinic["customer"].id,
                service_id=clinic["service"].id,
                starts_at=start,
                ends_at=start + timedelta(minutes=30),
                status="confirmed",
            )
        )
        await session.commit()
    assert await send_reminders() == 1
    assert await send_reminders() == 0
    assert await close_abandoned_calls() == 0


async def test_slots_skip_times_already_past(owner, clinic):
    async with SessionFactory() as session:
        business = await session.get_one(Business, clinic["business"].id)
        slots = BookingService(session, business)
        yesterday = datetime.now(UTC).date() - timedelta(days=2)
        assert await slots.available_slots(clinic["service"], yesterday) == []


async def add_call(clinic, sid: str, *, days_ago: int, ended: bool = True) -> str:
    started = datetime.now(UTC) - timedelta(days=days_ago, minutes=5)
    async with SessionFactory() as session:
        call = Call(
            business_id=clinic["business"].id,
            twilio_call_sid=sid,
            from_number="+254700000001",
            to_number="+14155550100",
            status="completed" if ended else "in_progress",
            started_at=started,
            ended_at=started + timedelta(minutes=2) if ended else None,
            summary="Asked about prices.",
        )
        session.add(call)
        await session.flush()
        session.add(CallMessage(call_id=call.id, role="caller", text="How much is it?"))
        session.add(
            CallAction(call_id=call.id, tool="end_call", arguments={}, result={}, succeeded=True)
        )
        await session.commit()
        return str(call.id)


async def test_owner_deletes_a_call_but_not_its_booking(owner, stranger, clinic):
    finished = await add_call(clinic, "CA1", days_ago=0)
    live = await add_call(clinic, "CA2", days_ago=0, ended=False)
    start = datetime.now(UTC) + timedelta(days=1)
    async with SessionFactory() as session:
        booking = Appointment(
            business_id=clinic["business"].id,
            customer_id=clinic["customer"].id,
            service_id=clinic["service"].id,
            call_id=uuid.UUID(finished),
            starts_at=start,
            ends_at=start + timedelta(minutes=30),
            status="confirmed",
        )
        session.add(booking)
        await session.commit()
    assert (await stranger.delete(f"/calls/{finished}")).status_code == 404
    assert (await owner.delete(f"/calls/{live}")).status_code == 409
    assert (await owner.delete(f"/calls/{finished}")).status_code == 204
    assert (await owner.get(f"/calls/{finished}")).status_code == 404
    kept = (await owner.get("/appointments")).json()["items"]
    assert [item["call_id"] for item in kept] == [None]
    async with SessionFactory() as session:
        assert await session.scalar(select(func.count()).select_from(CallMessage)) == 1


async def test_old_transcripts_are_erased_only_when_asked(owner, clinic, monkeypatch):
    old = await add_call(clinic, "CA1", days_ago=31)
    recent = await add_call(clinic, "CA2", days_ago=29)
    await erase_old_transcripts()
    assert (await owner.get(f"/calls/{old}")).json()["messages"]
    monkeypatch.setattr(get_settings(), "transcript_retention_days", 30)
    await erase_old_transcripts()
    erased = (await owner.get(f"/calls/{old}")).json()
    assert erased["messages"] == erased["actions"] == [] and erased["summary"] is None
    assert erased["status"] == "completed"
    assert (await owner.get(f"/calls/{recent}")).json()["messages"]


async def test_customers_show_their_call_history(owner, clinic):
    await add_call(clinic, "CA1", days_ago=3)
    latest = await add_call(clinic, "CA2", days_ago=1)
    async with SessionFactory() as session:
        for call in await session.scalars(select(Call)):
            call.customer_id = clinic["customer"].id
        await session.commit()
        started = (await session.get_one(Call, uuid.UUID(latest))).started_at
    await owner.post("/customers", json={"name": "Never Called", "phone": "0712345678"})
    grace, never = (await owner.get("/customers")).json()["items"]
    assert grace["total_calls"] == 2
    assert datetime.fromisoformat(grace["last_call_at"]) == started
    assert (never["total_calls"], never["last_call_at"]) == (0, None)
    assert (await owner.get(f"/customers/{grace['id']}")).json() == grace


async def test_analytics_compare_periods_and_rank_services(owner, stranger, clinic):
    await add_call(clinic, "CA1", days_ago=1)
    for number, days_ago in enumerate((8, 9), start=2):
        await add_call(clinic, f"CA{number}", days_ago=days_ago)
    for hour in (9, 10):
        start = next_monday(hour)
        assert (await owner.post("/appointments", json=booking(clinic, start))).status_code == 201
    first = (await owner.get("/appointments")).json()["items"][0]["id"]
    await owner.patch(f"/appointments/{first}", json={"status": "cancelled"})
    data = (await owner.get("/analytics", params={"days": 7})).json()
    assert len(data["days"]) == 7
    assert data["totals"] == {"calls": 1, "answered": 1, "missed": 0, "bookings": 2}
    assert data["previous_totals"]["calls"] == 2
    assert [(s["name"], s["bookings"]) for s in data["top_services"]] == [("Consultation", 1)]
    assert data["bookings_by_status"] == {"cancelled": 1, "confirmed": 1}
    assert (await stranger.get("/analytics")).json()["top_services"] == []


async def test_booking_alerts_can_be_turned_off(owner, clinic):
    assert (await owner.patch("/business", json={"notify_bookings": False})).status_code == 200
    await owner.post("/appointments", json=booking(clinic, next_monday(9)))
    assert (await owner.get("/notifications")).json()["total"] == 0
    await owner.patch("/business", json={"notify_bookings": True})
    await owner.post("/appointments", json=booking(clinic, next_monday(10)))
    assert (await owner.get("/notifications")).json()["total"] == 1


async def test_kiswahili_cannot_be_first_and_off(owner):
    assert (await owner.patch("/agent", json={"default_language": "sw"})).status_code == 200
    refused = await owner.patch("/agent", json={"kiswahili_enabled": False})
    assert refused.json()["error"]["code"] == "language_off"
    both = {"kiswahili_enabled": False, "default_language": "en"}
    assert (await owner.patch("/agent", json=both)).json()["kiswahili_enabled"] is False
