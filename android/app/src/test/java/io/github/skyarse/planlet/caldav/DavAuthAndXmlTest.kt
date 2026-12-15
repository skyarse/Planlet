package io.github.skyarse.planlet.caldav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DavAuthAndXmlTest {

    @Test
    fun digestAuthPrefersSha256OverMd5() {
        val session = DavAuthSession("alice", "s3cr3t")
        val headers = listOf(
            """Digest realm="Baikal", nonce="n1", qop="auth", algorithm=MD5""",
            """Digest realm="Baikal", nonce="n2", qop="auth", algorithm=SHA-256, opaque="op1""""
        )
        val auth = session.respondToChallenge(headers, "PROPFIND", "https://dav.example.com/dav.php/calendars/alice/")
        assertNotNull(auth)
        assertTrue(auth!!.startsWith("Digest "))
        assertTrue(auth.contains("algorithm=SHA-256"))
        assertTrue(auth.contains("opaque=\"op1\""))
        assertTrue(auth.contains("qop=auth"))
    }

    @Test
    fun basicAuthFallbackWorks() {
        val session = DavAuthSession("bob", "pass")
        val auth = session.respondToChallenge(listOf("""Basic realm="DAV""""), "GET", "https://dav.example.com/")
        assertEquals("Basic Ym9iOnBhc3M=", auth)
    }

    @Test
    fun parsesMultiStatusProjectsAndNormalizesWeakEtag() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:" xmlns:cal="urn:ietf:params:xml:ns:caldav" xmlns:ical="http://apple.com/ns/ical/">
              <d:response>
                <d:href>/dav.php/calendars/user/tasks/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:resourcetype><d:collection/><cal:calendar/></d:resourcetype>
                    <d:displayname>Медиа: Смотрю</d:displayname>
                    <ical:calendar-color>#2563EBFF</ical:calendar-color>
                    <cal:calendar-description>🎬 Список</cal:calendar-description>
                    <d:getetag>W/"etag-123"</d:getetag>
                    <cal:supported-calendar-component-set>
                      <cal:comp name="VTODO"/>
                    </cal:supported-calendar-component-set>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
              <d:sync-token>http://sabre.io/ns/sync/42</d:sync-token>
            </d:multistatus>
        """.trimIndent()

        val ms = DavXml.parseMultiStatus(xml)
        assertEquals(1, ms.responses.size)
        assertEquals("http://sabre.io/ns/sync/42", ms.syncToken)
        val ps = ms.responses[0].propstats[0]
        assertEquals(200, ps.statusCode)
        assertTrue(ps.isCalendar)
        assertTrue(ps.supportsVtodo)
        assertEquals("Медиа: Смотрю", ps.displayName)
        assertEquals("\"etag-123\"", ps.etag)
    }

    @Test(expected = SecurityException::class)
    fun rejectsDoctypeXmlForXxeProtection() {
        DavXml.parseMultiStatus("<!DOCTYPE foo [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]><d:multistatus/>")
    }

    @Test(expected = SecurityException::class)
    fun rejectsCrossOriginHref() {
        DavXml.resolveSafeUrl("https://dav.example.com/dav.php/", "https://evil.example.net/steal")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInsecureHttpUrl() {
        CalDavClient.validateHttpsUrl("http://insecure.example.com/dav.php/")
    }

    @Test
    fun parsesXmlWhenPlatformFactoryRejectsSetXIncludeAware() {
        val delegate = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        val androidLikeFactory = object : javax.xml.parsers.DocumentBuilderFactory() {
            override fun setXIncludeAware(state: Boolean) {
                throw UnsupportedOperationException("This parser does not support specification \"Unknown\" version \"0.0\"")
            }
            override fun newDocumentBuilder() = delegate.newDocumentBuilder()
            override fun setAttribute(name: String?, value: Any?) = delegate.setAttribute(name, value)
            override fun getAttribute(name: String?): Any = delegate.getAttribute(name)
            override fun setFeature(name: String?, value: Boolean) = delegate.setFeature(name, value)
            override fun getFeature(name: String?): Boolean = delegate.getFeature(name)
        }
        val doc = DavXml.parseDocumentWithFactory("<d:multistatus xmlns:d=\"DAV:\"/>", androidLikeFactory)
        assertNotNull(doc.documentElement)
    }

    @Test
    fun parsesSabreEmailAddressFromPrincipalResponse() {
        val xml = """<?xml version="1.0" encoding="utf-8"?>
            <d:multistatus xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns">
              <d:response>
                <d:href>/dav.php/principals/admin/</d:href>
                <d:propstat>
                  <d:prop>
                    <d:displayname>Admin</d:displayname>
                    <s:email-address>user@example.com</s:email-address>
                  </d:prop>
                  <d:status>HTTP/1.1 200 OK</d:status>
                </d:propstat>
              </d:response>
            </d:multistatus>
        """.trimIndent()
        val ms = DavXml.parseMultiStatus(xml)
        assertEquals("user@example.com", ms.responses[0].propstats[0].emailAddress)
    }
}
