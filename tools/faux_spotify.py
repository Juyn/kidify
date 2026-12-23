"""Faux serveur Spotify pour essayer l'app sans compte : python3 tools/faux_spotify.py [port] [retard] [strict] [dort]

Lancer ensuite la version debug avec : adb shell am start -n fr.monposte/.MainActivity --es fake http://10.0.2.2:8099
Les séries, livres et playlists sont inventés. Les commandes reçues sont écrites dans la console.
"""
import json, sys, time, zlib, struct, hashlib
from datetime import date, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8099
awake = "dort" not in sys.argv  # « dort » : le téléphone n'apparaît qu'après un appel à /wake
STRICT = "strict" in sys.argv  # refuse le livre b2 comme contexte
LAG = float(sys.argv[2]) if len(sys.argv) > 2 else 0  # secondes de retard sur les commandes de lecture
IMG = f"http://10.0.2.2:{PORT}/img/"
PHONE = {"id": "phone", "name": "sdk_gphone_x86_64", "type": "Smartphone", "is_active": False, "is_restricted": False}
SPEAKER = {"id": "salon", "name": "Enceinte du salon", "type": "Speaker", "is_active": False, "is_restricted": False}
state = {"device": None, "playing": False, "item": None, "context": None, "pos": 0, "at": time.time()}


def day(n): return (date.today() - timedelta(days=n)).isoformat()
def img(k): return [{"url": IMG + k, "width": 300, "height": 300}]


SHOWS = {"s1": "Les aventures de Zoé", "s2": "Contes de la forêt", "s3": "Mission cosmos"}
BOOKS = {"b1": "Le phare aux secrets", "b2": "Balto, chien des neiges"}
LISTS = {"p1": "Danse du mercredi", "p2": "Calme du soir"}
ARTISTS = {"a1": "Les Petites Casseroles"}


def episode(s, n):
    ages = [2, 9, 40, 75, 110, 150]
    return {"id": f"{s}e{n}", "uri": f"spotify:episode:{s}e{n}", "type": "episode", "name": ["La carte perdue", "Le pont de glace", "Une nuit au grenier", "Le voleur de cerises", "Le secret du lac", "Première rencontre"][n],
            "images": img(f"{s}e{n}"), "release_date": day(ages[n] + int(s[1])), "duration_ms": (18 + n * 3) * 60000, "is_playable": n != 3,
            "resume_point": {"fully_played": n == 1 and s == "s1", "resume_position_ms": 0}}


def chapter(b, n):
    return {"id": f"{b}c{n}", "uri": f"spotify:episode:{b}c{n}", "name": f"Chapitre {n}", "chapter_number": n, "duration_ms": 14 * 60000,
            "images": img(b), "resume_point": {"fully_played": n < 4, "resume_position_ms": 120000 if n == 4 else 0}}


def thing(kind, i, name):
    o = {"id": i, "uri": f"spotify:{'show' if kind == 'audiobook' else kind}:{i}", "name": name, "images": img(i)}
    if kind == "audiobook": o |= {"authors": [{"name": "Claire Dumas"}], "total_chapters": 12}
    return o


def png(key):
    h = hashlib.md5(key.encode()).digest(); a, b = h[:3], h[3:6]; n = 96
    rows = b"".join(b"\0" + b"".join(bytes(a if (x - 48) ** 2 + (y - 56) ** 2 > 900 else b) for x in range(n)) for y in range(n))
    ch = lambda t, d: struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d))
    return b"\x89PNG\r\n\x1a\n" + ch(b"IHDR", struct.pack(">IIBBBBB", n, n, 8, 2, 0, 0, 0)) + ch(b"IDAT", zlib.compress(rows)) + ch(b"IEND", b"")


def move(**k):
    if state["playing"]: state["pos"] += int((time.time() - state["at"]) * 1000)
    state["at"] = time.time(); state.update(k)


