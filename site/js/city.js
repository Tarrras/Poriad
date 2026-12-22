// Нічне місто в 3D (DESIGN.md, «Сайт»): справжні будинки OpenStreetMap, а над кожним місцем, де щось відбувається, —
// промінь кольору жанру; що більше там подій, то він вищий. Один модуль на два екрани: політ до подій вечора на головній
// (js/home.js) і подія організатора, яка загоряється в місті (js/maker.js). Мапа не ловить ні пальця, ні колеса.
import { mapStyle, CATEGORIES } from "./poriad.js?v=47";
import { still } from "./live.js?v=47";

let libre = null;
export const loadLibre = () => libre ??= new Promise((resolve, reject) => {
  const css = Object.assign(document.createElement("link"), { rel: "stylesheet", href: "vendor/maplibre-gl@4.7.1/maplibre-gl.css" });
  const js = Object.assign(document.createElement("script"), { src: "vendor/maplibre-gl@4.7.1/maplibre-gl.js" });
  js.onload = resolve;
  js.onerror = () => { libre = null; reject(new Error("maplibre")); };
  document.head.append(css, js);
});

const EARTH = 40075016.686;
const X = (lng) => (lng + 180) / 360;
const Y = (lat) => (1 - Math.log(Math.tan(Math.PI / 4 + (lat * Math.PI) / 360)) / Math.PI) / 2;
const metre = (lat) => 1 / (EARTH * Math.cos((lat * Math.PI) / 180));

/** Колір жанру з CSS (`.g-*`): мапа й квитки не розійдуться. */
const tone = {};
function toneOf(category) {
  if (tone[category]) return tone[category];
  const probe = document.body.appendChild(Object.assign(document.createElement("i"), { className: `g-${CATEGORIES[category] ? category : "none"}` }));
  probe.style.color = "var(--g)";
  const rgb = getComputedStyle(probe).color.match(/[\d.]+/g).slice(0, 3).map((n) => n / 255);
  probe.remove();
  return tone[category] = CATEGORIES[category] ? rgb : [1, .87, .66];
}

/** Стіна з вікнами: рідкі теплі вікна на темному. Дах — окремий шар зверху, бо візерунок MapLibre кладе й на нього. */
function windows() {
  const size = 256, cell = 16, c = Object.assign(document.createElement("canvas"), { width: size, height: size }), g = c.getContext("2d");
  g.fillStyle = "#17171C";
  g.fillRect(0, 0, size, size);
  let seed = 7;
  const random = () => (seed = (seed * 16807) % 2147483647) / 2147483647;
  for (let y = 0; y < size; y += cell) for (let x = 0; x < size; x += cell) {
    const lit = random();
    g.fillStyle = lit > .92 ? "#FFD9A0" : lit > .8 ? "#CF9550" : lit > .7 ? "#6B5033" : "#1E1E24";
    g.fillRect(x + 4, y + 4, 8, 9);
  }
  return g.getImageData(0, 0, size, size);
}

function nightStyle() {
  const style = mapStyle(true);
  const paint = { ground: { "background-color": "#0B0B0F" }, park: { "fill-color": "#0E1311" }, woodland: { "fill-color": "#0E1311" },
    water: { "fill-color": "#13222C" }, waterway: { "line-color": "#13222C" },
    "road-minor": { "line-color": "#2B2420" }, "road-major": { "line-color": "#8A6233" }, "road-motorway": { "line-color": "#A3743A" } };
  style.layers = style.layers.filter((l) => paint[l.id]).map((l) => ({ ...l, paint: { ...l.paint, ...paint[l.id] } }));
  // Відсвіт ліхтарів під великими вулицями.
  const at = style.layers.findIndex((l) => l.id === "road-major"), road = style.layers[at];
  style.layers.splice(at, 0, { ...road, id: "road-glow", paint: { "line-color": "#C4863C", "line-opacity": .22, "line-blur": 12,
    "line-width": ["interpolate", ["exponential", 1.4], ["zoom"], 12, 10, 17, 46] } });
  const height = ["coalesce", ["get", "render_height"], 8], solid = ["!=", ["get", "hide_3d"], true];
  const box = { type: "fill-extrusion", source: "openmaptiles", "source-layer": "building", minzoom: 13, filter: solid };
  style.layers.push(
    { ...box, id: "walls", paint: { "fill-extrusion-pattern": "windows", "fill-extrusion-height": height, "fill-extrusion-base": ["coalesce", ["get", "render_min_height"], 0], "fill-extrusion-opacity": 1 } },
    { ...box, id: "roofs", paint: { "fill-extrusion-color": "#24242B", "fill-extrusion-height": ["+", height, .8], "fill-extrusion-base": height, "fill-extrusion-opacity": 1 } });
  style.light = { anchor: "viewport", color: "#FFE9CF", intensity: .28, position: [1.3, 200, 40] };
  return style;
}

