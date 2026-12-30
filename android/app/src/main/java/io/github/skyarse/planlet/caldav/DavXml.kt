package io.github.skyarse.planlet.caldav

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.EntityResolver
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

data class DavPropstat(
    val statusCode: Int,
    val displayName: String?,
    val emailAddress: String?,
    val calendarColor: String?,
    val calendarDescription: String?,
    val syncToken: String?,
    val etag: String?,
    val contentType: String?,
    val calendarData: String?,
    val isCalendar: Boolean,
    val supportsVtodo: Boolean,
    val hasComponentSet: Boolean = false,
    val isDeletedCalendar: Boolean,
    val currentUserPrincipalHref: String?,
    val calendarHomeSetHref: String?
)

data class DavResponse(
    val href: String,
    val statusCode: Int,
    val propstats: List<DavPropstat>
)

data class DavMultiStatus(
    val responses: List<DavResponse>,
    val syncToken: String?
)

object DavXml {
    private const val MAX_XML_CHARS = 12 * 1024 * 1024

    fun parseMultiStatus(xml: String): DavMultiStatus {
        val doc = parseDocument(xml)
        require(localName(doc.documentElement).equals("multistatus", ignoreCase = true)) { "Invalid DAV listing" }
        val responses = mutableListOf<DavResponse>()
        val responseNodes = doc.getElementsByTagNameNS("*", "response")
        for (i in 0 until responseNodes.length) {
            val el = responseNodes.item(i) as? Element ?: continue
            val href = requireNotNull(directChildText(el, "href")?.trim()?.takeIf { it.isNotEmpty() })
            val topStatus = parseHttpStatusCode(directChildText(el, "status"))
            val propstats = mutableListOf<DavPropstat>()
            val children = el.childNodes
            for (j in 0 until children.length) {
                val child = children.item(j) as? Element ?: continue
                if (!localName(child).equals("propstat", ignoreCase = true)) continue
                val psStatus = parseHttpStatusCode(directChildText(child, "status"))
                val prop = directChildElement(child, "prop")
                if (prop == null) {
                    propstats.add(emptyPropstat(psStatus))
                    continue
                }
                val resourcetype = directChildElement(prop, "resourcetype")
                val supportedSet = directChildElement(prop, "supported-calendar-component-set")
                val principal = directChildElement(prop, "current-user-principal")
                val homeSet = directChildElement(prop, "calendar-home-set")

                val isCalendar = resourcetype != null && hasDescendant(resourcetype, "calendar")
                val isDeleted = resourcetype != null && hasDescendant(resourcetype, "deleted-calendar")
                val supportsVtodo = supportedSet == null || hasVtodoComp(supportedSet)
                propstats.add(
                    DavPropstat(
                        statusCode = psStatus,
                        displayName = directChildText(prop, "displayname")?.trim(),
                        emailAddress = directChildText(prop, "email-address")?.trim(),
                        calendarColor = directChildText(prop, "calendar-color")?.trim(),
                        calendarDescription = directChildText(prop, "calendar-description")?.trim(),
                        syncToken = directChildText(prop, "sync-token")?.trim(),
                        etag = normalizeEtag(directChildText(prop, "getetag")),
                        contentType = directChildText(prop, "getcontenttype")?.trim(),
                        calendarData = directChildText(prop, "calendar-data"),
                        isCalendar = isCalendar,
                        supportsVtodo = supportsVtodo,
                        hasComponentSet = supportedSet != null,
                        isDeletedCalendar = isDeleted,
                        currentUserPrincipalHref = principal?.let { firstDescendantText(it, "href")?.trim() },
                        calendarHomeSetHref = homeSet?.let { firstDescendantText(it, "href")?.trim() }
                    )
                )
            }
            responses.add(DavResponse(href = href, statusCode = topStatus, propstats = propstats))
        }
        val rootSyncToken = directChildText(doc.documentElement, "sync-token")?.trim()
        return DavMultiStatus(responses = responses, syncToken = rootSyncToken)
    }

    fun normalizeEtag(etag: String?): String {
        if (etag.isNullOrBlank()) return ""
        var s = etag.trim()
        if (s.startsWith("W/", ignoreCase = true)) {
            s = s.substring(2).trim()
        }
        return s
    }

    fun resolveSafeUrl(baseUrl: String, href: String): String {
        val base = URI(baseUrl)
        val resolved = base.resolve(href.trim())
        if (!sameOrigin(base, resolved)) {
            throw SecurityException("Refusing cross-origin WebDAV href: ${resolved.host}")
        }
        return resolved.toASCIIString()
    }