class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass

    def out(self, o=None, code=200, kind="application/json"):
        d = b"" if o is None else o if isinstance(o, bytes) else json.dumps(o).encode()
        self.send_response(204 if o is None else code); self.send_header("Content-Type", kind); self.send_header("Content-Length", str(len(d))); self.end_headers(); self.wfile.write(d)

    def handle_any(self):
        u = urlparse(self.path); q = {k: v[0] for k, v in parse_qs(u.query).items()}; p = u.path.strip("/").split("/")
        body = self.rfile.read(int(self.headers.get("Content-Length") or 0)).decode()
        if self.command != "GET": print(time.strftime("%H:%M:%S"), self.command, self.path, body[:200], flush=True)
        if self.command == "PUT": time.sleep(LAG)
        if p[0] == "img": return self.out(png(p[1]), kind="image/png")
        if p[0] == "authorize":
            self.send_response(302); self.send_header("Location", f"{q['redirect_uri']}?code=abc&state={q['state']}"); self.end_headers(); return
        if p[0] == "wake": globals().update(awake=True); print("WAKE", u.query, flush=True); return self.out({})
        if p[0] == "state": return self.out({k: v for k, v in state.items()})
        if p[0] == "elsewhere": move(playing=True); return self.out({})  # quelqu'un relance depuis une enceinte
        if p[0] == "api": return self.out({"access_token": "t", "refresh_token": "r", "expires_in": 3600})
        if not self.headers.get("Authorization"): return self.out({"error": {"status": 401, "message": "No token"}}, 401)
        p = p[1:]
        if p == ["me"]: return self.out({"id": "enfant", "display_name": "Compte de test"})
        if p[0] == "search":
            src = {"show": SHOWS, "audiobook": BOOKS, "playlist": LISTS, "artist": ARTISTS, "album": {}}
            return self.out({t + "s": {"items": [thing(t, i, n) for i, n in src[t].items()]} for t in q["type"].split(",")})
        if p[0] == "shows" and len(p) == 3: return self.out({"items": [episode(p[1], n) for n in range(6)]})
        if p[0] == "audiobooks" and len(p) == 3: return self.out({"items": [chapter(p[1], n) for n in range(1, 13)], "next": None})
        for t, src in (("shows", SHOWS), ("audiobooks", BOOKS), ("playlists", LISTS), ("artists", ARTISTS)):
            if p[0] == t and p[1] in src: return self.out(thing(t[:-1], p[1], src[p[1]]))
        if p == ["me", "player", "devices"]: return self.out({"devices": [d | {"is_active": d["id"] == state["device"]} for d in (PHONE, SPEAKER) if awake or d is SPEAKER]})
        if p == ["me", "player"] and self.command == "GET":
            if not state["item"]: return self.out()
            move(); d = next((x for x in (PHONE, SPEAKER) if x["id"] == state["device"]), PHONE)
            return self.out({"is_playing": state["playing"], "progress_ms": state["pos"], "item": state["item"], "device": d, "context": {"uri": state["context"]}})
        if p == ["me", "player"]: move(device=json.loads(body)["device_ids"][0]); return self.out()
        if p[-1] == "pause": move(playing=False); return self.out()
        if p[-1] in ("next", "previous"):
            i = (state["item"] or {}).get("id", "")
            if "c" in i:  # chapitre suivant ou précédent
                n = min(12, max(1, int(i.split("c")[1]) + (1 if p[-1] == "next" else -1))); state["item"] = chapter(i[:2], n) | {"audiobook": {"name": BOOKS[i[:2]]}}
            move(pos=0); return self.out()
        if p[-1] == "play":
            b = json.loads(body or "{}")
            if STRICT and "b2" in str(b.get("context_uri")): return self.out({"error": {"status": 400, "message": "Unsupported context uri"}}, 400)
            c = b.get("context_uri"); e = b.get("offset", {}).get("uri") or (b.get("uris") or [None])[0]
            if not c and not e: move(playing=True); return self.out()
            i = (e or c).split(":")[-1]
            if "e" in i: it = episode(*i.split("e")[:1], int(i.split("e")[1])) | {"show": {"name": SHOWS[i[:2]]}}
            elif "c" in i: it = chapter(i[:2], int(i.split("c")[1])) | {"audiobook": {"name": BOOKS[i[:2]]}}
            else: it = {"uri": "spotify:track:t1", "name": "Tourne la toupie", "duration_ms": 184000, "artists": [{"name": "Les Petites Casseroles"}], "album": {"name": "x", "images": img(i)}}
            move(device=q.get("device_id"), playing=True, item=it, context=c); state["pos"] = b.get("position_ms", 0); return self.out()
        self.out({"error": {"status": 404, "message": "inconnu"}}, 404)

    do_GET = do_POST = do_PUT = handle_any


ThreadingHTTPServer(("127.0.0.1", PORT), H).serve_forever()
