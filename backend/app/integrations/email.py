"""Sends email through Brevo's web API. Free servers often block the ports that SMTP needs."""

import httpx

from app.core.config import get_settings

URL = "https://api.brevo.com/v3/smtp/email"


async def send_email(to: str, subject: str, text: str) -> None:
    settings = get_settings()
    async with httpx.AsyncClient(timeout=15) as client:
        response = await client.post(
            URL,
            headers={"api-key": settings.brevo_api_key.get_secret_value()},
            json={
                "sender": {"name": "SautiDesk AI", "email": settings.email_from},
                "to": [{"email": to}],
                "subject": subject,
                "textContent": text,
            },
        )
    response.raise_for_status()
