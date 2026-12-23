#!/usr/bin/env python3
"""Recupere les abonnements via l'API MEGA OTT et ecrit dns.json.

dns.json : {"updated": ISO, "count": N, "hosts": {"<sha256(username minuscule)>": {"dns": "...", "tv": "...", "exp": "AAAA-MM-JJ"}}}
Aucun mot de passe ni identifiant en clair n'est ecrit.
"""
import hashlib
import json
import os
import sys
import urllib.request
from datetime import datetime, timezone

API = "https://megaott.net/api/v1/subscriptions"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "dns.json")


def fetch(url, token):
    req = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + token,
        "Accept": "application/json",
        "User-Agent": "oztv-dns-sync",
    })
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.loads(r.read().decode("utf-8"))


def main():
    token = os.environ.get("MEGAOTT_TOKEN", "").strip()
    if not token:
        print("MEGAOTT_TOKEN absent", file=sys.stderr)
        return 1

    subs = []
    page = 1
    while True:
        data = fetch("%s?page=%d" % (API, page), token)
        subs.extend(data.get("data", []))
        last = int(data.get("last_page") or 1)
        if page >= last:
            break
        page += 1

    hosts = {}
    for s in subs:
        u = (s.get("username") or "").strip().lower()
        d = (s.get("dns_link") or "").strip()
        if not u or not d:
            continue
        hosts[hashlib.sha256(u.encode("utf-8")).hexdigest()] = {
            "dns": d,
            "tv": (s.get("dns_link_for_samsung_lg") or "").strip(),
            "exp": (s.get("expiring_at") or "")[:10],
        }

    try:
        with open(OUT, "r", encoding="utf-8") as f:
            old = json.load(f)
    except Exception:
        old = {}

    if old.get("hosts") == hosts:
        print("dns.json inchange (%d comptes)" % len(hosts))
        return 0

    out = {
        "updated": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "count": len(hosts),
        "hosts": hosts,
    }
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print("dns.json mis a jour (%d comptes)" % len(hosts))
    return 0


if __name__ == "__main__":
    sys.exit(main())
