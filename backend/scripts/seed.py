"""Create the demo clinic, link a phone number to a business, or both. Safe to run again.

DEMO_PASSWORD=... TWILIO_PHONE_NUMBER=+1... python -m scripts.seed
OWNER_EMAIL=you@example.com TWILIO_PHONE_NUMBER=+1... python -m scripts.seed

OWNER_EMAIL says whose business gets the number. It is the demo clinic's owner when left out.
"""

import asyncio
import os
import sys

from sqlalchemy import select, update

from app.core.phone import normalize_phone
from app.database.session import SessionFactory
from app.models import AgentConfig, Business, Faq, Service, User
from app.services.auth import create_account

DEMO_EMAIL = "demo@sautidesk.example"


async def main() -> None:
    email = os.environ.get("OWNER_EMAIL", "").strip().lower() or DEMO_EMAIL
    password = os.environ.get("DEMO_PASSWORD", "")
    number = os.environ.get("TWILIO_PHONE_NUMBER", "")
    async with SessionFactory() as session:
        user = await session.scalar(select(User).where(User.email == email))
        if user is None:
            if email != DEMO_EMAIL:
                sys.exit(f"{email} has no account yet. Create it in the app, then run this again.")
            if len(password) < 8:
                sys.exit("Set DEMO_PASSWORD to at least 8 characters.")
            user = await create_account(
                session,
                email=email,
                full_name="Demo Owner",
                business_name="Uzima Wellness Clinic",
                password=password,
            )
            business = await session.get_one(Business, user.business_id)
            business.description = (
                "A family clinic offering consultations, dental care and massage."
            )
            business.address = "Ngong Road, Nairobi"
            agent = await session.get_one(AgentConfig, business.id)
            agent.knowledge = (
                "Walk-ins are welcome, but booked patients are seen first. "
                "Parking is free for patients."
            )
            for name, minutes, price in (
                ("Consultation", 30, 2000),
                ("Dental Cleaning", 45, 3500),
                ("Follow-up", 15, 1000),
                ("Massage Therapy", 60, 4000),
            ):
                session.add(
                    Service(
                        business_id=business.id, name=name, duration_minutes=minutes, price=price
                    )
                )
            for question, answer in (
                ("How can I pay?", "By M-Pesa, card or cash."),
                ("Do you take insurance?", "Yes. Bring your insurance card and national ID."),
            ):
                session.add(Faq(business_id=business.id, question=question, answer=answer))
            print(f"Created {business.name}. Sign in as {email}.")
        if number:
            business = await session.get_one(Business, user.business_id)
            number = normalize_phone(number)
            await session.execute(  # A number can only belong to one business.
                update(Business)
                .where(Business.twilio_number == number, Business.id != business.id)
                .values(twilio_number=None)
            )
            business.twilio_number = number
            print(f"Calls to {number} now reach {business.name}.")
        await session.commit()


if __name__ == "__main__":
    asyncio.run(main())
