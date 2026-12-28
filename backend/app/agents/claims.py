"""Stops the agent telling a caller that something was booked, moved or cancelled when it was not.

The prompt already forbids it, but a model can still say it. Each sentence is checked here before it
is spoken, against what the tools really saved during this call.
"""

import re

# Which saved changes make each kind of statement true.
BOOKED = {"book", "move"}
MOVED = {"move"}
CANCELLED = {"cancel"}
ANY = BOOKED | CANCELLED

_SAID = (
    r"(?:^|\b(?:is|are|was|were|been|has|have|got|i|we|got you|have you)\s+|['’](?:s|re|ve)\s+)"
    r"(?:(?:now|all|been|just|both|successfully|officially)\s+){0,3}"
)
CLAIMS = [
    (re.compile(_SAID + r"(?:booked|scheduled|reserved|set)\b", re.I), BOOKED),
    (re.compile(_SAID + r"confirmed\b", re.I), ANY),
    (re.compile(_SAID + r"(?:moved|rescheduled|changed)\b", re.I), MOVED),
    (re.compile(_SAID + r"cancell?ed\b", re.I), CANCELLED),
    (
        re.compile(r"\b(?:imewekwa|nimeweka|nimekuwekea|umewekewa|imepangwa|nimepanga)\b", re.I),
        BOOKED,
    ),
    (re.compile(r"\b(?:umepangiwa|nimekupangia|imehifadhiwa|nimehifadhi)\b", re.I), BOOKED),
    (re.compile(r"\b(?:imethibitishwa|nimethibitisha)\b", re.I), ANY),
    (re.compile(r"\b(?:imehamishwa|nimehamisha|imebadilishwa|nimebadilisha)\b", re.I), MOVED),
    (re.compile(r"\b(?:imefutwa|nimefuta|imeghairiwa|nimeghairi)\b", re.I), CANCELLED),
]
# Before the verb, these make it something other than a claim: "that time is already booked".
NOT_A_CLAIM = re.compile(
    r"\b(?:not|never|nothing|no|already|fully|once|when|if|until|unless|before|after|will|can|could"
    r"|would|kama|ikiwa|tayari|bado)\b|n['’]t\b",
    re.I,
)
QUESTION = re.compile(
    r"^(?:is|are|was|were|has|have|do|does|did|shall|should|can|could|would|what|which|when|who|je)\b",
    re.I,
)
SENTENCE_END = re.compile(r"[.!?]+(?=\s|$)|\n")


def is_false_claim(sentence: str, saved: set[str]) -> bool:
    sentence = sentence.strip()
    if sentence.endswith("?") and QUESTION.match(sentence):
        return False
    return any(
        not (saved & needed) and not NOT_A_CLAIM.search(sentence[: match.end()])
        for pattern, needed in CLAIMS
        for match in pattern.finditer(sentence)
    )


def split_sentences(text: str) -> tuple[list[str], str]:
    """Return the finished sentences and the unfinished rest. Joined together they equal `text`."""
    done, start = [], 0
    for match in SENTENCE_END.finditer(text):
        done.append(text[start : match.end()])
        start = match.end()
    return done, text[start:]
