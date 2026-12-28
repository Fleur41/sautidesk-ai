"""Lines spoken without the model: greetings, and what to say when something is slow or broken."""

PHRASES = {
    "en": {
        "greeting": "Hello, thank you for calling {business}. I'm {agent}, the AI assistant. "
        "How can I help you?",
        "other_language": "For English, press 1.",
        "switched": "Sure, let's continue in English. How can I help?",
        "one_moment": "One moment, please.",
        "repeat": "Sorry, I didn't catch that. Could you say it again?",
        "not_saved": "Just to be clear, that has not been saved yet. Shall I go ahead?",
        "trouble": "Sorry, I'm having trouble right now. Could you say that again?",
        "giving_up": "I'm sorry, something is wrong on our side. "
        "I've asked the team to call you back. Goodbye.",
        "time_limit": "I'm sorry, we've reached the time limit for this call. "
        "Please call again if you need anything else. Goodbye.",
    },
    "sw": {
        "greeting": "Habari, asante kwa kupiga simu {business}. Mimi ni {agent}, msaidizi wa AI. "
        "Naweza kukusaidia vipi?",
        "other_language": "Kwa Kiswahili, bonyeza mbili.",
        "switched": "Sawa, tuendelee kwa Kiswahili. Naweza kukusaidia vipi?",
        "one_moment": "Subiri kidogo, tafadhali.",
        "repeat": "Samahani, sijakusikia vizuri. Unaweza kurudia?",
        "not_saved": "Samahani, hilo bado halijahifadhiwa. Je, niendelee?",
        "trouble": "Samahani, nina tatizo kidogo. Unaweza kurudia tafadhali?",
        "giving_up": "Samahani, kuna tatizo upande wetu. Nimeomba timu ikupigie simu. Kwaheri.",
        "time_limit": "Samahani, muda wa simu hii umeisha. "
        "Tafadhali piga tena ukihitaji msaada zaidi. Kwaheri.",
    },
}
