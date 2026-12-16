package com.eevdf.capabilities.designsystem.screens

/**
 * What a status mark (the leading circle of a row or of a sheet line) means, so the design system can colour it: green for worked,
 * orange for needs attention, red for failed, blue for an event that is fine. [NONE] draws no colour of its own: the mark keeps the
 * text color, exactly as before. Plain data with no Android types, so screens and their tests can name it.
 */
enum class RowTone { NONE, OK, ATTENTION, PROBLEM, EVENT }
