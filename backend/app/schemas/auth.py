import uuid
from typing import Annotated

from pydantic import AfterValidator, EmailStr, Field

from app.schemas.common import ApiModel, Language, RequestModel, Text120

Email = Annotated[EmailStr, AfterValidator(str.lower)]
NewPassword = Annotated[str, Field(min_length=8, max_length=128)]


class RegisterRequest(RequestModel):
    email: Email
    password: NewPassword
    full_name: Text120
    business_name: Text120


class FirebaseRegisterRequest(RequestModel):
    full_name: Text120
    business_name: Text120


class LoginRequest(RequestModel):
    email: Email
    password: str = Field(max_length=128)


class ForgotPasswordRequest(RequestModel):
    email: Email


class ResetPasswordRequest(RequestModel):
    token: str = Field(max_length=2000)
    password: NewPassword


class RefreshRequest(RequestModel):
    refresh_token: str


class UserUpdate(RequestModel):
    full_name: Text120 | None = None
    language: Language | None = None


class UserOut(ApiModel):
    id: uuid.UUID
    business_id: uuid.UUID
    email: str
    full_name: str
    role: str
    language: Language


class TokenResponse(ApiModel):
    access_token: str
    refresh_token: str
    token_type: str = "bearer"
    expires_in: int
    user: UserOut