const FACE = '"Sofia Sans Condensed"';
function program(gl, vertex, fragment) {
  const prog = gl.createProgram();
  for (const [type, text] of [[gl.VERTEX_SHADER, vertex], [gl.FRAGMENT_SHADER, fragment]]) {
    const s = gl.createShader(type);
    gl.shaderSource(s, text);
    gl.compileShader(s);
    gl.attachShader(prog, s);
  }
  gl.linkProgram(prog);
  if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) console.warn("city", gl.getProgramInfoLog(prog));
  return prog;
}

const VERTEX = `precision highp float;
attribute vec2 a_at; attribute vec3 a_q; attribute vec3 a_c; attribute vec3 a_k;
uniform mat4 u_m; uniform vec4 u_v; uniform float u_t;
varying vec3 v_q; varying vec3 v_c; varying float v_a;
void main() {
  float g = clamp((u_t - a_k.y) / 1500., 0., 1.); g = 1. - pow(1. - g, 3.);
  vec4 p = u_m * vec4(a_at, 0., 1.);
  if (a_q.z < .5) {
    p = mix(p, u_m * vec4(a_at, a_k.x * g, 1.), a_q.y);
    p.x += a_q.x * max(a_k.z * 46. * u_v.x, 9. * u_v.y * p.w);
  } else {
    float r = max(a_k.z * 150. * u_v.x, 16. * u_v.y * p.w);
    p.xy += vec2(a_q.x, (a_q.y * 2. - 1.) * u_v.z * .6) * r;
  }
  v_q = a_q; v_c = a_c; v_a = g;
  gl_Position = p;
}`;
const FRAGMENT = `precision highp float;
varying vec3 v_q; varying vec3 v_c; varying float v_a;
void main() {
  vec3 c; float i;
  if (v_q.z < .5) {
    float x = v_q.x * v_q.x, up = 1. - v_q.y, core = exp(-x * 130.), glow = exp(-x * 9.) * .34 * (1. - x);
    c = mix(v_c, vec3(1., .97, .9), core * .8 * up);
    i = (core * 1.1 + glow) * pow(up, 1.35) * smoothstep(0., .015, v_q.y + .01);
  } else {
    float d = length(vec2(v_q.x, v_q.y * 2. - 1.));
    c = mix(v_c, vec3(1., .95, .85), exp(-d * d * 90.));
    i = (exp(-d * d * 7.) * .5 + exp(-d * d * 120.)) * smoothstep(1., .5, d);
  }
  gl_FragColor = vec4(c * i * v_a, 0.);
}`;

