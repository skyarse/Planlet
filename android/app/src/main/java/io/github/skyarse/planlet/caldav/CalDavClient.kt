package io.github.skyarse.planlet.caldav

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class RemoteProject(
    val calendarUrl: String,
    val name: String,
    val description: String,
    val emoji: String,
    val colorHex: String,
    val syncToken: String
)

data class RemoteResource(
    val icalUrl: String,
    val etag: String,
    val vtodoContent: String
)

data class EtagEntry(
    val icalUrl: String,
    val etag: String
)

data class SyncCollectionDelta(
    val updatedUrls: List<EtagEntry>,
    val deletedUrls: List<String>,
    val newSyncToken: String?
)

data class CalDavDiscoveryResult(
    val resolvedServerUrl: String,
    val principalUrl: String,
    val calendarHomeUrl: String,
    val displayName: String
)

class CalDavHttpException(val statusCode: Int, message: String) : IOException(message)

class CalDavClient(
    private val serverUrl: String,
    username: String,
    password: String,
    http: OkHttpClient = defaultClient()
) {
    private val http = http.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val auth = DavAuthSession(username, password)

    fun discover(): CalDavDiscoveryResult {
        val startUrl = validateHttpsUrl(serverUrl)
        val resolvedBase = resolveWellKnown(startUrl)
        val principal = fetchPrincipalUrl(resolvedBase)
            ?: throw IOException("Could not discover CalDAV principal at $resolvedBase")
        val calendarHome = fetchCalendarHome(principal)
            ?: throw IOException("Could not discover calendar-home-set at $principal")
        val displayName = fetchUserDisplayName(principal) ?: ""
        return CalDavDiscoveryResult(
            resolvedServerUrl = resolvedBase,
            principalUrl = principal,
            calendarHomeUrl = calendarHome,
            displayName = displayName
        )
    }

    fun fetchProjects(calendarHomeUrl: String, listedUrls: MutableSet<String>? = null): List<RemoteProject> {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:" xmlns:ical="http://apple.com/ns/ical/" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:prop>
                <d:resourcetype/>
                <d:displayname/>
                <d:sync-token/>
                <ical:calendar-color/>
                <cal:calendar-description/>
                <cal:supported-calendar-component-set/>
              </d:prop>
            </d:propfind>
        """.trimIndent()
        val resp = send("PROPFIND", calendarHomeUrl, xml, XML_MEDIA, depth = "1")
        if (resp.code !in listOf(200, 207)) {
            throw CalDavHttpException(resp.code, "PROPFIND projects failed (HTTP ${resp.code})")
        }
        val homeCanon = DavXml.canonicalizeUrl(calendarHomeUrl, trailingSlash = true)
        val ms = DavXml.parseMultiStatus(resp.body)
        val projects = mutableListOf<RemoteProject>()
        for (r in ms.responses) {
            val absUrl = DavXml.resolveSafeUrl(calendarHomeUrl, r.href)
            if (DavXml.canonicalizeUrl(absUrl, trailingSlash = true) == homeCanon) continue
            if (r.propstats.any { it.statusCode == 200 && it.isDeletedCalendar }) continue
            listedUrls?.add(DavXml.canonicalizeUrl(absUrl, trailingSlash = true))
            if (r.statusCode >= 400 || r.propstats.any { it.statusCode !in setOf(200, 404) }) continue
            if (r.propstats.any { it.statusCode == 200 && it.hasComponentSet && !it.supportsVtodo }) continue
            if ("deck--board" in absUrl.lowercase(Locale.US)) continue
            for (ps in r.propstats) {
                if (ps.statusCode != 200) continue
                if (ps.isDeletedCalendar) continue
                if (!ps.isCalendar || !ps.supportsVtodo) continue
                val rawDesc = ps.calendarDescription ?: ""
                val (emoji, cleanDesc) = VtodoCodec.extractLeadingEmoji(rawDesc)
                projects.add(
                    RemoteProject(
                        calendarUrl = DavXml.canonicalizeUrl(absUrl, trailingSlash = true),
                        name = (ps.displayName ?: "").ifBlank { "Tasks" },
                        description = cleanDesc,
                        emoji = emoji,
                        colorHex = normalizeColorHex(ps.calendarColor),
                        syncToken = ps.syncToken ?: ""
                    )
                )
            }
        }
        return projects
    }

    fun fetchProjectSyncToken(calendarUrl: String): String {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:sync-token/>
              </d:prop>
            </d:propfind>
        """.trimIndent()
        val resp = send("PROPFIND", calendarUrl, xml, XML_MEDIA, depth = "0")
        if (resp.code !in listOf(200, 207)) return ""
        val ms = DavXml.parseMultiStatus(resp.body)
        for (r in ms.responses) {
            for (ps in r.propstats) {
                if (ps.statusCode == 200 && !ps.syncToken.isNullOrBlank()) {
                    return ps.syncToken
                }
            }
        }
        return ""
    }

    fun fetchAllVtodos(calendarUrl: String): List<RemoteResource> {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <cal:calendar-query xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:prop>
                <d:getetag/>
                <cal:calendar-data/>
              </d:prop>
              <cal:filter>
                <cal:comp-filter name="VCALENDAR">
                  <cal:comp-filter name="VTODO"/>
                </cal:comp-filter>
              </cal:filter>
            </cal:calendar-query>
        """.trimIndent()
        val resp = send("REPORT", calendarUrl, xml, XML_MEDIA, depth = "1")
        if (resp.code !in listOf(200, 207)) {
            throw CalDavHttpException(resp.code, "REPORT VTODOs failed (HTTP ${resp.code})")
        }
        val colCanon = DavXml.canonicalizeUrl(calendarUrl, trailingSlash = true)
        val ms = DavXml.parseMultiStatus(resp.body)
        val out = mutableListOf<RemoteResource>()
        for (r in ms.responses) {
            val absUrl = DavXml.resolveSafeUrl(calendarUrl, r.href)
            if (DavXml.canonicalizeUrl(absUrl, trailingSlash = true) == colCanon) continue
            for (ps in r.propstats) {
                if (ps.statusCode != 200) continue
                val data = ps.calendarData ?: continue
                if (data.isBlank()) continue
                out.add(RemoteResource(icalUrl = absUrl, etag = ps.etag ?: "", vtodoContent = data))
            }
        }
        return out
    }

    fun fetchEtagMap(calendarUrl: String): List<EtagEntry> {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <cal:calendar-query xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:prop>
                <d:getetag/>
              </d:prop>
              <cal:filter>
                <cal:comp-filter name="VCALENDAR">
                  <cal:comp-filter name="VTODO"/>
                </cal:comp-filter>
              </cal:filter>
            </cal:calendar-query>
        """.trimIndent()
        val resp = send("REPORT", calendarUrl, xml, XML_MEDIA, depth = "1")
        if (resp.code !in listOf(200, 207)) {
            throw CalDavHttpException(resp.code, "REPORT ETags failed (HTTP ${resp.code})")
        }
        val colCanon = DavXml.canonicalizeUrl(calendarUrl, trailingSlash = true)
        val ms = DavXml.parseMultiStatus(resp.body)
        val out = mutableListOf<EtagEntry>()
        for (r in ms.responses) {
            val absUrl = DavXml.resolveSafeUrl(calendarUrl, r.href)
            if (DavXml.canonicalizeUrl(absUrl, trailingSlash = true) == colCanon) continue
            val ok = r.propstats.firstOrNull { it.statusCode == 200 }
                ?: throw IOException("Incomplete ETag listing")
            out.add(EtagEntry(icalUrl = absUrl, etag = ok.etag ?: ""))
        }
        return out
    }

    fun syncCollection(calendarUrl: String, syncToken: String): SyncCollectionDelta {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:sync-collection xmlns:d="DAV:">
              <d:sync-token>${DavXml.escapeXml(syncToken)}</d:sync-token>
              <d:sync-level>1</d:sync-level>
              <d:prop>
                <d:getetag/>
                <d:getcontenttype/>
              </d:prop>
            </d:sync-collection>
        """.trimIndent()
        val resp = send("REPORT", calendarUrl, xml, XML_MEDIA, depth = "1")
        if (resp.code !in listOf(200, 207)) {
            throw CalDavHttpException(resp.code, "sync-collection failed (HTTP ${resp.code})")
        }
        val colCanon = DavXml.canonicalizeUrl(calendarUrl, trailingSlash = true)
        val ms = DavXml.parseMultiStatus(resp.body)
        val updated = mutableListOf<EtagEntry>()
        val deleted = mutableListOf<String>()
        for (r in ms.responses) {
            val absUrl = DavXml.resolveSafeUrl(calendarUrl, r.href)
            if (DavXml.canonicalizeUrl(absUrl, trailingSlash = true) == colCanon) continue
            if (r.statusCode == 404 && r.propstats.isEmpty()) {
                deleted.add(absUrl)
                continue
            }
            if (r.propstats.none { it.statusCode == 200 }) throw IOException("Incomplete sync delta")
            for (ps in r.propstats) {
                if (ps.statusCode != 200) continue
                val ct = ps.contentType?.lowercase(Locale.US) ?: ""
                val hasComp = ct.contains("component")
                val isVtodo = ct.contains("vtodo")
                if (!hasComp || isVtodo) {
                    updated.add(EtagEntry(icalUrl = absUrl, etag = ps.etag ?: ""))
                }
            }
        }
        return SyncCollectionDelta(
            updatedUrls = updated,
            deletedUrls = deleted,
            newSyncToken = ms.syncToken
        )
    }

    fun getVtodo(url: String): RemoteResource {
        val resp = send("GET", url)
        if (resp.code != 200) {
            throw CalDavHttpException(resp.code, "GET VTODO failed (HTTP ${resp.code})")
        }
        return RemoteResource(icalUrl = url, etag = resp.etag, vtodoContent = resp.body)
    }

    internal data class TaskUpload(val body: String, val etag: String, val merged: VtodoTaskInput? = null)

    // Null means the caller must keep the local operation queued for conflict resolution.
    internal fun putTask(url: String, input: VtodoTaskInput, etag: String): TaskUpload? {
        val body = VtodoCodec.serializeTask(input)
        try {
            return TaskUpload(body, putVtodo(url, body, etag))
        } catch (e: CalDavHttpException) {
            if (e.statusCode != 412) throw e
        }
        val remote = try {
            getVtodo(url)
        } catch (e: CalDavHttpException) {
            if (e.statusCode == 404 || e.statusCode == 410) return null
            throw e
        }
        if (remote.etag.isBlank()) return null
        val merged = VtodoCodec.mergeTask(input, remote.vtodoContent) ?: return null
        val mergedBody = VtodoCodec.serializeTask(merged)
        return TaskUpload(mergedBody, putVtodo(url, mergedBody, remote.etag), merged)
    }

    fun putVtodo(url: String, vtodoBody: String, ifMatchEtag: String? = null): String {
        val extra = mutableMapOf<String, String>()
        val norm = DavXml.normalizeEtag(ifMatchEtag)
        if (norm.isNotEmpty()) {
            extra["If-Match"] = norm
        } else {
            extra["If-None-Match"] = "*"
        }
        val resp = send("PUT", url, vtodoBody, ICAL_MEDIA, extraHeaders = extra)
        if (resp.code !in listOf(200, 201, 204)) {
            throw CalDavHttpException(resp.code, "PUT VTODO failed (HTTP ${resp.code})")
        }
        if (resp.etag.isNotEmpty()) return resp.etag
        return resolveEtagViaHead(url)
    }

    fun deleteResource(url: String, ifMatchEtag: String? = null) {
        val extra = mutableMapOf<String, String>()
        val norm = DavXml.normalizeEtag(ifMatchEtag)
        if (norm.isNotEmpty()) {
            extra["If-Match"] = norm
        }
        val resp = send("DELETE", url, extraHeaders = extra)
        if (resp.code == 207) validateWriteStatus("DELETE", resp.body)
        if (resp.code !in listOf(200, 204, 207, 404)) {
            throw CalDavHttpException(resp.code, "DELETE failed (HTTP ${resp.code})")
        }
    }

    // A missing validator cannot authorize removal of whatever is now at this URL.
    internal fun deleteVtodo(url: String, etag: String): Boolean {
        val version = DavXml.normalizeEtag(etag)
        if (version.isBlank() || version == "*") return false
        return try {
            deleteResource(url, version)
            true
        } catch (e: CalDavHttpException) {
            when (e.statusCode) {
                410 -> true
                412 -> false
                else -> throw e
            }
        }
    }

    fun moveVtodo(sourceUrl: String, destinationUrl: String, fallbackBody: String, etag: String): String {
        DavXml.resolveSafeUrl(validateHttpsUrl(serverUrl), validateHttpsUrl(destinationUrl))
        val version = DavXml.normalizeEtag(etag)
        if (version.isBlank() || version == "*") throw CalDavHttpException(412, "Missing MOVE source ETag")
        val resp = send(
            "MOVE",
            sourceUrl,
            extraHeaders = mapOf("Destination" to destinationUrl, "Overwrite" to "F", "If-Match" to version)
        )
        if (resp.code in listOf(201, 204)) {
            return resp.etag.ifEmpty { resolveEtagViaHead(destinationUrl) }
        }
        if (resp.code in listOf(405, 501, 502)) {
            val newEtag = putVtodo(destinationUrl, fallbackBody, ifMatchEtag = null)
            deleteResource(sourceUrl, version)
            return newEtag
        }
        throw CalDavHttpException(resp.code, "MOVE failed (HTTP ${resp.code})")
    }

    fun createProject(
        calendarHomeUrl: String,
        slug: String,
        name: String,
        emoji: String,
        description: String,
        colorHex: String
    ): String {
        val cleanHome = DavXml.canonicalizeUrl(calendarHomeUrl, trailingSlash = true)
        val calUrl = "${cleanHome}${slug.trim('/')}/"
        val calDesc = VtodoCodec.formatCaldavDescription(emoji, description)
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:mkcol xmlns:d="DAV:" xmlns:ical="http://apple.com/ns/ical/" xmlns:oc="http://owncloud.org/ns" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:set>
                <d:prop>
                  <d:resourcetype>
                    <d:collection/>
                    <cal:calendar/>
                  </d:resourcetype>
                  <d:displayname>${DavXml.escapeXml(name)}</d:displayname>
                  <ical:calendar-color>${DavXml.escapeXml(colorHex)}</ical:calendar-color>
                  <cal:calendar-description>${DavXml.escapeXml(calDesc)}</cal:calendar-description>
                  <oc:calendar-enabled>1</oc:calendar-enabled>
                  <cal:supported-calendar-component-set>
                    <cal:comp name="VTODO"/>
                  </cal:supported-calendar-component-set>
                </d:prop>
              </d:set>
            </d:mkcol>
        """.trimIndent()
        val resp = send("MKCOL", calUrl, xml, XML_MEDIA)
        if (resp.code !in listOf(200, 201)) {
            throw CalDavHttpException(resp.code, "MKCOL project failed (HTTP ${resp.code})")
        }
        return calUrl
    }

    fun updateProject(
        calendarUrl: String,
        name: String,
        emoji: String,
        description: String,
        colorHex: String
    ) {
        val calDesc = VtodoCodec.formatCaldavDescription(emoji, description)
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propertyupdate xmlns:d="DAV:" xmlns:ical="http://apple.com/ns/ical/" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:set>
                <d:prop>
                  <d:displayname>${DavXml.escapeXml(name)}</d:displayname>
                  <ical:calendar-color>${DavXml.escapeXml(colorHex)}</ical:calendar-color>
                  <cal:calendar-description>${DavXml.escapeXml(calDesc)}</cal:calendar-description>
                </d:prop>
              </d:set>
            </d:propertyupdate>
        """.trimIndent()
        val resp = send("PROPPATCH", calendarUrl, xml, XML_MEDIA)
        if (resp.code == 207) validateWriteStatus("PROPPATCH", resp.body)
        if (resp.code !in listOf(200, 204, 207)) {
            throw CalDavHttpException(resp.code, "PROPPATCH project failed (HTTP ${resp.code})")
        }
    }

    private fun validateWriteStatus(method: String, xml: String) {
        val responses = DavXml.parseMultiStatus(xml).responses
        if (responses.isEmpty()) throw IOException("Empty $method result")
        for (resource in responses) {
            val codes = resource.propstats.map { it.statusCode } + listOfNotNull(resource.statusCode.takeIf { it != 0 })
            if (codes.isEmpty()) throw IOException("Missing $method status")
            val failure = codes.firstOrNull { it !in 200..299 } ?: continue
            throw CalDavHttpException(failure, "$method failed (HTTP $failure)")
        }
    }

    private fun resolveEtagViaHead(url: String): String {
        return try {
            val head = send("HEAD", url)
            if (head.code in listOf(200, 204)) head.etag else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun resolveWellKnown(baseUrl: String): String {
        return try {
            val uri = URI(baseUrl)
            if ((uri.rawPath ?: "").length > 1) {
                // User already supplied an explicit DAV path (e.g. /dav.php/ or /remote.php/dav)
                val probe = tryPropfindPrincipal(baseUrl)
                if (probe != null) return baseUrl
            }
            val wellKnown = uri.resolve("/.well-known/caldav").toASCIIString()
            val req = Request.Builder()
                .url(wellKnown)
                .get()
                .header("User-Agent", USER_AGENT)
                .build()
            http.newCall(req).execute().use { res ->
                if (res.code in listOf(301, 302, 307, 308)) {
                    val loc = res.header("Location")
                    if (!loc.isNullOrBlank()) {
                        return DavXml.resolveSafeUrl(wellKnown, loc)
                    }
                }
            }
            baseUrl
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            baseUrl
        }
    }

    private fun tryPropfindPrincipal(url: String): String? = try {
        fetchPrincipalUrl(url)
    } catch (_: Exception) {
        null
    }

    private fun fetchPrincipalUrl(url: String): String? {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop><d:current-user-principal/></d:prop>
            </d:propfind>
        """.trimIndent()
        val resp = send("PROPFIND", url, xml, XML_MEDIA, depth = "0")
        if (resp.code == 401 || resp.code == 403) {
            throw CalDavHttpException(resp.code, "Authentication failed (HTTP ${resp.code})")
        }
        if (resp.code !in listOf(200, 207)) return null
        val ms = DavXml.parseMultiStatus(resp.body)
        for (r in ms.responses) {
            for (ps in r.propstats) {
                val href = ps.currentUserPrincipalHref
                if (!href.isNullOrBlank()) {
                    return DavXml.resolveSafeUrl(url, href)
                }
            }
        }
        return null
    }

    private fun fetchCalendarHome(principalUrl: String): String? {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav">
              <d:prop><cal:calendar-home-set/></d:prop>
            </d:propfind>
        """.trimIndent()
        val resp = send("PROPFIND", principalUrl, xml, XML_MEDIA, depth = "0")
        if (resp.code !in listOf(200, 207)) {
            throw CalDavHttpException(resp.code, "PROPFIND calendar-home-set failed (HTTP ${resp.code})")
        }
        val ms = DavXml.parseMultiStatus(resp.body)
        for (r in ms.responses) {
            for (ps in r.propstats) {
                val href = ps.calendarHomeSetHref
                if (!href.isNullOrBlank()) {
                    return DavXml.resolveSafeUrl(principalUrl, href)
                }
            }
        }
        return null
    }

    fun fetchAccountLabel(): String? = try {
        val startUrl = validateHttpsUrl(serverUrl)
        val principal = fetchPrincipalUrl(startUrl) ?: return null
        fetchUserDisplayName(principal)
    } catch (_: Exception) {
        null
    }

    private fun fetchUserDisplayName(principalUrl: String): String? {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns">
              <d:prop>
                <d:displayname/>
                <s:email-address/>
              </d:prop>
            </d:propfind>
        """.trimIndent()
        return try {
            val resp = send("PROPFIND", principalUrl, xml, XML_MEDIA, depth = "0")
            if (resp.code !in listOf(200, 207)) return null
            val ms = DavXml.parseMultiStatus(resp.body)
            val propstats = ms.responses.flatMap { it.propstats }.filter { it.statusCode == 200 }
            val email = propstats.firstOrNull { !it.emailAddress.isNullOrBlank() }?.emailAddress
            if (!email.isNullOrBlank()) return email
            propstats.firstOrNull { !it.displayName.isNullOrBlank() }?.displayName
        } catch (_: Exception) {
            null
        }
    }

    private data class RawHttpResponse(
        val code: Int,
        val body: String,
        val etag: String,
        val wwwAuthenticate: List<String>
    )

    private fun send(
        method: String,
        url: String,
        body: String? = null,
        mediaType: String? = null,
        depth: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ): RawHttpResponse {
        val targetUrl = DavXml.resolveSafeUrl(validateHttpsUrl(serverUrl), validateHttpsUrl(url))
        val firstAuth = auth.initialHeader(method, targetUrl)
        val first = executeOnce(method, targetUrl, body, mediaType, depth, extraHeaders, firstAuth)
        if (first.code != 401 || first.wwwAuthenticate.isEmpty()) {
            return first
        }
        val retryAuth = auth.respondToChallenge(first.wwwAuthenticate, method, targetUrl)
            ?: return first
        return executeOnce(method, targetUrl, body, mediaType, depth, extraHeaders, retryAuth)
    }

    private fun executeOnce(
        method: String,
        url: String,
        body: String?,
        mediaType: String?,
        depth: String?,
        extraHeaders: Map<String, String>,
        authorization: String?
    ): RawHttpResponse {
        val reqBody: RequestBody? = when {
            body != null -> body.toRequestBody((mediaType ?: XML_MEDIA).toMediaType())
            method in listOf("PUT", "POST", "PROPFIND", "REPORT", "PROPPATCH", "MKCOL") ->
                "".toRequestBody((mediaType ?: XML_MEDIA).toMediaType())
            else -> null
        }
        val builder = Request.Builder()
            .url(url)
            .method(method, reqBody)
            .header("User-Agent", USER_AGENT)
        if (depth != null) {
            builder.header("Depth", depth)
        }
        if (authorization != null) {
            builder.header("Authorization", authorization)
        }
        for ((k, v) in extraHeaders) {
            builder.header(k, v)
        }
        http.newCall(builder.build()).execute().use { res ->
            val rawBody = res.body.string()
            return RawHttpResponse(
                code = res.code,
                body = rawBody,
                etag = DavXml.normalizeEtag(res.header("ETag")),
                wwwAuthenticate = res.headers("WWW-Authenticate")
            )
        }
    }

    companion object {
        private const val USER_AGENT = "Planlet-Android/5.2.0"
        private const val XML_MEDIA = "application/xml; charset=utf-8"
        private const val ICAL_MEDIA = "text/calendar; charset=utf-8"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun validateHttpsUrl(raw: String): String {
            var trimmed = raw.trim()
            if (trimmed.isEmpty()) throw IllegalArgumentException("Server URL is empty")
            if (!trimmed.contains("://")) {
                trimmed = "https://$trimmed"
            }
            val uri = URI(trimmed)
            if (!uri.scheme.equals("https", ignoreCase = true)) {
                throw IllegalArgumentException("Only HTTPS CalDAV servers are supported")
            }
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null) {
                throw IllegalArgumentException("Invalid server URL")
            }
            return uri.toASCIIString()
        }

        private fun normalizeColorHex(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val clean = raw.trim()
            if (!clean.startsWith("#")) return ""
            return when (clean.length) {
                7 -> clean.uppercase(Locale.US)
                9 -> clean.substring(0, 7).uppercase(Locale.US) // Strip trailing alpha from #RRGGBBAA
                else -> ""
            }
        }
    }
}
