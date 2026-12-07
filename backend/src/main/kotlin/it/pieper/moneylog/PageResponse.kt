package it.pieper.moneylog

/** One page of a longer list, with how many there are in all. */
data class PageResponse<T>(
    val items: List<T>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
)