/** Шар променів. Координати — від `origin`, інакше на близькому плані float32 тремтить на метри. */
function beamLayer(origin) {
  let O, unit, gl, prog, buffer, verts = new Float32Array(0), half = 0, stale = true, map;
  const move = (to) => { O = [X(to.lng), Y(to.lat)]; unit = metre(to.lat); };
  move(origin);
  const at = {}, uni = {};
  const layer = {
    id: "beams", type: "custom", renderingMode: "3d", matrix: null, move,
    set(list, now) {
      const quads = [[], []];
      for (const b of list) for (const kind of [1, 0]) for (const [u, v] of [[-1, 0], [1, 0], [1, 1], [-1, 0], [1, 1], [-1, 1]]) {
        quads[1 - kind].push(X(b.lng) - O[0], Y(b.lat) - O[1], u, v, kind, ...b.color, b.height * unit, now + (b.delay ?? 0), b.size ?? 1);
      }
      verts = new Float32Array([...quads[0], ...quads[1]]);
      half = quads[0].length / 11;
      stale = true;
      map?.triggerRepaint();
    },
    /** Екранна точка вершини променя: до неї чіпляється квиток. */
    top(b) {
      const m = layer.matrix;
      if (!m) return null;
      const p = [X(b.lng) - O[0], Y(b.lat) - O[1], b.height * unit], v = (r) => m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r];
      const w = v(3), { clientWidth, clientHeight } = map.getContainer();
      return w > 0 ? { x: (v(0) / w + 1) / 2 * clientWidth, y: (1 - v(1) / w) / 2 * clientHeight, w } : null;
    },
    onAdd(m, g) {
      map = m; gl = g;
      prog = program(gl, VERTEX, FRAGMENT);
      for (const n of ["a_at", "a_q", "a_c", "a_k"]) at[n] = gl.getAttribLocation(prog, n);
      for (const n of ["u_m", "u_v", "u_t"]) uni[n] = gl.getUniformLocation(prog, n);
      buffer = gl.createBuffer();
    },
    render(_gl, mercator) {
      const m = Array.from(mercator);
      for (let r = 0; r < 4; r++) m[12 + r] += m[r] * O[0] + m[4 + r] * O[1];
      layer.matrix = m;
      if (!verts.length) return;
      gl.useProgram(prog);
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      if (stale) gl.bufferData(gl.ARRAY_BUFFER, verts, gl.STATIC_DRAW);
      stale = false;
      let offset = 0;
      for (const [n, size] of [["a_at", 2], ["a_q", 3], ["a_c", 3], ["a_k", 3]]) {
        gl.enableVertexAttribArray(at[n]);
        gl.vertexAttribPointer(at[n], size, gl.FLOAT, false, 44, offset);
        offset += size * 4;
      }
      const { width, height } = gl.canvas;
      gl.uniformMatrix4fv(uni.u_m, false, new Float32Array(m));
      gl.uniform4f(uni.u_v, Math.hypot(m[0], m[4]) * unit, 2 / (width / devicePixelRatio), width / height, 0);
      gl.uniform1f(uni.u_t, performance.now());
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_COLOR);
      gl.depthMask(false);
      // Сяйво біля землі ллється й поверх сусідніх дахів, а сам промінь ближчий будинок закриває.
      gl.disable(gl.DEPTH_TEST);
      gl.drawArrays(gl.TRIANGLES, 0, half);
      gl.enable(gl.DEPTH_TEST);
      gl.drawArrays(gl.TRIANGLES, half, verts.length / 11 - half);
    },
  };
  return layer;
}

/** Небо й серпанок: заграва міста на обрії тане вгору в ніч і вниз на далекі квартали (туман MapLibre працює лише з рельєфом). */
function hazeLayer() {
  let gl, prog, buffer, at, uni, map;
  return {
    id: "haze", type: "custom", renderingMode: "3d",
    onAdd(m, g) {
      map = m; gl = g;
      prog = program(gl, `attribute vec2 a_p; varying float v; uniform float u_h; void main() { v = a_p.y - u_h; gl_Position = vec4(a_p, 0., 1.); }`,
        `precision highp float; varying float v; void main() {
          vec3 glow = vec3(.36, .235, .16), dusk = vec3(.105, .085, .11), night = vec3(.032, .034, .052);
          vec3 sky = mix(mix(glow, dusk, smoothstep(0., .16, v)), night, smoothstep(.08, .62, v));
          float a = v > 0. ? 1. : exp(v * 7.5) * .92;
          gl_FragColor = vec4(sky * a, a);
        }`);
      at = gl.getAttribLocation(prog, "a_p");
      uni = gl.getUniformLocation(prog, "u_h");
      buffer = gl.createBuffer();
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 1, -1, -1, 1, 1, 1]), gl.STATIC_DRAW);
    },
    render(_gl, m) {
      const b = (map.getBearing() * Math.PI) / 180, x = Math.sin(b), y = -Math.cos(b), w = m[3] * x + m[7] * y;
      if (w <= 0) return;
      const horizon = (m[1] * x + m[5] * y) / w;
      if (horizon > 1.6) return;
      gl.useProgram(prog);
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      gl.enableVertexAttribArray(at);
      gl.vertexAttribPointer(at, 2, gl.FLOAT, false, 0, 0);
      gl.uniform1f(uni, horizon);
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      gl.disable(gl.DEPTH_TEST);
      gl.depthMask(false);
      gl.disable(gl.CULL_FACE);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    },
  };
}

