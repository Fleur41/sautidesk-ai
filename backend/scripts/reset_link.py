"""Print a link with which someone can choose a new password. Works without an email service.

    python -m scripts.reset_link owner@example.com

Anyone with the link can take over the account, so send it only to its owner.
"""

import asyncio
import sys

from sqlalchemy import select

from app.database.session import SessionFactory
from app.models import User
from app.services.auth import RESET_MINUTES, reset_link


async def main() -> None:
    if len(sys.argv) != 2:
        sys.exit("Usage: python -m scripts.reset_link EMAIL")
    email = sys.argv[1].strip().lower()
    async with SessionFactory() as session:
        user = await session.scalar(select(User).where(User.email == email))
    if user is None or user.password_hash is None:
        sys.exit(f"{email} has no account with a password.")
    print(f"This link works once, for {RESET_MINUTES} minutes:\n{reset_link(user)}")


if __name__ == "__main__":
    asyncio.run(main())