    fun canonicalizeUrl(url: String, trailingSlash: Boolean = false): String {
        val uri = URI(url.trim())
        val scheme = (uri.scheme ?: "https").lowercase(Locale.US)
        val host = (uri.host ?: "").lowercase(Locale.US)
        val port = when {
            uri.port == -1 -> ""
            scheme == "https" && uri.port == 443 -> ""
            scheme == "http" && uri.port == 80 -> ""
            else -> ":${uri.port}"
        }
        var path = (uri.rawPath ?: "/").replace(Regex("/+"), "/")
        if (trailingSlash && !path.endsWith("/")) path += "/"
        if (!trailingSlash && path.length > 1 && path.endsWith("/")) path = path.dropLast(1)
        val query = uri.rawQuery?.let { "?$it" } ?: ""
        return "$scheme://$host$port$path$query"
    }

    fun sameOrigin(a: URI, b: URI): Boolean {
        val schemeA = (a.scheme ?: "").lowercase(Locale.US)
        val schemeB = (b.scheme ?: "").lowercase(Locale.US)
        val hostA = (a.host ?: "").lowercase(Locale.US)
        val hostB = (b.host ?: "").lowercase(Locale.US)
        return schemeA == schemeB && hostA == hostB && effectivePort(a) == effectivePort(b)
    }

    fun escapeXml(text: String): String {
        val sb = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun effectivePort(uri: URI): Int = when {
        uri.port != -1 -> uri.port
        uri.scheme.equals("https", ignoreCase = true) -> 443
        uri.scheme.equals("http", ignoreCase = true) -> 80
        else -> -1
    }

    private fun parseDocument(xml: String): Document =
        parseDocumentWithFactory(xml, DocumentBuilderFactory.newInstance())

    internal fun parseDocumentWithFactory(xml: String, factory: DocumentBuilderFactory): Document {
        if (xml.length > MAX_XML_CHARS) {
            throw IllegalArgumentException("CalDAV XML response exceeds size limit")
        }
        if (xml.uppercase(Locale.US).contains("<!DOCTYPE")) {
            throw SecurityException("Rejected XML containing DOCTYPE declaration")
        }
        factory.isNamespaceAware = true
        try {
            // Android's Harmony DOM factory throws UnsupportedOperationException("This parser does not support specification \"Unknown\" version \"0.0\"") here because it has no XInclude support.
            factory.isXIncludeAware = false
        } catch (_: UnsupportedOperationException) {
            // Parser does not support XInclude at all.
        }
        try {
            factory.isExpandEntityReferences = false
        } catch (_: UnsupportedOperationException) {
            // Ignore if unsupported by platform parser.
        }
        trySetFeature(factory, "http://apache.org/xml/features/disallow-doctype-decl", true)
        trySetFeature(factory, "http://xml.org/sax/features/external-general-entities", false)
        trySetFeature(factory, "http://xml.org/sax/features/external-parameter-entities", false)
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver(EntityResolver { _, _ ->
            throw SecurityException("External XML entities are forbidden")
        })
        return builder.parse(InputSource(StringReader(xml)))
    }

    private fun trySetFeature(factory: DocumentBuilderFactory, feature: String, value: Boolean) {
        try {
            factory.setFeature(feature, value)
        } catch (_: Exception) {
            // Android's Expat/Harmony DOM factory may ignore Xerces-specific features; DOCTYPE guard still enforces XXE protection.
        }
    }

    private fun localName(el: Element): String = el.localName ?: el.tagName.substringAfter(':')

    private fun directChildElement(parent: Element, name: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i) as? Element ?: continue
            if (localName(child).equals(name, ignoreCase = true)) return child
        }
        return null
    }

    private fun directChildText(parent: Element, name: String): String? =
        directChildElement(parent, name)?.textContent

    private fun firstDescendantText(parent: Element, name: String): String? {
        val nodes = parent.getElementsByTagNameNS("*", name)
        if (nodes.length > 0) return nodes.item(0).textContent
        return null
    }

    private fun hasDescendant(parent: Element, name: String): Boolean {
        val nodes = parent.getElementsByTagNameNS("*", name)
        return nodes.length > 0
    }

    private fun hasVtodoComp(supportedSet: Element): Boolean {
        val comps = supportedSet.getElementsByTagNameNS("*", "comp")
        for (i in 0 until comps.length) {
            val el = comps.item(i) as? Element ?: continue
            if (el.getAttribute("name").equals("VTODO", ignoreCase = true)) return true
        }
        return false
    }

    private fun parseHttpStatusCode(statusLine: String?): Int {
        if (statusLine.isNullOrBlank()) return 0
        val parts = statusLine.trim().split(Regex("\\s+"))
        return parts.getOrNull(1)?.toIntOrNull() ?: 0
    }

    private fun emptyPropstat(statusCode: Int) = DavPropstat(
        statusCode = statusCode,
        displayName = null,
        emailAddress = null,
        calendarColor = null,
        calendarDescription = null,
        syncToken = null,
        etag = null,
        contentType = null,
        calendarData = null,
        isCalendar = false,
        supportsVtodo = false,
        isDeletedCalendar = false,
        currentUserPrincipalHref = null,
        calendarHomeSetHref = null
    )
}
