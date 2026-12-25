package de.nicetoapp.nachbarblickbackend.pipelines.shared

data class ImportResult(
    val new: Int,
    val changed: Int,
    /** We have it, the source no longer does. Never deleted */
    val missing: Int,
    val notes: List<String> = emptyList(),
    val issues: List<ImportIssue> = emptyList(),
)

/** For a person to look at, e.g. a location that cannot be right */
data class ImportIssue(val externalId: String, val reason: String)

/** The source delivered so little that something must be wrong. Nothing is saved */
class SuspiciousImport(message: String) : RuntimeException(message)
