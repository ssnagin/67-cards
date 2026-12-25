import os
import unittest
from unittest.mock import patch

import prepare


class BaseUrlTest(unittest.TestCase):
    def test_local_http_and_https_are_accepted(self):
        for url in ('http://localhost:16768', 'http://127.0.0.1:16768',
                    'http://[::1]:16768', 'https://example.com'):
            with self.subTest(url=url), patch.dict(os.environ, {'BASE_URL': url}), \
                    patch('urllib.request.urlopen') as request:
                request.return_value.__enter__.return_value.read.return_value = b'{}'
                self.assertEqual(prepare.call('GET', '/api/test'), {})

    def test_nonlocal_or_ambiguous_http_is_rejected(self):
        for url in ('http://example.com:80', 'http://localhost.example.com:80',
                    'http://localhost@evil.example:80', 'http://user@localhost:80',
                    'http://127.0.0.1', 'http://[::1]:invalid', 'ftp://localhost:21'):
            with self.subTest(url=url), patch.dict(os.environ, {'BASE_URL': url}), \
                    patch('urllib.request.urlopen') as request:
                with self.assertRaises(SystemExit):
                    prepare.call('GET', '/api/test')
                request.assert_not_called()


if __name__ == '__main__':
    unittest.main()
