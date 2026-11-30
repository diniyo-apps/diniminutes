package com.diniyo.diniminutes

/** A style of minutes. The sections tell the model what to write and in which order. */
data class Template(
    val id: String,
    val name: String,
    val hint: String,
    val about: String,
    val sections: String,
)

val TEMPLATES = listOf(
    Template(
        "technical", "Technical review", "Systems, decisions, risks",
        "The meeting is a technical discussion (systems, software, integrations, infrastructure, projects).",
        """
SUMMARY (3 to 5 sentences)
KEY POINTS
TECHNICAL DETAILS (systems, components, versions, configurations, environments and numbers mentioned)
DECISIONS
ACTION ITEMS (task - owner if stated - due date if stated - time mark)
RISKS AND BLOCKERS
OPEN QUESTIONS
""".trim(),
    ),
    Template(
        "standup", "Standup", "Done, next, blockers",
        "The meeting is a short team status update.",
        """
SUMMARY (2 sentences)
DONE SINCE LAST TIME
PLANNED NEXT
BLOCKERS
ACTION ITEMS (task - owner if stated - due date if stated - time mark)
""".trim(),
    ),
    Template(
        "client", "Client call", "Requests, commitments, follow-ups",
        "The meeting is a call or discussion with a client or vendor.",
        """
SUMMARY (3 to 5 sentences)
CLIENT REQUESTS AND CONCERNS
COMMITMENTS MADE (who promised what, and by when, if stated)
DECISIONS
ACTION ITEMS (task - owner if stated - due date if stated - time mark)
OPEN QUESTIONS
""".trim(),
    ),
    Template(
        "casual", "Casual chat", "Relaxed notes of a conversation",
        "This is an informal conversation, not a formal meeting. Keep the tone relaxed and natural.",
        """
SUMMARY (3 to 4 sentences)
WHAT WE TALKED ABOUT
IDEAS AND SUGGESTIONS
THINGS TO DO OR REMEMBER
""".trim(),
    ),
    Template(
        "brainstorm", "Brainstorm", "Ideas grouped by theme",
        "This is a brainstorming session. Capture every idea, grouped by theme.",
        """
GOAL (one sentence)
IDEAS BY THEME
BEST IDEAS (those the group liked or chose)
CONCERNS AND OBJECTIONS
NEXT STEPS
""".trim(),
    ),
    Template(
        "personal", "Personal notes", "Your own thoughts, tidied",
        "This is a person speaking their own thoughts aloud as personal notes. Tidy them without changing their meaning.",
        """
SUMMARY (2 to 3 sentences)
MAIN THOUGHTS
IDEAS
THINGS TO DO
""".trim(),
    ),
    Template(
        "quick", "Quick summary", "Short and fast to read",
        "The reader wants a very short summary.",
        """
SUMMARY (5 to 7 sentences)
ACTION ITEMS (task - owner if stated - due date if stated - time mark)
""".trim(),
    ),
)

fun templateById(id: String): Template = TEMPLATES.firstOrNull { it.id == id } ?: TEMPLATES[0]
