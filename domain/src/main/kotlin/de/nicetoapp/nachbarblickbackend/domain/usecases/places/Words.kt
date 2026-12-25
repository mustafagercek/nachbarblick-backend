package de.nicetoapp.nachbarblickbackend.domain.usecases.places

internal fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
