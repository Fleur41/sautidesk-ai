"""Create the demo clinic. Safe to run again: it only refreshes the Twilio number.

DEMO_PASSWORD=... TWILIO_PHONE_NUMBER=+1... python -m scripts.seed
"""

import asyncio
import os
import sys

from sqlalchemy import select

from app.core.phone import normalize_phone
from app.database.session import SessionFactory
from app.models import AgentConfig, Business, Faq, Service, User
from app.services.auth import create_account

EMAIL = os.environ.get("DEMO_EMAIL", "demo@sautidesk.example")


async def main() -> None:
    password = os.environ.get("DEMO_PASSWORD", "")
    number = os.environ.get("TWILIO_PHONE_NUMBER", "")
    async with SessionFactory() as session:
        user = await session.scalar(select(User).where(User.email == EMAIL))
        if user is None:
            if len(password) < 8:
                sys.exit("Set DEMO_PASSWORD to at least 8 characters.")
            user = await create_account(
                session,
                email=EMAIL,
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
            print(f"Created {business.name}. Sign in as {EMAIL}.")
        if number:
            business = await session.get_one(Business, user.business_id)
            business.twilio_number = normalize_phone(number)
            print(f"Calls to {business.twilio_number} now reach {business.name}.")
        await session.commit()


if __name__ == "__main__":
    asyncio.run(main())
