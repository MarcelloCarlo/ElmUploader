#!/usr/bin/env python3
"""
serve.py — companion server for the ElmUploader MIDlet (macOS, Linux,
Windows — standard library only).

Jobs, all over plain HTTP on your LAN (the Elm's browser handles both):

  1. Install the app:    GET  /ElmUploader.jad  -> phone prompts to install
  2. Receive uploads:    POST /upload?name=X    -> saved to ./uploads/
  3. TLS probe endpoint: https://<ip>:8443/     -> CapProbe's HttpsConnection
     test target (self-signed cert, permissive legacy ciphers; the
     negotiated protocol/cipher is logged here)

Run it, find your machine's IP (it prints one), then on the Elm's browser
open:
    http://<machine-ip>:8080/ElmUploader.jad

Usage:  python3 serve.py [port]        (default 8080)
Zero dependencies: standard library only.
"""

import os
import re
import ssl
import subprocess
import sys
import time
import socket
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HERE = os.path.dirname(os.path.abspath(__file__))
BIN = os.path.join(HERE, "midlet", "bin")
UPLOAD_DIR = os.path.join(HERE, "uploads")
CERT_DIR = os.path.join(HERE, "certs")
MAX_BYTES = 20 * 1024 * 1024
TLS_PORT = 8443

JAD_MIME = "text/vnd.sun.j2me.app-descriptor"
JAR_MIME = "application/java-archive"

# latest debug-log push per device IP (POSTed by the MIDlet's debug mode)
REPORTS = {}


def safe_name(name):
    name = os.path.basename(name or "photo.jpg")
    name = re.sub(r"[^A-Za-z0-9._-]", "_", name)
    return name[:80] or "photo.jpg"


def get_lan_ip():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "elm-hub/1.0"

    def do_GET(self):
        if self.path in ("/", "/index.html", "/ElmUploader.jad"):
            self.serve_jad()
        elif self.path == "/ElmUploader.jar":
            self.serve_jar()
        elif self.path == "/list":
            self.serve_list()
        elif self.path == "/report":
            self.serve_report()
        else:
            self.send_error(404, "try /ElmUploader.jad or POST /upload")

    def serve_jad(self):
        path = os.path.join(BIN, "ElmUploader.jad")
        if not os.path.exists(path):
            self.send_error(404, "ElmUploader.jad not built yet — run "
                                 "midlet/build.sh first")
            return
        with open(path, "rb") as f:
            body = f.read()
        self.send_response(200)
        self.send_header("Content-Type", JAD_MIME)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        print("[inst] served JAD to %s" % self.client_address[0])

    def serve_jar(self):
        path = os.path.join(BIN, "ElmUploader.jar")
        if not os.path.exists(path):
            self.send_error(404, "ElmUploader.jar not built yet")
            return
        with open(path, "rb") as f:
            body = f.read()
        self.send_response(200)
        self.send_header("Content-Type", JAR_MIME)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
        print("[inst] served JAR (%d bytes) to %s" % (len(body), self.client_address[0]))

    def serve_list(self):
        files = []
        if os.path.isdir(UPLOAD_DIR):
            for name in sorted(os.listdir(UPLOAD_DIR)):
                p = os.path.join(UPLOAD_DIR, name)
                if os.path.isfile(p):
                    files.append("%s\t%d" % (name, os.path.getsize(p)))
        body = ("\n".join(files) + "\n").encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path.startswith("/report"):
            self.recv_report()
            return
        if not self.path.startswith("/upload"):
            self.send_error(404)
            return
        qs = self.path.split("?", 1)[1] if "?" in self.path else ""
        params = {}
        for pair in qs.split("&"):
            if "=" in pair:
                k, v = pair.split("=", 1)
                params[k] = v
        name = safe_name(params.get("name", ""))

        length = int(self.headers.get("Content-Length", 0))
        if length > MAX_BYTES:
            self.send_error(413)
            return

        remaining = length
        dest = None
        while True:
            # timestamp prefix avoids collisions between repeated uploads
            dest = os.path.join(UPLOAD_DIR, "%d_%s" % (int(time.time()), name))
            if not os.path.exists(dest):
                break
            time.sleep(1)
        os.makedirs(UPLOAD_DIR, exist_ok=True)

        received = 0
        with open(dest, "wb") as f:
            while remaining > 0:
                chunk = self.rfile.read(min(65536, remaining))
                if not chunk:
                    break
                f.write(chunk)
                received += len(chunk)
                remaining -= len(chunk)

        ok = received == length
        print("[recv] %s -> %s (%d/%d bytes)%s" % (
            self.client_address[0], dest, received, length,
            "" if ok else " INCOMPLETE"))
        if ok:
            self.send_response(200)
            body = b"OK"
        else:
            self.send_response(400)
            body = b"INCOMPLETE"
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def serve_report(self):
        body = ""
        for ip, text in REPORTS.items():
            body += "=== %s ===\n%s\n" % (ip, text)
        if not body:
            body = "(no debug reports received yet)\n"
        data = body.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def recv_report(self):
        length = int(self.headers.get("Content-Length", 0))
        data = self.rfile.read(length) if length else b""
        text = data.decode("utf-8", "replace")
        ip = self.client_address[0]
        REPORTS[ip] = text
        for line in text.splitlines():
            print("[report %s] %s" % (ip, line))
        ok = b"OK"
        self.send_response(200)
        self.send_header("Content-Type", "text/plain")
        self.send_header("Content-Length", str(len(ok)))
        self.end_headers()
        self.wfile.write(ok)

    def log_message(self, fmt, *args):
        pass  # we print our own lines


