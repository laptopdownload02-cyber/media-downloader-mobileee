"""Cookie per situs. File JSON diubah ke format Netscape sekali saat impor."""
from __future__ import annotations

import json
import time
from pathlib import Path

from .paths import data_dir

SITES = {
    "youtube": "YouTube",
    "instagram": "Instagram",
    "tiktok": "TikTok",
    "facebook": "Facebook",
    "x": "X (Twitter)",
    "showroom": "SHOWROOM",
    "idn": "IDN",
}
DEFAULT_DOMAIN = {
    "youtube": ".youtube.com",
    "instagram": ".instagram.com",
    "tiktok": ".tiktok.com",
    "facebook": ".facebook.com",
    "x": ".x.com",
    "showroom": ".showroom-live.com",
    "idn": ".idn.app",
}
# nama lama di file cookie v7 / ekspor browser
LEGACY_NAMES = {"x": ("x", "twitter")}


def cookie_path(site: str, root: Path | None = None) -> Path:
    d = (root or data_dir()) / "cookies"
    d.mkdir(parents=True, exist_ok=True)
    return d / f"{site}.txt"


def has_cookies(site: str, root: Path | None = None) -> bool:
    p = cookie_path(site, root)
    return p.exists() and p.stat().st_size > 10


def json_to_netscape(raw, site: str) -> str:
    lines = ["# Netscape HTTP Cookie File", ""]
    if isinstance(raw, dict):  # {nama: nilai}
        domain = DEFAULT_DOMAIN.get(site, "")
        for k, v in raw.items():
            lines.append(f"{domain}\tTRUE\t/\tTRUE\t0\t{k}\t{v}")
    elif isinstance(raw, list):
        for c in raw:
            if not isinstance(c, dict) or not c.get("name"):
                continue
            domain = c.get("domain", "")
            include_sub = "TRUE" if domain.startswith(".") else "FALSE"
            secure = "TRUE" if c.get("secure") else "FALSE"
            try:
                exp = int(float(c.get("expirationDate", c.get("expires", 0)) or 0))
            except (TypeError, ValueError):
                exp = 0
            prefix = "#HttpOnly_" if c.get("httpOnly") else ""
            lines.append(
                f"{prefix}{domain}\t{include_sub}\t{c.get('path', '/')}\t{secure}\t{max(exp, 0)}\t{c['name']}\t{c.get('value', '')}"
            )
    else:
        raise ValueError("Format JSON cookie tidak dikenali")
    return "\n".join(lines) + "\n"


def import_file(site: str, src: str | Path, root: Path | None = None) -> None:
    text = Path(src).read_text(encoding="utf-8", errors="replace")
    stripped = text.lstrip()
    if stripped.startswith(("[", "{")):
        try:
            text = json_to_netscape(json.loads(text), site)
        except json.JSONDecodeError as e:
            raise ValueError(f"JSON tidak valid: {e}") from e
    elif "\t" not in text:
        raise ValueError("File bukan format cookie Netscape maupun JSON")
    cookie_path(site, root).write_text(text, encoding="utf-8")


def migrate_legacy(folders: list[Path], root: Path | None = None) -> list[str]:
    """Impor otomatis file cookie gaya v7 (mis. instagram_cookies_netscape.txt) yang
    ada di samping aplikasi, hanya untuk situs yang belum punya cookie. File kosong dilewati."""
    imported = []
    for site in SITES:
        if has_cookies(site, root):
            continue
        for folder in folders:
            names = [
                n
                for alias in LEGACY_NAMES.get(site, (site,))
                for n in (f"{alias}_cookies_netscape.txt", f"{alias}_cookies.txt", f"{alias}_cookies.json")
            ]
            for name in names:
                f = Path(folder) / name
                try:
                    if f.is_file() and f.stat().st_size > 10:
                        import_file(site, f, root)
                        imported.append(site)
                        break
                except (OSError, ValueError):
                    continue
            if site in imported:
                break
    return imported


def remove(site: str, root: Path | None = None) -> None:
    try:
        cookie_path(site, root).unlink()
    except FileNotFoundError:
        pass


# cookie yang menandakan sudah login (kalau tidak ada, file cookie kemungkinan hanya cookie anonim)
AUTH_COOKIES = {
    "youtube": ("SAPISID", "__Secure-3PSID", "__Secure-1PSID", "LOGIN_INFO"),
    "instagram": ("sessionid",),
    "tiktok": ("sessionid", "sessionid_ss", "sid_tt"),
    "facebook": ("c_user", "xs"),
    "x": ("auth_token",),
    "showroom": (),
    "idn": (),
}
SOON_DAYS = 7


def parse_netscape(text: str) -> list[dict]:
    """[{domain, name, expires}] dari isi file Netscape. expires 0 = cookie sesi (tanpa tanggal kedaluwarsa)."""
    out = []
    for line in text.splitlines():
        line = line.strip()
        if line.startswith("#HttpOnly_"):
            line = line[len("#HttpOnly_"):]
        elif not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) < 7:
            continue
        try:
            exp = int(float(parts[4] or 0))
        except ValueError:
            exp = 0
        out.append({"domain": parts[0], "name": parts[5], "expires": max(0, exp)})
    return out


def inspect(site: str, now: float | None = None, root: Path | None = None) -> dict:
    """Keadaan cookie satu situs, dibaca dari file (tanpa jaringan).

    state: none (belum ada) | ok | soon (login habis dalam {SOON_DAYS} hari) | expired (cookie login sudah kedaluwarsa) |
           anon (ada cookie tapi tidak ada cookie login) | session (cookie sesi, tanpa tanggal)
    """
    now = time.time() if now is None else now
    res = {"state": "none", "count": 0, "until": 0, "auth": []}
    if not has_cookies(site, root):
        return res
    try:
        items = parse_netscape(cookie_path(site, root).read_text(encoding="utf-8", errors="replace"))
    except OSError:
        return res
    res["count"] = len(items)
    if not items:
        return res
    names = AUTH_COOKIES.get(site, ())
    auth = [c for c in items if c["name"] in names]
    res["auth"] = sorted({c["name"] for c in auth})
    pool = auth if names else items
    if names and not auth:
        res["state"] = "anon"
        return res
    dated = [c["expires"] for c in pool if c["expires"] > 0]
    if not dated:
        res["state"] = "session"
        return res
    latest = max(dated)  # cukup satu cookie login yang masih berlaku
    res["until"] = latest
    if latest <= now:
        res["state"] = "expired"
    elif latest - now <= SOON_DAYS * 86400:
        res["state"] = "soon"
    else:
        res["state"] = "ok"
    return res
