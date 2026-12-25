package de.nicetoapp.nachbarblickbackend.domain.usecases.refining

internal fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