/**
 * Назва міста, що стоїть у самому місті: літери заввишки з пагорб, ближчі будинки їх закривають, промені йдуть перед ними.
 * Суто картинка — слово для читання й пошуку лишається в заголовку сторінки.
 */
function wordLayer() {
  let gl, prog, buffer, texture, map, quad = null, at, uni, born = 0, shape = 1, last = null;
  const layer = {
    id: "word", type: "custom", renderingMode: "3d", alpha: 1, matrix: null,
    /** `view` — вид, з якого читають слово: літери стоять за `far` метрів від його центру й займають `wide` ширини екрана. */
    async set(text, view, { far = 900, wide = .5, high = .4 } = {}) {
      const font = `800 300px ${FACE}`;
      await document.fonts.load(font, text).catch(() => {});
      const c = document.createElement("canvas"), g = c.getContext("2d");
      g.font = font;
      g.letterSpacing = "-6px";
      c.width = Math.ceil(g.measureText(text).width) + 24;
      c.height = 268;
      g.font = font;
      g.letterSpacing = "-6px";
      g.fillStyle = "#fff";
      // Прописні Sofia Sans Condensed: висота ~.7 кегля; «Ї» й «Й» з верхніми знаками теж мають уміститись.
      g.fillText(text, 8, 264);
      shape = c.width / c.height;
      gl.bindTexture(gl.TEXTURE_2D, texture);
      gl.pixelStorei(gl.UNPACK_FLIP_Y_WEBGL, false);
      gl.pixelStorei(gl.UNPACK_PREMULTIPLY_ALPHA_WEBGL, false);
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, c);
      for (const [k, v] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, v);
      last = [view, { far, wide, high }];
      layer.fit();
      born = performance.now();
      map.triggerRepaint();
    },
    /** Метри в пікселі на відстані `far`: камера MapLibre висить за 1,5 висоти екрана від центру виду. */
    fit() {
      if (!last) return;
      const [{ lng, lat, zoom, pitch, bearing }, { far, wide, high }] = last, { clientWidth: w, clientHeight: h } = map.getContainer();
      const u = metre(lat), px = 512 * 2 ** zoom * u, tilt = (pitch * Math.PI) / 180, scale = (px * 1.5 * h) / (1.5 * h + far * px * Math.sin(tilt));
      const tall = Math.min((wide * w) / shape, high * h) / scale, a = (bearing * Math.PI) / 180, half = ((tall * shape) / 2) * u;
      const rx = Math.cos(a) * half, ry = Math.sin(a) * half, top = tall * u;
      quad = { x: X(lng) + Math.sin(a) * far * u, y: Y(lat) - Math.cos(a) * far * u,
        data: new Float32Array([-rx, -ry, 0, 0, 1, rx, ry, 0, 1, 1, -rx, -ry, top, 0, 0, rx, ry, top, 1, 0]) };
    },
    /** Прямокутник слова на екрані: квитки його обходять. */
    box() {
      const m = layer.matrix;
      if (!m || !quad) return null;
      const { clientWidth, clientHeight } = map.getContainer(), at = (i) => {
        const p = quad.data.subarray(i * 5, i * 5 + 3), v = (r) => m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r];
        return [(v(0) / v(3) + 1) / 2 * clientWidth, (1 - v(1) / v(3)) / 2 * clientHeight];
      };
      const [left, bottom] = at(0), [right] = at(1), [, top] = at(2);
      return { left, right, top, bottom };
    },
    onAdd(m, g) {
      map = m; gl = g;
      prog = program(gl, `precision highp float; attribute vec3 a_p; attribute vec2 a_uv; uniform mat4 u_m; varying vec2 v; void main() { v = a_uv; gl_Position = u_m * vec4(a_p, 1.); }`,
        `precision highp float; varying vec2 v; uniform sampler2D u_i; uniform float u_a; void main() { float a = texture2D(u_i, v).a * u_a; gl_FragColor = vec4(mix(vec3(.965, .941, .894), vec3(.62, .47, .37), smoothstep(.3, 1., v.y)) * a, a); }`);
      at = [gl.getAttribLocation(prog, "a_p"), gl.getAttribLocation(prog, "a_uv")];
      uni = ["u_m", "u_i", "u_a"].map((n) => gl.getUniformLocation(prog, n));
      buffer = gl.createBuffer();
      texture = gl.createTexture();
    },
    render(_gl, mercator) {
      if (!quad) return;
      const m = Array.from(mercator);
      for (let r = 0; r < 4; r++) m[12 + r] += m[r] * quad.x + m[4 + r] * quad.y;
      layer.matrix = m;
      if (layer.alpha <= 0) return;
      gl.useProgram(prog);
      gl.bindBuffer(gl.ARRAY_BUFFER, buffer);
      gl.bufferData(gl.ARRAY_BUFFER, quad.data, gl.STATIC_DRAW);
      at.forEach((loc, i) => { gl.enableVertexAttribArray(loc); gl.vertexAttribPointer(loc, i ? 2 : 3, gl.FLOAT, false, 20, i ? 12 : 0); });
      gl.activeTexture(gl.TEXTURE0);
      gl.bindTexture(gl.TEXTURE_2D, texture);
      gl.uniformMatrix4fv(uni[0], false, new Float32Array(m));
      gl.uniform1i(uni[1], 0);
      gl.uniform1f(uni[2], layer.alpha * (still ? 1 : Math.min(1, (performance.now() - born) / 1200)));
      gl.enable(gl.BLEND);
      gl.blendFunc(gl.ONE, gl.ONE_MINUS_SRC_ALPHA);
      gl.enable(gl.DEPTH_TEST);
      gl.depthMask(false);
      gl.disable(gl.CULL_FACE);
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    },
  };
  return layer;
}

