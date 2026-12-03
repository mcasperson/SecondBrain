#!/usr/bin/env python3
"""
Local OAuth redirect handler for the Microsoft Graph authorization code flow.

The redirect URI http://localhost:8080 is registered under the Web platform, so the code
must be redeemed server-side with a client secret. This script listens on that address,
shows a login link, receives the redirect, exchanges the code for tokens, and displays them.

Usage:
	export AZURE_CLIENT_SECRET='<client secret value>'
	python3 server.py

Then open http://localhost:8080 (use localhost, not 127.0.0.1).
"""

import html
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, HTTPServer

TENANT_ID = "18eb006b-c3c8-4a72-93cd-fe4b293f82ee"
CLIENT_ID = "9c1ea326-ad68-4179-9057-7b08a03f53a1"
REDIRECT_URI = "http://localhost:8080"
SCOPE = "offline_access Chat.Read User.Read Team.ReadBasic.All Channel.ReadBasic.All"
HOST = "127.0.0.1"
PORT = 8080

AUTHORITY = f"https://login.microsoftonline.com/{TENANT_ID}/oauth2/v2.0"
LOGIN_URL = f"{AUTHORITY}/authorize?" + urllib.parse.urlencode({
	"client_id": CLIENT_ID,
	"response_type": "code",
	"redirect_uri": REDIRECT_URI,
	"response_mode": "query",
	"scope": SCOPE,
}, quote_via=urllib.parse.quote)

CLIENT_SECRET = os.environ.get("AZURE_CLIENT_SECRET", "")

STYLE = """
body { font-family: system-ui, sans-serif; max-width: 900px; margin: 2rem auto; padding: 0 1rem; }
textarea { width: 100%; height: 6rem; font-family: monospace; font-size: 0.8rem; }
button { padding: 0.5rem 1rem; margin-top: 0.5rem; cursor: pointer; }
.error { color: #b00020; white-space: pre-wrap; }
"""


def request_token(params):
	"""POST to the token endpoint. Returns (ok, parsed JSON response)."""
	body = urllib.parse.urlencode({
		"client_id": CLIENT_ID,
		"client_secret": CLIENT_SECRET,
		"scope": SCOPE,
		**params,
	}).encode()
	request = urllib.request.Request(
		f"{AUTHORITY}/token",
		data=body,
		headers={"Content-Type": "application/x-www-form-urlencoded"},
	)
	try:
		with urllib.request.urlopen(request, timeout=30) as response:
			return True, json.load(response)
	except urllib.error.HTTPError as e:
		try:
			return False, json.load(e)
		except ValueError:
			return False, {"error": f"HTTP {e.code}", "error_description": e.reason}
	except urllib.error.URLError as e:
		return False, {"error": "network_error", "error_description": str(e.reason)}


def textarea(name, value):
	return f'<textarea id="{name}" readonly>{html.escape(value)}</textarea>' \
		f'<button onclick="navigator.clipboard.writeText(document.getElementById(\'{name}\').value)">Copy</button>'


def login_link():
	return f'<p><a href="{html.escape(LOGIN_URL)}">Log in with Microsoft</a></p>'


def error_html(error):
	return f'<p class="error">{html.escape(error.get("error", ""))}: ' \
		f'{html.escape(error.get("error_description", ""))}</p>'


def tokens_html(tokens):
	expires = time.strftime("%H:%M:%S", time.localtime(time.time() + int(tokens.get("expires_in", 0))))
	refresh_token = tokens.get("refresh_token", "")
	refresh_form = f"""
		<form method="post" action="/refresh">
			<input type="hidden" name="refresh_token" value="{html.escape(refresh_token)}">
			<button type="submit">Refresh access token</button>
		</form>""" if refresh_token else ""
	return f"""
		<p>Signed in.</p>
		<h2>Access token <small>(expires {expires})</small></h2>
		{textarea("accessToken", tokens.get("access_token", ""))}
		<h2>Refresh token</h2>
		{textarea("refreshToken", refresh_token)}
		{refresh_form}
		<h2>Raw response</h2>
		<textarea readonly>{html.escape(json.dumps(tokens, indent=2))}</textarea>
		<p>{login_link()}</p>"""


class Handler(BaseHTTPRequestHandler):
	def do_GET(self):
		url = urllib.parse.urlparse(self.path)
		if url.path != "/":
			self.send_error(404)
			return

		query = urllib.parse.parse_qs(url.query)
		if "error" in query:
			self.send_page(error_html({
				"error": query["error"][0],
				"error_description": query.get("error_description", [""])[0],
			}) + login_link())
			return

		if "code" not in query:
			self.send_page(login_link())
			return

		ok, result = request_token({
			"grant_type": "authorization_code",
			"code": query["code"][0],
			"redirect_uri": REDIRECT_URI,
		})
		self.send_page(tokens_html(result) if ok else error_html(result) + login_link())

	def do_POST(self):
		if self.path != "/refresh":
			self.send_error(404)
			return

		length = int(self.headers.get("Content-Length", 0))
		form = urllib.parse.parse_qs(self.rfile.read(length).decode())
		ok, result = request_token({
			"grant_type": "refresh_token",
			"refresh_token": form.get("refresh_token", [""])[0],
		})
		self.send_page(tokens_html(result) if ok else error_html(result) + login_link())

	def send_page(self, body):
		page = f"""<!DOCTYPE html>
<html lang="en">
<head>
	<meta charset="UTF-8">
	<title>Microsoft Graph Token Exchange</title>
	<style>{STYLE}</style>
	<script>
		// Remove the code from the address bar so a reload doesn't try to reuse it
		history.replaceState(null, "", "/");
	</script>
</head>
<body>
<h1>Microsoft Graph Token Exchange</h1>
{body}
</body>
</html>""".encode()
		self.send_response(200)
		self.send_header("Content-Type", "text/html; charset=utf-8")
		self.send_header("Content-Length", str(len(page)))
		self.send_header("Cache-Control", "no-store")
		self.end_headers()
		self.wfile.write(page)

	def log_message(self, format, *args):
		# Don't print the authorization code from the query string to the console
		sys.stderr.write(f"{self.command} {urllib.parse.urlparse(self.path).path} {args[1] if len(args) > 1 else ''}\n")


def main():
	if not CLIENT_SECRET:
		sys.exit("Set the AZURE_CLIENT_SECRET environment variable to the app registration's client secret.")

	server = HTTPServer((HOST, PORT), Handler)
	print(f"Open http://localhost:{PORT} in your browser. Press Ctrl+C to stop.")
	try:
		server.serve_forever()
	except KeyboardInterrupt:
		pass
	finally:
		server.server_close()


if __name__ == "__main__":
	main()
