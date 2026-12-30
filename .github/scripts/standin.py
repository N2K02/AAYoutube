"""A stand-in for YouTube on the emulator, for measuring only.

YouTube asks test machines to sign in, so its videos do not play there. This server answers the
app's own HTTPS requests with a small page that has a real video and the player calls the app uses.
It needs a rooted emulator: only this app's traffic is sent here, and only this emulator trusts it.
"""
import json
import os
import re
import ssl
import subprocess
import tempfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from emulator import adb, shell

HERE = os.path.dirname(os.path.abspath(__file__))
PORT = 8443
NAMES = ["youtube.com", "*.youtube.com", "google.com", "*.google.com", "*.googlevideo.com", "*.ytimg.com",
         "*.ggpht.com", "*.googleapis.com", "*.gstatic.com", "*.doubleclick.net", "lrclib.net"]
SECONDS = 1500
# A tone shows every gap. Two copies of a tone some ms apart add up or cancel out, though, which music does not:
# for its loudness this noise stands in, as strong in the low notes as music is.
SOUND = "sine=frequency=330"
NOISE = "anoisesrc=color=pink:seed=1:amplitude=0.3,highpass=f=80"
SIZE, FPS, RATE = "1280x720", 30, "1500k"
PICTURE = "testsrc2=size={size}:rate={rate}"
LOOK = ""  # what a check adds to the end of the page


def run(*args):
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)


def lyrics():
    """One line every 4 seconds."""
    return "\n".join(f"[{t // 60:02d}:{t % 60:02d}.00] Line {t // 4 + 1}" for t in range(0, SECONDS, 4))


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    files = {}
    seen = {}
    refused = []
    slow = 0  # seconds that every piece of a video takes longer, as on a bad mobile connection
    orders = []  # script for a page opened with &orders=1, which asks for it several times a second
    still = b""

    def log_message(self, *args):
        pass

    def setup(self):
        try:
            self.request.settimeout(20)
            self.request.do_handshake()
        except OSError as error:  # shown when the page does not load
            Handler.refused.append(f"{type(error).__name__}: {error}"[:160])
            raise
        super().setup()

    def answer(self, body, kind, status=200, extra=()):
        self.send_response(status)
        self.send_header("Content-Type", kind)
        self.send_header("Content-Length", str(len(body)))
        for name, value in extra:
            self.send_header(name, value)
        self.end_headers()
        if self.command != "HEAD":
            self.wfile.write(body)

    def do_GET(self):
        host, path = self.headers.get("Host", ""), self.path.split("?")[0]
        Handler.seen[host + path] = Handler.seen.get(host + path, 0) + 1
        if "ytimg.com" in host and not path.endswith("/hq720.jpg"):
            self.answer(self.files["cover"], "image/jpeg")
        elif path in self.files:
            time.sleep(self.slow)
            self.answer(self.files[path], "video/mp4")
        elif path == "/do":
            self.answer(Handler.orders.pop(0).encode() if Handler.orders else b"", "text/plain")
        elif host.startswith("i.ytimg.com") and path.endswith("/hq720.jpg"):
            self.answer(Handler.still, "image/jpeg")
        elif host.startswith("lrclib.net"):
            hit = {"id": 1, "trackName": "Stand-in song", "artistName": "Test artist", "albumName": "Test",
                   "duration": SECONDS, "instrumental": False, "plainLyrics": "Line 1", "syncedLyrics": lyrics()}
            self.answer(json.dumps([hit] if "search" in path else hit).encode(), "application/json")
        elif "youtube.com" in host and path in ("/", "/watch"):
            if "list=PLsongs" in self.path:
                time.sleep(0.4)  # as long as YouTube takes at best
            with open(os.path.join(HERE, "standin_page.html"), encoding="utf-8") as f:
                page = f.read().replace("DURATION", str(SECONDS)).replace("CODEC", "avc1.42c01f").replace("</body>", LOOK + "</body>")
            self.answer(page.encode(), "text/html; charset=utf-8")
        else:
            self.answer(b"", "text/plain", 404)

    def do_POST(self):
        self.rfile.read(int(self.headers.get("Content-Length") or 0))
        self.answer(b"{}", "application/json", 404)

    do_HEAD = do_GET


