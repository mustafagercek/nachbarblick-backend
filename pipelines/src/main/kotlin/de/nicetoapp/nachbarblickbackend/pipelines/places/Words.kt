package de.nicetoapp.nachbarblickbackend.pipelines.places

internal fun words(pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE)