# ---------------------------------------------------------------------
# TLS probe listener (port 8443)
# ---------------------------------------------------------------------

def ensure_cert():
    """Self-signed RSA cert for the TLS probe endpoint, generated with
    openssl if missing. Returns (certfile, keyfile) or (None, None)."""
    cert = os.path.join(CERT_DIR, "probe.pem")
    key = os.path.join(CERT_DIR, "probe-key.pem")
    if os.path.isfile(cert) and os.path.isfile(key):
        return cert, key
    openssl = "openssl"
    if subprocess.run(["where", openssl], capture_output=True).returncode != 0:
        # fall back to Git for Windows' bundled openssl
        for c in (r"C:\Program Files\Git\usr\bin\openssl.exe",
                  "/usr/bin/openssl", "/opt/homebrew/opt/openssl/bin/openssl"):
            if os.path.isfile(c):
                openssl = c
                break
    try:
        os.makedirs(CERT_DIR, exist_ok=True)
        print("[tls] generating self-signed probe certificate")
        subprocess.run(
            [openssl, "req", "-x509", "-newkey", "rsa:2048",
             "-keyout", key, "-out", cert, "-days", "3650", "-nodes",
             "-subj", "/CN=elm-probe",
             "-addext", "basicConstraints=critical,CA:FALSE"],
            check=True, capture_output=True)
        return cert, key
    except Exception as e:
        print("[tls] cert generation failed: %s" % e)
        return None, None


def start_tls_listener():
    """TLS endpoint for CapProbe's HttpsConnection test. Deliberately
    permissive: TLSv1.0+ and legacy ciphers, so we can see the OLDEST
    protocol/cipher the phone's platform stack will negotiate. The
    negotiated parameters are logged on this side."""
    cert, key = ensure_cert()
    if not cert:
        return None
    try:
        ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        try:
            ctx.set_ciphers("ALL:@SECLEVEL=0")
        except ssl.SSLError:
            try:
                ctx.set_ciphers("ALL")
            except ssl.SSLError:
                pass
        try:
            ctx.minimum_version = ssl.TLSVersion.TLSv1
        except Exception:
            pass
        ctx.load_cert_chain(cert, key)

        class TlsHandler(BaseHTTPRequestHandler):
            protocol_version = "HTTP/1.1"

            def do_GET(self):
                body = b"elm-tls-probe-ok\n"
                self.send_response(200)
                self.send_header("Content-Type", "text/plain")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)

            def log_message(self, fmt, *args):
                pass

        srv = ThreadingHTTPServer(("0.0.0.0", TLS_PORT), TlsHandler)
        orig = srv.get_request

        def get_request():
            conn, addr = orig()
            try:
                tlsconn = ctx.wrap_socket(conn, server_side=True)
                print("[tls] %s negotiated %s with %s"
                      % (addr[0], tlsconn.version(),
                         tlsconn.cipher()[0]))
                return tlsconn, addr
            except Exception as e:
                print("[tls] %s handshake failed: %s" % (addr[0], e))
                raise
        srv.get_request = get_request
        import threading
        t = threading.Thread(target=srv.serve_forever, daemon=True)
        t.start()
        print("[tls] probe endpoint on https://0.0.0.0:%d/ (self-signed)"
              % TLS_PORT)
        return srv
    except Exception as e:
        print("[tls] listener failed: %s" % e)
        return None


def main():
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
    srv = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    ip = get_lan_ip()
    print("elm-hub serving on port %d" % port)
    print("  On the phone's browser, open:  http://%s:%d/ElmUploader.jad" % (ip, port))
    print("  Uploads land in: %s" % UPLOAD_DIR)
    print("  Uploaded files list:  http://%s:%d/list" % (ip, port))
    start_tls_listener()
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        print("\nbye")


if __name__ == "__main__":
    main()
