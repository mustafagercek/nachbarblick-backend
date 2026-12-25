package de.nicetoapp.nachbarblickbackend.pipelines.places.steps

internal fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
