import unittest
from unittest.mock import Mock

from defusedxml.common import DTDForbidden
from mock_caldav_server import make_handler, parse_properties


class MockSafetyTests(unittest.TestCase):
    def test_namespace_and_unicode(self):
        tree = parse_properties('<d:displayname xmlns:d="DAV:">Планы</d:displayname>')
        self.assertEqual(tree.text, "Планы")

    def test_document_types_are_rejected(self):
        with self.assertRaises(DTDForbidden):
            parse_properties("<!DOCTYPE properties><properties/>")

    def test_header_values_are_single_line(self):
        handler = make_handler("test", "test")
        for marker in ("\r", "\n"):
            response = Mock()
            with self.assertRaises(ValueError):
                handler._send(response, 307, headers={"Location": "/dav" + marker})
            response.send_header.assert_not_called()