/** Події → промені: одне місце — один промінь, вищий за кількістю, спалахують за часом початку. */
export function beamsOf(events) {
  const spots = new Map();
  for (const e of [...events].sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt))) {
    if (e.lat == null || e.lng == null) continue;
    const key = `${e.lat.toFixed(4)},${e.lng.toFixed(4)}`, spot = spots.get(key);
    if (spot) spot.events.push(e);
    else spots.set(key, { lat: e.lat, lng: e.lng, events: [e], color: toneOf(e.category) });
  }
  return [...spots.values()].map((s, i) => ({ ...s, height: 240 + 150 * Math.sqrt(s.events.length), size: Math.min(1.6, .9 + s.events.length * .1), delay: Math.min(i * 60, 2600) }));
}

const mix = (a, b, t) => a + (b - a) * t;
const ease = (t) => t * t * (3 - 2 * t);
/** Між двома видами камера підіймається й сідає, а не їде крізь дахи. */
export function between(a, b, t) {
  const e = ease(t), turn = ((b.bearing - a.bearing + 540) % 360) - 180;
  return { lng: mix(a.lng, b.lng, e), lat: mix(a.lat, b.lat, e), pitch: mix(a.pitch, b.pitch, e), bearing: a.bearing + turn * e,
    zoom: mix(a.zoom, b.zoom, e) - Math.sin(Math.PI * e) * .7, shift: mix(a.shift ?? 0, b.shift ?? 0, e), lift: mix(a.lift ?? 0, b.lift ?? 0, e) };
}

