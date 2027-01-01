package com.lumina.tv.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val headerMetadataPath = Regex("/(?:Items|Users/[^/]+/(?:Views|Items(?:/[^/]+)?))")
private val signedMetadataParameters = setOf("sig", "sign", "signature", "expires", "policy", "key-pair-id", "x-amz-signature", "x-goog-signature")

/** Standard Emby read endpoints accept MediaBrowser Token in X-Emby-Authorization.
 * Keep all opaque/signed/media URLs and unknown compatibility routes byte-for-byte intact.
 */
internal fun metadataHeaderTarget(baseUrl: String, target: String, token: String, withToken: Boolean = true): String {
    if (!withToken || token.isBlank() || !isSameOrigin(baseUrl, target)) return target
    val base = baseUrl.toHttpUrlOrNull() ?: return target
    val url = target.toHttpUrlOrNull() ?: return target
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return target
    val basePath = base.encodedPath.trimEnd('/')
    val path = url.encodedPath
    if (!path.startsWith("$basePath/")) return target
    if (!headerMetadataPath.matches(path.removePrefix(basePath))) return target
    if (url.queryParameterNames.any { it.lowercase() in signedMetadataParameters }) return target
    val keys = url.queryParameterValues("api_key")
    if (keys.isEmpty() || keys.any { it != token }) return target
    return url.newBuilder().removeAllQueryParameters("api_key").build().toString()
}
