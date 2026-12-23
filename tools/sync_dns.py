#!/usr/bin/env python3
"""Recupere les abonnements via l'API MEGA OTT et ecrit dns.json.

dns.json : {"updated": ISO, "checked": AAAA-MM-JJ, "count": N,
            "hosts": {"<sha256(username minuscule)>": {"dns": "...", "tv": "...", "exp": "AAAA-MM-JJ"}}}
Aucun mot de passe ni identifiant en clair n'est ecrit.

Robustesse :
- 3 tentatives par page (delai croissant) avant d'echouer ;
- on n'ecrit le fichier que si TOUTES les pages sont recuperees ;
- "checked" est mis a jour chaque jour -> un commit quotidien garde le depot actif
  (GitHub desactive les workflows planifies apres 60 jours sans commit) ;
- "updated" ne change que quand un DNS change (ou disparait) ;
- en cas de doublon de username, on garde l'abonnement qui expire le plus tard.
"""
import hashlib
import json
import os
import sys
import time
import urllib.request
from datetime import datetime, timezone

API = "https://megaott.net/api/v1/subscriptions"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "dns.json")
ATTEMPTS = 3


def fetch(url, token):
    req = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + token,
        "Accept": "application/json",
        "User-Agent": "oztv-dns-sync",
    })
    with urllib.request.urlopen(req, timeout=40) as r:
        return json.loads(r.read().decode("utf-8"))


def fetch_retry(url, token):
    last = None
    for i in range(ATTEMPTS):
        try:
            return fetch(url, token)
        except Exception as e:  # noqa: BLE001
            last = e
            print("tentative %d/%d echouee : %s" % (i + 1, ATTEMPTS, e), file=sys.stderr)
            if i + 1 < ATTEMPTS:
                time.sleep(5 * (i + 1))
    raise last


def norm_host(d):
    d = (d or "").strip().rstrip("/")
    if d and not d.lower().startswith(("http://", "https://")):
        d = "http://" + d
    return d


def main():
    token = os.environ.get("MEGAOTT_TOKEN", "").strip()
    if not token:
        print("MEGAOTT_TOKEN absent", file=sys.stderr)
        return 1

    subs = []
    page = 1
    while True:
        data = fetch_retry("%s?page=%d" % (API, page), token)
        subs.extend(data.get("data", []))
        last = int(data.get("last_page") or 1)
        if page >= last:
            break
        page += 1

    hosts = {}
    for s in subs:
        u = (s.get("username") or "").strip().lower()
        d = norm_host(s.get("dns_link"))
        if not u or not d:
            continue
        h = hashlib.sha256(u.encode("utf-8")).hexdigest()
        e = {
            "dns": d,
            "tv": norm_host(s.get("dns_link_for_samsung_lg")),
            "exp": (s.get("expiring_at") or "")[:10],
        }
        if h in hosts and hosts[h].get("exp", "") >= e["exp"]:
            continue
        hosts[h] = e

    try:
        with open(OUT, "r", encoding="utf-8") as f:
            old = json.load(f)
    except Exception:
        old = {}

    today = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    changed = old.get("hosts") != hosts
    if not changed and old.get("checked") == today:
        print("dns.json inchange (%d comptes)" % len(hosts))
        return 0

    now = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    out = {
        "updated": now if changed else old.get("updated", now),
        "checked": today,
        "count": len(hosts),
        "hosts": hosts,
    }
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump(out, f, ensure_ascii=False, separators=(",", ":"))
        f.write("\n")
    print("dns.json mis a jour (comptes : %d, dns changes : %s)" % (len(hosts), changed))
    return 0


if __name__ == "__main__":
    sys.exit(main())
