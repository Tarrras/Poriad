// Кабінет організатора (docs/organizers-1.5.md, 1.2): сторінка `poriad.app/kabinet` з Pages. Політику CSP кабінету index.mjs
// збирає з тих самих частин, що й решту (CSP.kabinet).

/** Сторінка з Pages: заголовки безпеки вже стоять, кабінет ще й не індексуємо — там лише вхід і чужі події. */
export function kabinetPage(response) {
  if (!response.headers.get("content-type")?.startsWith("text/html")) return response;
  response.headers.set("x-robots-tag", "noindex, nofollow");
  return response;
}

/**
 * Ключ ліміту на людину: IPv4 як є, IPv6 — мережа /64. Провайдер видає абоненту цілу /64, і нова адреса в ній нічого
 * не коштує, тож ліміт на окрему IPv6 обходився б перебором адрес.
 */
export function clientKey(ip) {
  if (!ip) return "local";
  if (!ip.includes(":") || ip.includes(".")) return ip;
  const [head, tail] = ip.split("::");
  const left = head ? head.split(":") : [];
  const right = tail ? tail.split(":") : [];
  const groups = tail === undefined ? left : [...left, ...Array(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right];
  return `${groups.slice(0, 4).map((g) => parseInt(g || "0", 16).toString(16)).join(":")}::/64`;
}
