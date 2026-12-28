import pytest

from app.agents.claims import is_false_claim, split_sentences


@pytest.mark.parametrize(
    "sentence",
    [
        "Your dental cleaning is booked for Tuesday 29 December 2026 at 12:00.",
        "Your appointment is confirmed for Tuesday, is that correct?",
        "You're all set, Alex!",
        "I've booked you in for ten.",
        "I have you booked for ten.",
        "Booked!",
        "Your appointment has been successfully cancelled.",
        "It has now been moved to Friday.",
        "Miadi yako imethibitishwa.",
        "Nimekuwekea nafasi saa nne.",
    ],
)
def test_claims_need_a_saved_change(sentence):
    assert is_false_claim(sentence, set())
    assert not is_false_claim(sentence, {"book", "move", "cancel"})


@pytest.mark.parametrize(
    "sentence",
    [
        "That time is already booked.",
        "Tuesday is fully booked, sorry.",
        "It is not booked yet.",
        "It isn't booked yet.",
        "Once it is confirmed, we will text you.",
        "Is that confirmed?",
        "Have you booked with us before?",
        "Shall I get that booked for you?",
        "A consultation on Monday at ten for Amina.",
        "Kusafisha meno ni shilingi elfu tatu na mia tano.",
    ],
)
def test_ordinary_speech_is_left_alone(sentence):
    assert not is_false_claim(sentence, set())


def test_a_booking_does_not_excuse_a_false_cancellation():
    assert is_false_claim("Your appointment is cancelled.", {"book"})


def test_splitting_loses_nothing():
    text = "It is 3.5 hours. Ready? Yes"
    done, rest = split_sentences(text)
    assert done == ["It is 3.5 hours.", " Ready?"] and rest == " Yes"
