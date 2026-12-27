package com.openreader.app.data

data class Chapter(
    val title: String,
    val content: String
)

data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val sourceId: String? = null,
    val format: String = "TXT",
    val chapters: List<Chapter> = emptyList(),
    val addedAt: Long = System.currentTimeMillis()
)

enum class SourceType {
    OPDS, RSS, GUTENDEX;

    companion object {
        fun fromValue(value: String): SourceType? =
            values().firstOrNull { it.name.equals(value.trim(), ignoreCase = true) }
    }
}

data class BookSource(
    val id: String,
    val name: String,
    val type: SourceType,
    val url: String,
    val description: String = "",
    val enabled: Boolean = true
)

data class SourceItem(
    val id: String,
    val title: String,
    val author: String = "",
    val summary: String = "",
    val contentUrl: String? = null,
    val format: String = "TXT",
    val inlineText: String? = null
)
