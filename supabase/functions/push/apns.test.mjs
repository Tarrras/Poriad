// Токен APNs без Deno: node supabase/functions/push/apns.test.mjs
import assert from "node:assert/strict";
import { createHmac } from "node:crypto";
import { apnsToken, apnsWindow } from "./apns.ts";

const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
const pkcs8 = Buffer.from(await crypto.subtle.exportKey("pkcs8", pair.privateKey)).toString("base64");
// Як у секреті: PEM з буквальними `\n`.
const pem = `-----BEGIN PRIVATE KEY-----\\n${pkcs8.match(/.{1,64}/g).join("\\n")}\\n-----END PRIVATE KEY-----`;
// Замість справжнього підпису — будь-який детермінований: справжній дає @noble/curves, якої в Node тут нема.
const sign = (input, key) => createHmac("sha256", key).update(input).digest();

// Екземпляри функції не бачать одне одного, але в межах півгодини мають отримати той самий токен.
const start = Date.UTC(2027, 0, 1, 15, 0);
const at = (minutes) => apnsToken(pem, "KEY1234567", "TEAM123456", apnsWindow(start + minutes * 60_000), sign);
const tokens = await Promise.all([0, 12, 12, 29.99].map(at));
assert.equal(new Set(tokens).size, 1);

// Наступна півгодина — новий токен; Apple не приймає старших за годину й частіших за раз на 20 хвилин.
assert.notEqual(await at(30), tokens[0]);
assert.equal(apnsWindow(start + 30 * 60_000) - apnsWindow(start), 30 * 60);
assert.ok(apnsWindow(start) * 1000 <= start);

const [h, p, s] = tokens[0].split(".");
const decode = (part) => JSON.parse(Buffer.from(part, "base64url").toString());
assert.deepEqual(decode(h), { alg: "ES256", kid: "KEY1234567" });
assert.deepEqual(decode(p), { iss: "TEAM123456", iat: start / 1000 });
// Підписувач отримує саме закритий ключ із .p8.
const { d } = await crypto.subtle.exportKey("jwk", pair.privateKey);
assert.equal(s, sign(Buffer.from(`${h}.${p}`), Buffer.from(d, "base64url")).toString("base64url"));

console.log("apns.test: ok");
