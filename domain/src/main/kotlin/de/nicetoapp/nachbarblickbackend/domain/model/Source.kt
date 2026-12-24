package de.nicetoapp.nachbarblickbackend.domain.model

data class Source(
    val id: String,
    val name: String,
    val url: String,
    val license: String,
    /** Credit we have to show */
    val attribution: String,
)
