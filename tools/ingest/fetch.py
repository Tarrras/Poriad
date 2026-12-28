"""Ввічливий HTTP: власний User-Agent, robots.txt, Crawl-delay, умовний GET.

Правила з docs/event-ingestion.md, розділ 8, виконуються буквально, а не «за духом»:
джерело має бачити, хто до нього ходить, і мати змогу нас зупинити одним рядком у robots.txt.
"""
from __future__ import annotations

import gzip
import datetime as dt
import functools
import io
from email.utils import parsedate_to_datetime
import re
import time
import urllib.error
import urllib.parse
import urllib.request
import urllib.robotparser
from dataclasses import dataclass

USER_AGENT = "PoriadBot/0.1 (+https://poriad.app/bot; hello@poriad.app)"
# Більше за будь-яку афішу в рази; межа і для розпакованого gzip, інакше 1 МБ стиснутих нулів — гігабайти.
MAX_BYTES = 10 * 1024 * 1024
ROBOTS_TRIES = 3

_robots_cache: dict[str, urllib.robotparser.RobotFileParser | None] = {}
_robots_errors: dict[str, str] = {}
_last_hit: dict[str, float] = {}


@dataclass
class Response:
    url: str
    status: int
    body: str
    etag: str | None = None
    last_modified: str | None = None
    error: str | None = None
    attempts: int = 1
    retry_after: str | None = None
    final_url: str | None = None           # після переадресацій; None — відповіді не було

    @property
    def not_modified(self) -> bool:
        return self.status == 304


@functools.lru_cache(maxsize=None)
def _rule_regex(path: str) -> re.Pattern:
    """Шлях правила robots.txt як регулярний вираз: `*` — будь-що, `$` у кінці — кінець адреси."""
    anchored = path.endswith("$")
    body = ".*".join(re.escape(part) for part in (path[:-1] if anchored else path).split("*"))
    return re.compile(body + (r"\Z" if anchored else ""))


class _Robots(urllib.robotparser.RobotFileParser):
    """Розбір зі stdlib, а рішення — за правилами Google: `*` і `$` у шляху, виграє найдовше правило, на рівних — Allow.
    Stdlib порівнює лише префікси й бере перше правило, тож `Disallow: /*?page` (lviv.travel) для нього нічого не
    забороняв, а `Allow: /*.jpg` після `Disallow: /` нічого не дозволяв."""

    def can_fetch(self, useragent, url):
        if self.disallow_all:
            return False
        if self.allow_all:
            return True
        if not self.last_checked:
            return False
        entry = next((e for e in self.entries if e.applies_to(useragent)), self.default_entry)
        if entry is None:
            return True
        parts = urllib.parse.urlsplit(url)
        target = urllib.parse.unquote(parts.path or "/") + (f"?{urllib.parse.unquote(parts.query)}" if parts.query else "")
        best = (-1, True)                    # (довжина правила, дозволено); без жодного збігу — дозволено
        for rule in entry.rulelines:
            path = urllib.parse.unquote(rule.path)
            if _rule_regex(path).match(target):
                best = max(best, (len(path), rule.allowance))
        return best[1]


def _robots_for(url: str) -> urllib.robotparser.RobotFileParser | None:
    root = "{0.scheme}://{0.netloc}".format(urllib.parse.urlsplit(url))
    if root in _robots_cache:
        return _robots_cache[root]
    rp = None                                # недоступний robots.txt — не привід вважати, що все дозволено
    for attempt in range(ROBOTS_TRIES):
        if attempt:
            time.sleep(2 ** attempt)
        try:
            req = urllib.request.Request(root + "/robots.txt", headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=20) as r:
                parsed = _Robots(root + "/robots.txt")
                parsed.parse(r.read().decode("utf-8", "replace").splitlines())
            rp = parsed
            _robots_errors.pop(root, None)
            break
        except Exception as exc:
            _robots_errors[root] = f"{type(exc).__name__}: {exc}"
            if isinstance(exc, urllib.error.HTTPError) and exc.code != 429 and exc.code < 500:
                break
    _robots_cache[root] = rp
    return rp


def allowed(url: str) -> bool:
    rp = _robots_for(url)
    return bool(rp and rp.can_fetch(USER_AGENT, url))


def _refusal(url: str) -> str:
    """Чому не йдемо: заборона сайту й тимчасовий збій читання robots.txt — різні новини для звіту."""
    error = _robots_errors.get("{0.scheme}://{0.netloc}".format(urllib.parse.urlsplit(url)))
    return f"robots.txt не прочитано ({error}): {url}" if error else f"robots.txt забороняє {url}"


