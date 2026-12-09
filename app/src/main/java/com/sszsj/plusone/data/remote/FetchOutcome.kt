package com.sszsj.plusone.data.remote

sealed interface FetchOutcome<out T> {
    data class Ok<T>(val value: T, val endpoint: String) : FetchOutcome<T>
    data class NotModified(val endpoint: String, val etag: String?) : FetchOutcome<Nothing>

    /** 全部端点都失败。[detail] 逐条记录端点名与失败原因，直接展示给用户。 */
    data class Failed(val detail: List<String>) : FetchOutcome<Nothing>
}

/**
 * 泛型分支在 `when` 里只能拿到星投影，取不出具体类型；
 * 统一走这两个扩展，避免每个调用点都写一遍 unchecked cast。
 */
inline fun <reified T> FetchOutcome<T>.okValue(): T? = (this as? FetchOutcome.Ok<T>)?.value

fun FetchOutcome<*>.okEndpoint(): String? = (this as? FetchOutcome.Ok<*>)?.endpoint

fun FetchOutcome<*>.failureDetail(): List<String> =
    (this as? FetchOutcome.Failed)?.detail ?: emptyList()