def start():
    """Serves the page and makes the emulator trust it. Returns the server's request counts."""
    work = tempfile.mkdtemp()
    at = lambda name: os.path.join(work, name)
    make = []
    # The video's own still picture: one colour, not to be mistaken for the video.
    Handler.still = subprocess.run(["ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "color=magenta:size=1280x720", "-frames:v", "1", "-f", "mjpeg", "-"],
                                   capture_output=True, check=True).stdout
    for name, source, codec in (
            ("hd720", PICTURE.format(size=SIZE, rate=FPS), ["-b:v", RATE]),
            ("tiny", PICTURE.format(size="256x144", rate=FPS), ["-b:v", "90k"]),
            ("audio", SOUND, ["-c:a", "aac", "-b:a", "96k"]),
            ("other", "sine=frequency=990", ["-c:a", "aac", "-b:a", "64k"])):  # every second song of the list PLsongs
        os.mkdir(at(name))
        if name not in ("audio", "other"):
            codec = ["-c:v", "libx264", "-preset", "ultrafast", "-profile:v", "baseline", "-level", "3.1",
                     "-pix_fmt", "yuv420p", "-g", str(5 * FPS), "-keyint_min", str(5 * FPS), "-sc_threshold", "0", *codec]
        make.append((name, subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", source, "-t", str(SECONDS), *codec,
            "-f", "dash", "-seg_duration", "5", "-init_seg_name", "init.m4s", "-media_seg_name", "$Number$.m4s",
            os.path.join(at(name), "x.mpd")])))
    for name, process in make:
        if process.wait():
            raise RuntimeError(f"ffmpeg could not make {name}")
        for part in os.listdir(at(name)):
            if part.endswith(".m4s"):
                with open(os.path.join(at(name), part), "rb") as f:
                    Handler.files[f"/{name}/{part}"] = f.read()
    # A video's cover as YouTube has it: 16:9 with black bars above and below, orange here.
    run("ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i", "color=c=0xff8000:size=480x270", "-vf", "pad=480:360:0:45",
        "-frames:v", "1", "-q:v", "2", at("cover.jpg"))
    with open(at("cover.jpg"), "rb") as f:
        Handler.files["cover"] = f.read()
    run("openssl", "req", "-x509", "-newkey", "rsa:2048", "-nodes", "-days", "30", "-subj", "/CN=Emulator check only",
        "-addext", "basicConstraints=critical,CA:TRUE", "-keyout", at("ca.key"), "-out", at("ca.pem"))
    run("openssl", "req", "-newkey", "rsa:2048", "-nodes", "-subj", "/CN=standin", "-keyout", at("key.pem"), "-out", at("csr.pem"))
    with open(at("ext"), "w") as f:
        f.write("basicConstraints=CA:FALSE\nextendedKeyUsage=serverAuth\nsubjectAltName=" + ",".join("DNS:" + n for n in NAMES))
    run("openssl", "x509", "-req", "-in", at("csr.pem"), "-CA", at("ca.pem"), "-CAkey", at("ca.key"), "-CAcreateserial",
        "-days", "30", "-extfile", at("ext"), "-out", at("cert.pem"))
    context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    context.load_cert_chain(at("cert.pem"), at("key.pem"))
    server = ThreadingHTTPServer(("127.0.0.1", PORT), Handler)
    server.daemon_threads = True
    # Each connection does its own handshake, so one that is refused cannot hold up the others.
    server.socket = context.wrap_socket(server.socket, server_side=True, do_handshake_on_connect=False)
    server.handle_error = lambda *args: None
    threading.Thread(target=server.serve_forever, daemon=True).start()

    digest = subprocess.run(["openssl", "x509", "-subject_hash_old", "-noout", "-in", at("ca.pem")],
                            capture_output=True, text=True, check=True).stdout.strip()
    adb("push", at("ca.pem"), f"/data/local/tmp/{digest}.0")
    # Newer Android reads its certificates from a module that every running process mounts by itself.
    shell(f"""
      set -e
      D=/data/local/tmp/certs; mkdir -p $D
      SRC=/apex/com.android.conscrypt/cacerts; [ -d $SRC ] || SRC=/system/etc/security/cacerts
      cp $SRC/* $D/; cp /data/local/tmp/{digest}.0 $D/; chmod 644 $D/*
      mount -t tmpfs tmpfs /system/etc/security/cacerts
      cp $D/* /system/etc/security/cacerts/
      chown root:root /system/etc/security/cacerts/*; chmod 644 /system/etc/security/cacerts/*
      chcon u:object_r:system_security_cacerts_file:s0 /system/etc/security/cacerts/* || chcon u:object_r:system_file:s0 /system/etc/security/cacerts/*
      if [ -d /apex/com.android.conscrypt/cacerts ]; then
        for P in 1 $(pidof zygote64) $(pidof zygote); do
          nsenter --mount=/proc/$P/ns/mnt -- /bin/mount --bind /system/etc/security/cacerts /apex/com.android.conscrypt/cacerts
        done
      fi
    """)
    adb("reverse", f"tcp:{PORT}", f"tcp:{PORT}")
    return Handler.seen


def send_here(package):
    """Only this app's web traffic goes to the stand-in."""
    uid = re.search(r"uid:(\d+)", shell(f"pm list packages -U {package}")).group(1)
    owner = f"-m owner --uid-owner {uid}"
    shell(f"""
      iptables -t nat -F OUTPUT 2>/dev/null
      iptables -t nat -I OUTPUT -p tcp --dport 443 {owner} -j REDIRECT --to-ports {PORT}
      iptables -I OUTPUT -p udp --dport 443 {owner} -j REJECT
      ip6tables -I OUTPUT -p tcp --dport 443 {owner} -j REJECT
      ip6tables -I OUTPUT -p udp --dport 443 {owner} -j REJECT
    """)


def explain(package):
    """Why the page did not load."""
    print("asked for:", json.dumps(Handler.seen))
    print("refused:", len(Handler.refused), sorted(set(Handler.refused))[:6])
    uid = re.search(r"uid:(\d+)", shell(f"pm list packages -U {package}")).group(1)
    print(shell(f"""
      iptables -t nat -L OUTPUT -v -n; iptables -L OUTPUT -v -n | head; ip6tables -L OUTPUT -v -n | head -8
      P=$(pidof {package} | cut -d' ' -f1)
      for N in 1 $(pidof zygote64) $P; do
        echo "pid $N"; nsenter --mount=/proc/$N/ns/mnt -- /bin/sh -c 'ls -d /apex/com.android.conscrypt*/cacerts* /system/etc/security/*; ls /apex/com.android.conscrypt/cacerts | wc -l; ls -lZ /apex/com.android.conscrypt/cacerts | tail -2; ls /data/local/tmp/*.0'
      done
      logcat -d | grep -iE 'chromium|cr_X509|cr_Net|CertPath' | tail -20
    """, check=False))
