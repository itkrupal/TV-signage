"""Administrator authentication: scrypt password hashes, server-side sessions, throttling."""
from __future__ import annotations

import hashlib
import hmac
import secrets
import threading
import time

from .db import Database, now
from .web import HTTPError

SCRYPT_N, SCRYPT_R, SCRYPT_P = 2 ** 14, 8, 1
COOKIE = "kpcc_session"
MIN_PASSWORD = 8


def hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    dk = hashlib.scrypt(password.encode(), salt=salt, n=SCRYPT_N, r=SCRYPT_R, p=SCRYPT_P, dklen=32)
    return f"scrypt${SCRYPT_N}${SCRYPT_R}${SCRYPT_P}${salt.hex()}${dk.hex()}"


def verify_password(password: str, stored: str) -> bool:
    try:
        algo, n, r, p, salt, digest = stored.split("$")
        if algo != "scrypt":
            return False
        dk = hashlib.scrypt(password.encode(), salt=bytes.fromhex(salt), n=int(n), r=int(r), p=int(p),
                            dklen=len(bytes.fromhex(digest)))
        return hmac.compare_digest(dk.hex(), digest)
    except (ValueError, TypeError):
        return False


def _token_hash(token: str) -> str:
    return hashlib.sha256(token.encode()).hexdigest()


def validate_new_password(pw: str) -> None:
    if not isinstance(pw, str) or len(pw) < MIN_PASSWORD:
        raise HTTPError(400, f"Password must be at least {MIN_PASSWORD} characters")
    if len(pw) > 256:
        raise HTTPError(400, "Password is too long")


class Auth:
    def __init__(self, db: Database, config):
        self.db = db
        self.config = config
        self._failures: dict[str, list[float]] = {}
        self._lock = threading.Lock()

    # ------------------------------------------------------------ bootstrap
    def ensure_admin(self) -> str | None:
        """Create the initial admin with a random password. Returns it (only once)."""
        if self.db.value("SELECT COUNT(*) FROM users"):
            return None
        password = secrets.token_urlsafe(9)
        self.db.insert("users", {"username": "admin", "password_hash": hash_password(password),
                                 "must_change": 1, "created_at": now()})
        f = self.config.config_dir / "initial-admin-password.txt"
        f.write_text(f"KPCC Signage initial administrator login\nusername: admin\npassword: {password}\n"
                     "You will be asked to change it after the first login.\n")
        f.chmod(0o600)
        return password

    def reset_password(self, username: str, password: str) -> None:
        validate_new_password(password)
        row = self.db.one("SELECT id FROM users WHERE username=?", (username,))
        if row:
            self.db.update("users", row["id"], {"password_hash": hash_password(password), "must_change": 0})
            self.db.execute("DELETE FROM sessions WHERE user_id=?", (row["id"],))
        else:
            self.db.insert("users", {"username": username, "password_hash": hash_password(password),
                                     "must_change": 0, "created_at": now()})

    # --------------------------------------------------------------- login
    def _throttled(self, ip: str) -> bool:
        cutoff = time.time() - 300
        with self._lock:
            hits = [t for t in self._failures.get(ip, []) if t > cutoff]
            self._failures[ip] = hits
            return len(hits) >= 8

    def _fail(self, ip: str):
        with self._lock:
            self._failures.setdefault(ip, []).append(time.time())

    def login(self, username: str, password: str, ip: str, user_agent: str, remember: bool):
        if self._throttled(ip):
            raise HTTPError(429, "Too many failed attempts. Try again in a few minutes.")
        user = self.db.one("SELECT * FROM users WHERE username=?", (username or "",))
        if not user or not verify_password(password or "", user["password_hash"]):
            self._fail(ip)
            time.sleep(0.4)
            raise HTTPError(401, "Invalid username or password")
        with self._lock:
            self._failures.pop(ip, None)
        token = secrets.token_urlsafe(32)
        hours = 24 * 30 if remember else float(self.config.get("session_hours", 12))
        self.db.insert("sessions", {"token_hash": _token_hash(token), "user_id": user["id"], "created_at": now(),
                                    "expires_at": now() + hours * 3600, "ip": ip,
                                    "user_agent": (user_agent or "")[:200]})
        self.db.update("users", user["id"], {"last_login": now()})
        self.db.execute("DELETE FROM sessions WHERE expires_at < ?", (now(),))
        return token, hours * 3600, self.public_user(user)

    def logout(self, token: str | None):
        if token:
            self.db.execute("DELETE FROM sessions WHERE token_hash=?", (_token_hash(token),))

    def user_for_token(self, token: str | None) -> dict | None:
        if not token:
            return None
        row = self.db.one("SELECT u.*, s.expires_at FROM sessions s JOIN users u ON u.id=s.user_id "
                          "WHERE s.token_hash=?", (_token_hash(token),))
        if not row or row["expires_at"] < now():
            return None
        return self.public_user(row)

    def change_password(self, user_id: int, current: str, new: str):
        user = self.db.one("SELECT * FROM users WHERE id=?", (user_id,))
        if not user or not verify_password(current or "", user["password_hash"]):
            raise HTTPError(400, "Current password is incorrect")
        validate_new_password(new)
        if new == current:
            raise HTTPError(400, "The new password must differ from the current one")
        self.db.update("users", user_id, {"password_hash": hash_password(new), "must_change": 0})
        init = self.config.config_dir / "initial-admin-password.txt"
        if init.exists():
            init.unlink()

    @staticmethod
    def public_user(u: dict) -> dict:
        return {"id": u["id"], "username": u["username"], "must_change": bool(u["must_change"]),
                "last_login": u.get("last_login")}
