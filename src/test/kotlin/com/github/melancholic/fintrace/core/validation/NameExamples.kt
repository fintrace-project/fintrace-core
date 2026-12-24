package com.github.melancholic.fintrace.core.validation

/** The examples of design-decisions §4.13.2, shared by every resource that takes a name. */
object NameExamples {
    val ACCEPTED = listOf(
        "Dr. Smith",
        "A/C",
        "50% off",
        "Мои деньги",
        "Cafe\u0301",
        "Vacation \uD83C\uDFD6\uFE0F",
        "\uD83C\uDDE9\uD83C\uDDEA",
        "Счёт №1",
        "trail ",
        "=SUM(A1)",
    )

    val REFUSED = listOf(
        "a\u00A0b",
        " leading",
        "\u0301mark",
        "tab\there",
        "bidi\u202Eabc",
        "a\u200Cb",
        "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67",
    )

    // 60 code points in 61 UTF-16 units
    val LONGEST = "a".repeat(59) + "\uD83C\uDFD6"
    val TOO_LONG = "a".repeat(60) + "\uD83C\uDFD6"
}
