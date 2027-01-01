// Токен провайдера APNs (docs/push-setup.md). Apple приймає на з'єднанні новий токен не частіше ніж раз на 20 хвилин,
// інакше 429 TooManyProviderTokenUpdates, а екземплярів функції в розсилці багато й кожен підписує сам. Тому токен — чиста
// функція від часу: `iat` — початок півгодини, а підпис має бути детермінованим (RFC 6979). WebCrypto підписує щоразу
// інакше, тож він тут не годиться. Без імпортів Deno: перевірка — node apns.test.mjs поруч.

const WINDOW_S = 30 * 60;

export function apnsWindow(now: number): number {
  return Math.floor(now / 1000 / WINDOW_S) * WINDOW_S;
}

export async function apnsToken(
  pem: string, keyId: string, teamId: string, iat: number, sign: (input: Uint8Array, key: Uint8Array) => Uint8Array,
): Promise<string> {
  // Ключ .p8 у секреті буває з буквальними `\n` замість переносів.
  const body = pem.replace(/\\n/g, "\n").replace(/-----[^-]+-----/g, "").replace(/\s+/g, "");
  const pk = await crypto.subtle.importKey("pkcs8", bytes(body), { name: "ECDSA", namedCurve: "P-256" }, true, ["sign"]);
  const { d } = await crypto.subtle.exportKey("jwk", pk);
  const part = (value: unknown) => b64url(new TextEncoder().encode(JSON.stringify(value)));
  const input = `${part({ alg: "ES256", kid: keyId })}.${part({ iss: teamId, iat })}`;
  return `${input}.${b64url(sign(new TextEncoder().encode(input), bytes(d!.replace(/-/g, "+").replace(/_/g, "/"))))}`;
}

const bytes = (base64: string) => Uint8Array.from(atob(base64), (c) => c.charCodeAt(0));
const b64url = (b: Uint8Array) => btoa(String.fromCharCode(...b)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
