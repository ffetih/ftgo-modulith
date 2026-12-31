#!/usr/bin/env python3
"""Logs in with the browser and prints the access token (Authorization Code with PKCE).

usage: TOKEN=$(scripts/identity-provider/login.py)
"""
import base64
import hashlib
import http.server
import json
import os
import secrets
import sys
import urllib.error
import urllib.parse
import urllib.request

ISSUER = os.environ.get('ISSUER', 'http://id.localtest.me:8080/realms/ftgo')
CLIENT = 'ftgo-modulith-cli'
REDIRECT = 'http://localhost:8765/callback'

verifier = secrets.token_urlsafe(48)
state = secrets.token_urlsafe(16)
challenge = base64.urlsafe_b64encode(hashlib.sha256(verifier.encode()).digest()).rstrip(b'=').decode()
answer = {}


class Callback(http.server.BaseHTTPRequestHandler):

    def do_GET(self):
        url = urllib.parse.urlparse(self.path)
        query = dict(urllib.parse.parse_qsl(url.query))
        ok = url.path == '/callback' and query.get('state') == state
        if ok:
            answer.update(query)
        self.send_response(200 if ok else 404)
        self.send_header('Content-Type', 'text/plain')
        self.end_headers()
        self.wfile.write(b'Done. Go back to the terminal.' if ok else b'Not found')

    def log_message(self, *args):
        pass  # the code is in the URL, it must not be in a log


with http.server.HTTPServer(('127.0.0.1', 8765), Callback) as server:
    print('Open this address and log in:\n\n' + ISSUER + '/protocol/openid-connect/auth?' + urllib.parse.urlencode({
        'client_id': CLIENT, 'redirect_uri': REDIRECT, 'response_type': 'code', 'scope': 'openid', 'state': state,
        'code_challenge': challenge, 'code_challenge_method': 'S256',
    }) + '\n', file=sys.stderr)
    while not answer:
        server.handle_request()

if 'code' not in answer:
    sys.exit('login failed: ' + answer.get('error', 'no code'))
form = urllib.parse.urlencode({
    'grant_type': 'authorization_code', 'client_id': CLIENT, 'redirect_uri': REDIRECT,
    'code': answer['code'], 'code_verifier': verifier}).encode()
try:
    with urllib.request.urlopen(ISSUER + '/protocol/openid-connect/token', form) as response:
        tokens = json.load(response)
    # End the session in the browser, or the next login is silently the same user again.
    # The access token stays valid until it expires.
    urllib.request.urlopen(ISSUER + '/protocol/openid-connect/logout', urllib.parse.urlencode({
        'client_id': CLIENT, 'refresh_token': tokens['refresh_token']}).encode()).close()
except urllib.error.HTTPError as e:
    sys.exit(f'no token: {e.code} {e.read().decode()}')

claims = tokens['access_token'].split('.')[1]
claims = json.loads(base64.urlsafe_b64decode(claims + '=' * (-len(claims) % 4)))
print('logged in as ' + claims.get('preferred_username', claims['sub']), file=sys.stderr)
print(tokens['access_token'])
