import phonenumbers


def normalize_phone(value: str, region: str = "KE") -> str:
    """Return E.164 ("0712 345 678" -> "+254712345678") or raise ValueError."""
    try:
        parsed = phonenumbers.parse(value, region)
    except phonenumbers.NumberParseException as exc:
        raise ValueError("Enter a valid phone number.") from exc
    if not phonenumbers.is_possible_number(parsed):
        raise ValueError("Enter a valid phone number.")
    return phonenumbers.format_number(parsed, phonenumbers.PhoneNumberFormat.E164)


def mask_phone(value: str | None) -> str:
    return f"{value[:5]}***{value[-3:]}" if value and len(value) > 8 else "***"