/**
 * `view()` щокадру каже, куди дивитись: { lng, lat, zoom, pitch, bearing, shift, lift } — shift і lift зсувають центр
 * на частку ширини й висоти, щоб місто не ховалось під текстом. Кадри йдуть, лише поки сцена на екрані.
 */
export async function nightCity(container, origin, view) {
  await loadLibre();
  const start = view();
  const map = new maplibregl.Map({ container, style: nightStyle(), center: [start.lng, start.lat], zoom: start.zoom, pitch: start.pitch, bearing: start.bearing,
    interactive: false, maxPitch: 80, attributionControl: { compact: true }, fadeDuration: 0, antialias: true,
    pixelRatio: Math.min(devicePixelRatio, matchMedia("(pointer: coarse)").matches ? 1.5 : 2) });
  map.on("error", (e) => console.warn("map", e.error?.message));
  map.on("styleimagemissing", () => { if (!map.hasImage("windows")) map.addImage("windows", windows(), { pixelRatio: 4 }); });
  await new Promise((resolve) => map.once("load", resolve));
  const layer = beamLayer(origin), word = wordLayer();
  map.addLayer(hazeLayer());
  map.addLayer(word);
  map.addLayer(layer);
  container.querySelector(".maplibregl-compact-show")?.classList.remove("maplibregl-compact-show");

  let now = start, seen = true, frame = 0, busy = performance.now() + 6000, snap = false, drawn = 0, first = 0;
  const after = [];
  function tick() {
    frame = 0;
    if (!seen || document.hidden) return;
    const to = view(), k = still || snap ? 1 : .09, { clientWidth: w, clientHeight: h } = container;
    const turn = ((to.bearing - now.bearing + 540) % 360) - 180;
    const moving = Math.abs(to.lng - now.lng) + Math.abs(to.lat - now.lat) > 2e-6 || Math.abs(to.zoom - now.zoom) + Math.abs(turn) + Math.abs(to.pitch - now.pitch) > .004;
    snap = false;
    now = { lng: mix(now.lng, to.lng, k), lat: mix(now.lat, to.lat, k), zoom: mix(now.zoom, to.zoom, k), pitch: mix(now.pitch, to.pitch, k),
      bearing: now.bearing + turn * k, shift: mix(now.shift ?? 0, to.shift ?? 0, k), lift: mix(now.lift ?? 0, to.lift ?? 0, k) };
    const sx = now.shift * w, sy = now.lift * h;
    map.jumpTo({ center: [now.lng, now.lat], zoom: now.zoom, pitch: now.pitch, bearing: now.bearing,
      padding: { left: Math.max(0, sx), right: Math.max(0, -sx), top: Math.max(0, sy), bottom: Math.max(0, -sy) } });
    for (const f of after) f();
    // Слабкий телефон не встигає 30 кадрів — малюємо грубіше, а не ривками.
    if (++drawn === 40) first = performance.now();
    if (drawn === 100 && performance.now() - first > 2000) map.setPixelRatio(1);
    if (moving || performance.now() < busy) wake();
  }
  // Кадри йдуть, лише поки камера рухається чи промені спалахують: нерухоме місто не гріє телефон.
  const wake = () => { frame ||= requestAnimationFrame(tick); };
  new IntersectionObserver(([e]) => { seen = e.isIntersecting; if (seen) wake(); }).observe(container);
  document.addEventListener("visibilitychange", wake);
  addEventListener("scroll", wake, { passive: true });
  new ResizeObserver(() => { map.resize(); word.fit(); busy = performance.now() + 400; wake(); }).observe(container);
  wake();
  return { map, wake, word, top: layer.top, onFrame: (f) => after.push(f),
    /** Інше місто: стрибок, а не політ через пів країни. */
    move(to) { layer.move(to); snap = true; wake(); },
    light(list) { layer.set(list, still ? -1e6 : performance.now() + 150); busy = performance.now() + 5000; wake(); } };
}