def crawl_delay(url: str, default: float) -> float:
    rp = _robots_for(url)
    if not rp:
        return default
    try:
        d = rp.crawl_delay(USER_AGENT)
    except Exception:
        d = None
    return max(float(d), default) if d else default


def _throttle(url: str, delay: float) -> None:
    host = urllib.parse.urlsplit(url).netloc
    wait = delay - (time.monotonic() - _last_hit.get(host, 0.0))
    if wait > 0:
        time.sleep(wait)
    _last_hit[host] = time.monotonic()


class _Redirects(urllib.request.HTTPRedirectHandler):
    """Переадресація не обходить robots.txt: новий хост читається за його власними правилами."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if getattr(req, "check_robots", True) and not allowed(newurl):
            raise PermissionError(f"переадресація: {_refusal(newurl)}")
        # Python 3.9 на раннері не знає 308 (є лише з 3.11): для GET це той самий 307.
        new = super().redirect_request(req, fp, 307 if code == 308 else code, msg, headers, newurl)
        if new is not None:
            new.check_robots = getattr(req, "check_robots", True)
        return new

    http_error_308 = urllib.request.HTTPRedirectHandler.http_error_302


_opener = urllib.request.build_opener(_Redirects)


def _read_limited(r) -> bytes | None:
    """Тіло не більше MAX_BYTES, з розпакуванням; None — задовге."""
    raw = r.read(MAX_BYTES + 1)
    if len(raw) <= MAX_BYTES and r.headers.get("Content-Encoding") == "gzip":
        raw = gzip.GzipFile(fileobj=io.BytesIO(raw)).read(MAX_BYTES + 1)
    return raw if len(raw) <= MAX_BYTES else None


def _get_once(url: str, *, delay: float = 2.0, etag: str | None = None,
        last_modified: str | None = None, timeout: int = 60,
        check_robots: bool = True) -> Response:
    """Умовний GET. 304 повертається як є — це найдешевший запуск із можливих."""
    if check_robots and not allowed(url):
        raise PermissionError(_refusal(url))
    _throttle(url, crawl_delay(url, delay))

    headers = {
        "User-Agent": USER_AGENT,
        "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
        "Accept-Encoding": "gzip",
        "Accept-Language": "uk,en;q=0.8",
    }
    if etag:
        headers["If-None-Match"] = etag
    if last_modified:
        headers["If-Modified-Since"] = last_modified

    req = urllib.request.Request(url, headers=headers)
    req.check_robots = check_robots
    try:
        with _opener.open(req, timeout=timeout) as r:
            raw = _read_limited(r)
            if raw is None:
                # 413 не повторюється: та сама сторінка завтра буде такою ж великою.
                return Response(url, 413, "", error=f"відповідь понад {MAX_BYTES} байтів")
            return Response(url, r.status, raw.decode("utf-8", "replace"),
                            r.headers.get("ETag"), r.headers.get("Last-Modified"), final_url=r.geturl())
    except PermissionError:
        raise
    except urllib.error.HTTPError as e:
        if e.code == 304:
            return Response(url, 304, "", etag, last_modified)
        return Response(url, e.code, "", error=str(e), retry_after=e.headers.get("Retry-After"))
    except Exception as exc:
        return Response(url, 0, "", error=f"{type(exc).__name__}: {exc}")


def get(url: str, *, delay: float = 2.0, etag: str | None = None,
        last_modified: str | None = None, timeout: int = 60,
        check_robots: bool = True, retries: int = 2) -> Response:
    """Обмежений повтор; довгий Retry-After повертає помилку замість передчасного повтору."""
    for attempt in range(retries + 1):
        response = _get_once(url, delay=delay, etag=etag, last_modified=last_modified,
                             timeout=timeout, check_robots=check_robots)
        response.attempts = attempt + 1
        if response.status not in {0, 429, 500, 502, 503, 504} or attempt == retries:
            return response
        wait = float(2 ** attempt)
        if response.retry_after:
            try:
                wait = max(wait, float(response.retry_after))
            except ValueError:
                try:
                    retry_at = parsedate_to_datetime(response.retry_after)
                    wait = max(wait, (retry_at - dt.datetime.now(dt.timezone.utc)).total_seconds())
                except (TypeError, ValueError):
                    pass
        if wait > 60:
            return response
        time.sleep(wait)
    raise ValueError("retries must be non-negative")
