#include <metal_stdlib>
#include <metal_raytracing>
using namespace metal;
using namespace raytracing;

struct U {
  float4 camPos, camR, camU, camF;      // w: tanHalfW, tanHalfH, aperture, focus
  float4 phC, phR, phU, phN;            // w: mode (0 plain, 1 window, 2 alive), halfW, halfH, corner
  float4 lamp, lampE;                   // w: radius, -
  float4 grid, grid2;                   // x0,cw,ch,cols | rows, glowL, nGlowA, nGlowB
  float4 bulb[3]; float4 bulbE;         // w of bulbE: room on
  float4 tkC, tkR, tkU;                 // w: on, halfW, halfH
  float4 misc;                          // time, seed, spp, sampleBase
  float4 res;                           // w, h, stamp, fade
  float4 ui;                            // дотик x, y (частки екрана), час (<0 нема), експозиція
  float4 skyTop, skyHor;
  float4 lamp2;                         // другий ліхтар, біля пекарні
  float4 shot;                          // екран a, екран b, наплив, непрозорість
};
struct Inst { float4 c0, c1, c2, c3; uint mesh, mat; float seed, wet; };
struct Vtx { packed_float3 p; packed_float3 n; float mat; float pad; };

constexpr sampler rep(filter::linear, address::repeat);
constexpr sampler clampS(filter::linear, address::clamp_to_zero);
constexpr sampler edgeS(filter::linear, address::clamp_to_edge);

enum { M_BRICK = 0, M_MORTAR, M_GROUND, M_PLASTER, M_WOOD, M_CERAMIC, M_METAL, M_BREAD, M_GLASS, M_PANE, M_TICKET, M_EMIT, M_SKY, M_DARK };

struct Rng { uint s; };
static float rnd(thread Rng& r) {
  r.s = r.s * 747796405u + 2891336453u;
  uint w = ((r.s >> ((r.s >> 28u) + 4u)) ^ r.s) * 277803737u;
  w = (w >> 22u) ^ w;
  return float(w) * 2.3283064e-10f;
}
static uint hashu(uint x) { x ^= x >> 16; x *= 0x7feb352du; x ^= x >> 15; x *= 0x846ca68bu; x ^= x >> 16; return x; }
static float h11(float p) { return fract(sin(p * 127.1f) * 43758.5453f); }
static float3 onb(float3 n, float3 v) {
  float s = n.z >= 0 ? 1.0f : -1.0f, a = -1.0f / (s + n.z), b = n.x * n.y * a;
  return v.x * float3(1 + s * n.x * n.x * a, s * b, -s * n.x) + v.y * float3(b, s + n.y * n.y * a, -n.y) + v.z * n;
}
static float3 cosDir(float3 n, thread Rng& r) {
  float a = 6.2831853f * rnd(r), u = rnd(r), s = sqrt(u);
  return normalize(onb(n, float3(cos(a) * s, sin(a) * s, sqrt(max(0.0f, 1 - u)))));
}

struct Ctx {
  constant U& u;
  device const float2* cellsA; device const float2* cellsB;
  device const uint* listA; device const uint* listB;
  device const Inst* instA; device const Inst* instB;
  device const Vtx* vtx; device const uint* idx; device const uint2* mesh;
  instance_acceleration_structure asA, asB;
  texture3d<float> noise; texture2d<float> ticket; texture2d<float> ticket2;
};

struct Hit { float t; float3 p, n, op, on; uint mat; float seed; float2 uv; float3 e; };

static int cellAt(constant U& u, float x, float y) {
  int j = int(floor(y / u.grid.z));
  if (j < 0 || j >= int(u.grid2.x)) return -1;
  float off = (j & 1) ? 0.5f : 0.0f;
  int i = int(floor((x - u.grid.x) / u.grid.y + off));
  if (i < 0 || i >= int(u.grid.w)) return -1;
  return j * int(u.grid.w) + i;
}
static float2 cellCenter(constant U& u, int c) {
  int cols = int(u.grid.w), j = c / cols, i = c % cols;
  float off = (j & 1) ? 0.5f : 0.0f;
  return float2(u.grid.x + (float(i) + 0.5f - off) * u.grid.y, (float(j) + 0.5f) * u.grid.z);
}

static float3 sky(constant U& u, float3 d) {
  float h = saturate(d.y * 1.15f);
  float3 c = mix(u.skyHor.rgb, u.skyTop.rgb, pow(h, 0.55f));
  // тепла смуга міста за спиною камери
  c += float3(1.0f, 0.52f, 0.22f) * 0.10f * exp(-abs(d.y - 0.03f) * 9.0f) * saturate(d.z * 0.9f + 0.2f);
  return d.y < 0 ? u.skyHor.rgb * 0.25f : c;
}

static bool sphereHit(float3 o, float3 d, float4 s, thread float& t) {
  float3 q = o - s.xyz; float b = dot(q, d), c = dot(q, q) - s.w * s.w, h = b * b - c;
  if (h < 0) return false;
  float k = -b - sqrt(h);
  if (k > 1e-3f && k < t) { t = k; return true; }
  return false;
}
static bool ticketHit(thread const Ctx& c, float3 o, float3 d, thread float& t, thread float2& uv, thread float4& col) {
  if (c.u.tkC.w < 0.5f) return false;
  float3 n = cross(c.u.tkR.xyz, c.u.tkU.xyz);
  float dn = dot(n, d); if (abs(dn) < 1e-5f) return false;
  float k = dot(c.u.tkC.xyz - o, n) / dn;
  if (k < 1e-3f || k > t) return false;
  float3 q = o + d * k - c.u.tkC.xyz;
  float2 l = float2(dot(q, c.u.tkR.xyz) / c.u.tkR.w, dot(q, c.u.tkU.xyz) / c.u.tkU.w);
  if (any(abs(l) > 1)) return false;
  uv = float2(l.x * 0.5f + 0.5f, 0.5f - l.y * 0.5f);
  col = c.ticket.sample(clampS, uv, level(0));
  if (col.a < 0.5f) return false;
  t = k; return true;
}

static bool shadowed(thread const Ctx& c, bool alive, float3 o, float3 d, float tmax, bool skipMortar) {
  if (!skipMortar && abs(d.z) > 1e-6f) {
    float t = (-0.008f - o.z) / d.z;
    if (t > 1e-4f && t < tmax) {
      float3 p = o + d * t; int k = cellAt(c.u, p.x, p.y);
      if (k >= 0 && (alive ? c.cellsB[k].y : c.cellsA[k].y) < 0.5f) return true;
    }
  }
  if (d.y < 0) { float t = -o.y / d.y; if (t > 1e-4f && t < tmax) return true; }
  if (alive) { float t = tmax; float2 uv; float4 col; if (ticketHit(c, o, d, t, uv, col)) return true; }
  ray r(o, d, 1e-4f, tmax);
  intersector<triangle_data, instancing> it; it.accept_any_intersection(true); it.assume_geometry_type(geometry_type::triangle); it.force_opacity(forced_opacity::opaque);
  auto h = alive ? it.intersect(r, c.asB) : it.intersect(r, c.asA);
  return h.type != intersection_type::none;
}

static Hit trace(thread const Ctx& c, bool alive, float3 o, float3 d) {
  Hit h; h.t = 1e9f; h.mat = M_SKY; h.e = 0; h.seed = 0; h.uv = 0; h.op = 0; h.on = 0; h.n = -d; h.p = o + d * 100;
  constant U& u = c.u;
  if (d.y < -1e-6f) { float t = -o.y / d.y; if (t > 1e-3f && o.z + d.z * t > -0.13f) { h.t = t; h.mat = M_GROUND; h.n = float3(0, 1, 0); } }
  if (abs(d.z) > 1e-6f) {
    float t = (-0.008f - o.z) / d.z;
    if (t > 1e-3f && t < h.t) {
      float3 p = o + d * t; int k = cellAt(u, p.x, p.y);
      if (k >= 0) {
        float2 cv = alive ? c.cellsB[k] : c.cellsA[k];
        if (cv.y < 0.5f) { h.t = t; h.mat = M_MORTAR; h.n = float3(0, 0, d.z < 0 ? 1 : -1); h.e = float3(1.0f, 0.55f, 0.20f) * u.grid2.y * cv.x; }
      }
    }
  }
  float ts = h.t;
  if (sphereHit(o, d, u.lamp, ts) || sphereHit(o, d, u.lamp2, ts)) { h.t = ts; h.mat = M_EMIT; h.e = u.lampE.rgb; }
  if (alive && u.bulbE.w > 0.5f) for (int i = 0; i < 3; i++) if (sphereHit(o, d, u.bulb[i], ts)) { h.t = ts; h.mat = M_EMIT; h.e = u.bulbE.rgb; }
  if (alive) { float2 uv; float4 col; if (ticketHit(c, o, d, ts, uv, col)) { h.t = ts; h.mat = M_TICKET; float3 n = cross(u.tkR.xyz, u.tkU.xyz); h.n = dot(n, d) < 0 ? n : -n; h.uv = uv; h.e = 0; } }

  ray r(o, d, 1e-3f, h.t);
  intersector<triangle_data, instancing> it; it.assume_geometry_type(geometry_type::triangle); it.force_opacity(forced_opacity::opaque);
  auto x = alive ? it.intersect(r, c.asB) : it.intersect(r, c.asA);
  if (x.type != intersection_type::none) {
    device const Inst& in = alive ? c.instB[x.instance_id] : c.instA[x.instance_id];
    uint2 mi = c.mesh[in.mesh]; uint b = mi.x + x.primitive_id * 3;
    device const Vtx& v0 = c.vtx[mi.y + c.idx[b]]; device const Vtx& v1 = c.vtx[mi.y + c.idx[b + 1]]; device const Vtx& v2 = c.vtx[mi.y + c.idx[b + 2]];
    float2 bc = x.triangle_barycentric_coord; float w = 1 - bc.x - bc.y;
    float3 n = float3(v0.n) * w + float3(v1.n) * bc.x + float3(v2.n) * bc.y;
    h.op = float3(v0.p) * w + float3(v1.p) * bc.x + float3(v2.p) * bc.y; h.on = normalize(n);
    h.n = normalize(in.c0.xyz * h.on.x + in.c1.xyz * h.on.y + in.c2.xyz * h.on.z);
    if (dot(h.n, d) > 0) h.n = normalize(h.n - 2.02f * dot(h.n, d) * d);
    h.t = x.distance; h.mat = in.mat == 99u ? uint(v0.mat + 0.5f) : in.mat; h.seed = in.seed; h.e = 0; h.uv = float2(in.wet, 0);
  }
  h.p = o + d * h.t;
  return h;
}

static float fbm(texture3d<float> nz, float3 p) {
  return nz.sample(rep, p, level(0)).r * 0.5f + nz.sample(rep, p * 2.03f + 0.37f, level(0)).r * 0.27f + nz.sample(rep, p * 4.1f + 0.71f, level(0)).r * 0.15f + nz.sample(rep, p * 8.3f + 0.13f, level(0)).r * 0.08f;
}

struct Mat { float3 alb; float rough; float f0; float metal; };

static Mat shade(thread const Ctx& c, thread Hit& h, bool detail) {
  Mat m; m.alb = 0.5f; m.rough = 1; m.f0 = 0.04f; m.metal = 0;
  texture3d<float> nz = c.noise;
  switch (h.mat) {
    case M_BRICK: {
      float s = h.seed; float3 q = h.op * 2.1f + float3(s * 17.0f, s * 31.0f, s * 7.0f);
      float a = fbm(nz, q), fine = nz.sample(rep, q * 9.0f, level(0)).r;
      float r1 = h11(s * 91.7f), r2 = h11(s * 47.3f + 1.7f);
      float3 y1 = float3(0.56f, 0.385f, 0.185f), y2 = float3(0.47f, 0.285f, 0.13f), y3 = float3(0.36f, 0.19f, 0.10f), y4 = float3(0.63f, 0.48f, 0.28f);
      float3 base = r1 < 0.45f ? mix(y1, y2, r2) : r1 < 0.78f ? mix(y2, y4, r2 * 0.8f) : r1 < 0.93f ? mix(y2, y3, r2) : y3 * (0.55f + 0.5f * r2);
      base *= 0.62f + 0.75f * a;
      base = mix(base, base * float3(0.35f, 0.33f, 0.32f), smoothstep(0.58f, 0.72f, fbm(nz, q * 0.6f + 5.0f)) * 0.7f);   // нагар
      base = mix(base, float3(0.62f, 0.58f, 0.50f), smoothstep(0.62f, 0.74f, fbm(nz, q * 1.4f + 9.0f)) * 0.35f);        // висоли
      base *= 1.0f - 0.32f * smoothstep(0.60f, 0.70f, fine);                                                            // пори
      // бруд і волога великими плямами за місцем на стіні
      float big = fbm(nz, float3(h.p.xy * 0.012f, 0.3f)); base *= 0.72f + 0.62f * big;
      base *= mix(0.55f, 1.0f, smoothstep(0.0f, 0.9f, h.p.y + 0.4f * (a - 0.5f)));
      base = mix(base, float3(0.60f, 0.50f, 0.37f) * (0.55f + 0.75f * a), 0.45f * h.uv.x) * (1 + 0.75f * h.uv.x); m.alb = min(base, 0.86f); m.rough = 0.85f;
      if (detail) {
        float e = 0.0045f; float3 g;
        float k0 = fbm(nz, q * 1.6f) + 0.35f * fine;
        g.x = fbm(nz, (q + float3(e, 0, 0) * 2.1f) * 1.6f) + 0.35f * nz.sample(rep, (q + float3(e, 0, 0)) * 9.0f, level(0)).r - k0;
        g.y = fbm(nz, (q + float3(0, e, 0) * 2.1f) * 1.6f) + 0.35f * nz.sample(rep, (q + float3(0, e, 0)) * 9.0f, level(0)).r - k0;
        g.z = fbm(nz, (q + float3(0, 0, e) * 2.1f) * 1.6f) + 0.35f * nz.sample(rep, (q + float3(0, 0, e)) * 9.0f, level(0)).r - k0;
        h.n = normalize(h.n - g * 3.2f);
      }
    } break;
    case M_MORTAR: {
      float a = fbm(nz, h.p * 1.7f), f = nz.sample(rep, h.p * 11.0f, level(0)).r;
      m.alb = float3(0.33f, 0.30f, 0.265f) * (0.55f + 0.6f * a) * (0.75f + 0.5f * f);
    } break;
    case M_GROUND: {
      float2 g = h.p.xz * float2(1 / 0.40f, 1 / 0.40f); float row = floor(g.y); g.x += fmod(abs(row), 2.0f) * 0.5f;
      float2 id = floor(g), f = fract(g); float s = h11(dot(id, float2(1.3f, 7.7f)));
      float edge = min(min(f.x, 1 - f.x), min(f.y, 1 - f.y)); float joint = smoothstep(0.006f, 0.022f, edge);
      float a = fbm(nz, h.p * 1.3f + s), b = fbm(nz, float3(h.p.x * 0.020f, 0.2f, h.p.z * 0.032f));
      float fine = nz.sample(rep, h.p * 7.0f, level(0)).r;
      float puddle = smoothstep(0.50f, 0.56f, b + (1 - joint) * 0.03f);
      m.alb = float3(0.115f, 0.112f, 0.108f) * (0.6f + 0.55f * a + 0.35f * s) * mix(0.45f, 1.0f, joint) * mix(1.0f, 0.55f, puddle);
      m.rough = mix(0.16f + 0.26f * fine, 0.015f, puddle); m.f0 = mix(0.035f, 0.022f, puddle);
      if (detail) {
        float2 tilt = (float2(h11(dot(id, float2(3.1f, 1.7f))), h11(dot(id, float2(5.3f, 2.9f)))) - 0.5f) * 0.022f;
        float e = 0.01f; float k = nz.sample(rep, h.p * 3.0f, level(0)).r;
        float2 gr = float2(nz.sample(rep, (h.p + float3(e, 0, 0)) * 3.0f, level(0)).r - k, nz.sample(rep, (h.p + float3(0, 0, e)) * 3.0f, level(0)).r - k);
        float2 wv = float2(sin(h.p.x * 31 + c.u.misc.x * 2.2f + h.p.z * 17), cos(h.p.z * 29 - c.u.misc.x * 1.9f + h.p.x * 13)) * 0.0022f;
        float2 nn = mix(tilt + gr * 0.55f, wv, puddle); h.n = normalize(float3(-nn.x, 1, -nn.y));
      }
    } break;
    case M_PLASTER: m.alb = float3(0.60f, 0.36f, 0.20f) * (0.75f + 0.5f * fbm(nz, h.p * 0.9f)); break;
    case M_WOOD: {
      float g = nz.sample(rep, float3(h.p.x * 0.35f, h.p.y * 5.0f, h.p.z * 5.0f), level(0)).r;
      m.alb = mix(float3(0.36f, 0.20f, 0.10f), float3(0.58f, 0.36f, 0.19f), g); m.rough = 0.42f; m.f0 = 0.04f;
    } break;
    case M_CERAMIC: m.alb = float3(0.78f, 0.74f, 0.67f); m.rough = 0.12f; m.f0 = 0.045f; break;
    case M_METAL: m.alb = float3(0.10f, 0.105f, 0.11f); m.rough = 0.38f; m.f0 = 0.10f; break;
    case M_BREAD: { float a = fbm(nz, h.op * 3.0f + h.seed); m.alb = mix(float3(0.50f, 0.22f, 0.065f), float3(0.74f, 0.46f, 0.19f), smoothstep(0.35f, 0.7f, a)); m.rough = 0.6f; } break;
    case M_GLASS: m.alb = float3(0.55f, 0.36f, 0.16f); m.rough = 0.05f; m.f0 = 0.05f; break;
    case M_PANE: { float cu = 0.75f + 0.25f * sin(h.p.x * 46.0f); h.e = float3(1.0f, 0.56f, 0.25f) * 0.55f * cu * h.seed; m.alb = 0.05f; } break;
    case M_TICKET: {
      float4 a = c.ticket.sample(clampS, h.uv, level(0)), b = c.ticket2.sample(clampS, h.uv, level(0));
      float3 q = mix(a.rgb, b.rgb, 0.0f); m.alb = q * q * (0.6f + 0.4f * q); h.e = m.alb * 0.55f; m.rough = 0.8f;
    } break;
    case M_DARK: m.alb = 0.012f; break;
    default: break;
  }
  return m;
}

static float3 nee(thread const Ctx& c, bool alive, float3 p, float3 n, thread Rng& r) {
  constant U& u = c.u;
  uint nG = uint(alive ? u.grid2.w : u.grid2.z); bool room = alive && u.bulbE.w > 0.5f;
  bool inside = p.z < -0.02f;
  float wl = inside ? 0.12f : 0.42f, wr = room ? (inside ? 0.8f : 0.33f) : 0, wg = nG > 0 ? 0.36f : 0; float s = wl + wr + wg; wl /= s; wr /= s; wg /= s;
  float x = rnd(r);
  if (x < wl + wr) {
    bool L = x < wl; int k = L ? 0 : min(2, int(rnd(r) * 3)); float near1 = p.x < 2.16f ? 0.85f : 0.15f; bool one = rnd(r) < near1; float4 sp = L ? (one ? u.lamp : u.lamp2) : u.bulb[k]; float3 E = L ? u.lampE.rgb : u.bulbE.rgb; float pk = L ? wl * (one ? near1 : 1 - near1) : wr / 3;
    float3 w = sp.xyz - p; float d2 = dot(w, w), dl = sqrt(d2); w /= dl;
    float sin2 = min(0.9999f, sp.w * sp.w / d2), cm = sqrt(1 - sin2);
    float ct = 1 - rnd(r) * (1 - cm), st = sqrt(max(0.0f, 1 - ct * ct)), ph = 6.2831853f * rnd(r);
    float3 wi = normalize(onb(w, float3(cos(ph) * st, sin(ph) * st, ct))); float cs = dot(n, wi); if (cs <= 0) return 0;
    if (L && wi.y < 0.10f && p.y > sp.y) return 0;   // плафон прикриває згори
    if (shadowed(c, alive, p + n * 6e-4f, wi, dl - sp.w * 1.05f, false)) return 0;
    return E * cs * (6.2831853f * (1 - cm)) / 3.14159265f / pk;
  }
  device const float2* cells = alive ? c.cellsB : c.cellsA; device const uint* list = alive ? c.listB : c.listA;
  int cols = int(u.grid.w), rows = int(u.grid2.x); int cc = cellAt(u, p.x, p.y); int ci = cc < 0 ? -99 : cc % cols, cj = cc < 0 ? -99 : cc / cols;
  bool nearW = cc >= 0 && abs(p.z) < 0.45f; int cell;
  if (nearW && rnd(r) < 0.5f) { int a = ci + int(rnd(r) * 5) - 2, b = cj + int(rnd(r) * 5) - 2; if (a < 0 || b < 0 || a >= cols || b >= rows) return 0; cell = b * cols + a; }
  else cell = int(list[min(nG - 1, uint(rnd(r) * nG))]);
  float2 cv = cells[cell]; if (cv.x <= 0 || cv.y > 0.5f) return 0;
  bool nb = nearW && abs(cell % cols - ci) <= 2 && abs(cell / cols - cj) <= 2;
  float pdfC = nearW ? 0.5f / nG + (nb ? 0.5f / 25 : 0) : 1.0f / nG;
  // точка на шві довкола цеглини
  float cw = u.grid.y, ch = u.grid.z, g = 0.006f; float2 ce = cellCenter(u, cell); float lenH = cw * 2, lenV = (ch - 2 * g) * 2; float z = rnd(r) * (lenH + lenV); float2 q;
  if (z < lenH) q = float2((rnd(r) - 0.5f) * cw, (z < cw ? 1 : -1) * (ch * 0.5f - rnd(r) * g)); else q = float2((z - lenH < lenV * 0.5f ? 1 : -1) * (cw * 0.5f - rnd(r) * g), (rnd(r) - 0.5f) * (ch - 2 * g));
  float area = (lenH + lenV) * g;
  float3 lp = float3(ce + q, -0.0075f), w = lp - p; float d2 = max(dot(w, w), 1e-6f), dl = sqrt(d2); w /= dl; float cs = dot(n, w), cl = -w.z; if (cs <= 0 || cl <= 0) return 0;
  if (shadowed(c, alive, p + n * 4e-4f, w, dl - 6e-4f, true)) return 0;
  float3 L = float3(1.0f, 0.55f, 0.20f) * u.grid2.y * cv.x;
  return min(L * cs * cl * area / max(d2, 2e-5f) / 3.14159265f / (pdfC * wg), 60.0f);
}

static float4 snow(constant U& u, float3 o, float3 d, float tmax, float time) {
  float df = dot(d, u.camF.xyz); if (df < 0.05f) return 0;
  float4 acc = 0; float dist = 0.9f;
  for (int k = 0; k < 11; k++, dist *= 1.32f) {
    float t = dist / df; if (t > tmax) break;
    float3 p = o + d * t; if (p.y < 0.02f || p.z < 0.03f) continue;
    float cs = 0.16f + 0.055f * dist; float2 q = float2(p.x + time * 0.22f + sin(time * 0.8f + k) * 0.05f + k * 3.17f, p.y + time * (0.85f + 0.05f * k) + k * 1.31f) / cs;
    float2 id = floor(q); uint h = hashu(uint(int(id.x) * 73856093) ^ uint(int(id.y) * 19349663) ^ uint(k * 83492791));
    if ((h & 3u) != 0u) continue;
    float2 off = float2(float((h >> 8) & 255u), float((h >> 16) & 255u)) / 255.0f * 0.7f + 0.15f;
    float rad = (0.0022f + 0.0022f * float((h >> 24) & 255u) / 255.0f); float r = length((fract(q) - off) * cs);
    if (r < rad) {
      float3 l = u.lamp.xyz - p, l2 = u.lamp2.xyz - p; float d2 = min(dot(l, l), dot(l2, l2)) + 0.05f;
      float3 E = u.lampE.rgb * (u.lamp.w * u.lamp.w / d2) * 0.45f + mix(u.skyHor.rgb, u.skyTop.rgb, 0.5f) * 0.75f;
      float a = 0.85f * smoothstep(rad, rad * 0.35f, r); acc.rgb += (1 - acc.a) * a * E; acc.a += (1 - acc.a) * a;
    }
  }
  return acc;
}

static float rrect(float2 p, float2 b, float r) { float2 q = abs(p) - b + r; return length(max(q, 0.0f)) + min(max(q.x, q.y), 0.0f) - r; }

kernel void render(uint2 gid [[thread_position_in_grid]], constant U& u [[buffer(0)]],
  device const float2* cellsA [[buffer(1)]], device const float2* cellsB [[buffer(2)]], device const uint* listA [[buffer(3)]], device const uint* listB [[buffer(4)]],
  device const Inst* instA [[buffer(5)]], device const Inst* instB [[buffer(6)]], device const Vtx* vtx [[buffer(7)]], device const uint* idx [[buffer(8)]], device const uint2* mesh [[buffer(9)]],
  instance_acceleration_structure asA [[buffer(10)]], instance_acceleration_structure asB [[buffer(11)]],
  texture3d<float> noise [[texture(0)]], texture2d<float> ticket [[texture(1)]], texture2d<float> ticket2 [[texture(2)]],
  texture2d<float, access::read_write> acc [[texture(3)]], texture2d<float, access::read_write> aAlb [[texture(4)]], texture2d<float, access::read_write> aNrm [[texture(5)]], texture2d<float, access::read_write> aDir [[texture(6)]]) {
  if (gid.x >= uint(u.res.x) || gid.y >= uint(u.res.y)) return;
  Ctx c{u, cellsA, cellsB, listA, listB, instA, instB, vtx, idx, mesh, asA, asB, noise, ticket, ticket2};
  int spp = int(u.misc.z); float4 L4 = 0, A4 = 0, N4 = 0, D4 = 0;
  for (int s = 0; s < spp; s++) {
    Rng r{hashu(gid.x + gid.y * 8192u) ^ hashu(uint(u.misc.w) + uint(s) + uint(u.misc.y) * 4099u)};
    float2 px = (float2(gid) + float2(rnd(r), rnd(r))) / u.res.xy * 2 - 1; px.y = -px.y;
    float3 dc = float3(px.x * u.camPos.w, px.y * u.camR.w, 1);
    float la = 6.2831853f * rnd(r), lr = sqrt(rnd(r)) * u.camU.w; float2 lens = float2(cos(la), sin(la)) * lr;
    float3 oc = float3(lens, 0); dc = normalize(dc * u.camF.w - oc);
    float3 o = u.camPos.xyz + u.camR.xyz * oc.x + u.camU.xyz * oc.y, d = normalize(u.camR.xyz * dc.x + u.camU.xyz * dc.y + u.camF.xyz * dc.z);
    bool alive = u.phC.w > 1.5f; float region = alive ? 1 : 0;
    if (u.phC.w > 0.5f && u.phC.w < 1.5f) {
      float3 n = u.phN.xyz; float k = dot(u.phC.xyz - oc, n) / dot(dc, n); float3 q = oc + dc * k - u.phC.xyz; float2 l = float2(dot(q, u.phR.xyz), dot(q, u.phU.xyz));
      float2 b = float2(u.phR.w, u.phU.w); float sd = rrect(l, b, u.phN.w); float bez = b.x * 0.030f, rim = b.x * 0.022f;
      if (sd < rim) {
        if (sd < -bez) { alive = true; region = 1; }
        else {
          // корпус: чорна рамка екрана й титановий кант, що ловить небо та ліхтар
          float3 col = float3(0.0035f);
          if (sd > -0.002f) { float2 g = normalize(l / b * float2(1, 1) + 1e-4f); float e = saturate((sd + 0.002f) / (rim + 0.002f)); float br = 0.35f + 0.65f * pow(1 - abs(e * 2 - 1), 2.0f);
            col = (mix(u.skyHor.rgb, u.skyTop.rgb, 0.5f + 0.5f * g.y) * 0.75f + u.lampE.rgb * 0.0016f * pow(saturate(dot(g, normalize(float2(-0.7f, 0.7f)))), 3.0f)) * br * float3(0.75f, 0.73f, 0.70f); }
          L4 += float4(col, dot(col, col)); A4 += float4(1, 1, 1, 2); N4 += float4(0, 0, 1, 1); continue;
        }
      }
    }
    float3 T = 1, L = 0, dir0 = 0; bool spec = true; float time = u.misc.x;
    for (int b = 0; b < 5; b++) {
      Hit h = trace(c, alive, o, d);
      if (b == 0) {
        float4 sn = snow(u, o, d, h.mat == M_SKY ? 60.0f : h.t, time + rnd(r) * u.res.z); dir0 = sn.rgb; T *= 1 - sn.a;
      }
      if (h.mat == M_SKY) {
        float3 e = o.z < -0.02f && b > 0 ? float3(0) : sky(u, d); L += T * e; if (b == 0) { A4 += float4(1, 1, 1, region); N4 += float4(-d, 60); } break;
      }
      if (h.mat == M_EMIT) { if (spec) L += T * min(h.e, b == 0 ? 40.0f : 14.0f); if (b == 0) { A4 += float4(1, 1, 1, region); N4 += float4(-d, h.t); } break; }
      Mat m = shade(c, h, b < 2);
      bool gl = h.mat == M_GROUND || m.rough < 0.45f;
      if (b == 0) { A4 += float4(gl || h.mat == M_MORTAR || h.mat == M_TICKET || h.mat == M_PANE ? float3(1) : max(m.alb, 0.02f), region); N4 += float4(h.n, h.t); }
      if (any(h.e > 0) && (spec || h.mat != M_MORTAR)) L += T * h.e;
      float3 n = h.n, v = -d; float nv = saturate(dot(n, v));
      float F = m.f0 + (1 - m.f0) * pow(1 - nv, 5.0f); float pS = m.rough < 0.5f ? clamp(F * 2.0f, 0.12f, 0.92f) : 0.0f;
      if (rnd(r) < pS) {
        float a = m.rough * m.rough; float u1 = rnd(r), ph = 6.2831853f * rnd(r); float ct = sqrt((1 - u1) / (1 + (a * a - 1) * u1)), st = sqrt(max(0.0f, 1 - ct * ct));
        float3 hv = normalize(onb(n, float3(cos(ph) * st, sin(ph) * st, ct))); float3 w = reflect(d, hv); if (dot(w, n) <= 0) break;
        T *= F / pS; spec = true; o = h.p + n * 5e-4f; d = w;
      } else {
        T *= m.alb * (1 - F) / (1 - pS); if (max3(T.x, T.y, T.z) < 0.002f) break;
        float3 e = nee(c, alive, h.p, n, r); if (b > 0) e = min(e, 6.0f); L += T * e;
        spec = false; o = h.p + n * 5e-4f; d = cosDir(n, r);
      }
      if (b >= 2) { float q = clamp(max3(T.x, T.y, T.z) * 1.6f, 0.05f, 0.95f); if (rnd(r) > q) break; T /= q; }
    }
    L = min(L, 40.0f); if (any(isnan(L)) || any(isinf(L))) L = 0;
    L4 += float4(L, dot(L, float3(0.3f, 0.6f, 0.1f)) * dot(L, float3(0.3f, 0.6f, 0.1f))); D4.rgb += dir0;
  }
  acc.write(acc.read(gid) + L4, gid); aAlb.write(aAlb.read(gid) + A4, gid); aNrm.write(aNrm.read(gid) + N4, gid); aDir.write(aDir.read(gid) + D4, gid);
}

kernel void resolve(uint2 g [[thread_position_in_grid]], constant float4& k [[buffer(0)]], texture2d<float, access::read> acc [[texture(0)]], texture2d<float, access::read_write> alb [[texture(1)]], texture2d<float, access::read_write> nrm [[texture(2)]], texture2d<float, access::write> out [[texture(3)]]) {
  if (g.x >= out.get_width() || g.y >= out.get_height()) return;
  float n = k.x; float4 c = acc.read(g) / n, a = alb.read(g) / n, m = nrm.read(g) / n; float3 q = max(a.rgb, 0.02f);
  float l = dot(c.rgb, float3(0.3f, 0.6f, 0.1f)); float var = max(0.0f, c.a - l * l) / n / pow(dot(q, float3(0.3f, 0.6f, 0.1f)), 2.0f);
  alb.write(float4(q, a.a), g); nrm.write(m, g); out.write(float4(c.rgb / q, var), g);
}
kernel void atrous(uint2 g [[thread_position_in_grid]], constant float4& k [[buffer(0)]], texture2d<float, access::read> in [[texture(0)]], texture2d<float, access::read> alb [[texture(1)]], texture2d<float, access::read> nrm [[texture(2)]], texture2d<float, access::write> out [[texture(3)]]) {
  int W = out.get_width(), H = out.get_height(); if (int(g.x) >= W || int(g.y) >= H) return;
  const float w[3] = {0.375f, 0.25f, 0.0625f}; int st = int(k.x); float4 c = in.read(g), n0 = nrm.read(g); float rg = alb.read(g).a; float3 lw = float3(0.3f, 0.6f, 0.1f);
  float v = 0, vw = 0; for (int y = -1; y <= 1; y++) for (int x = -1; x <= 1; x++) { int2 q = clamp(int2(g) + int2(x, y), int2(0), int2(W - 1, H - 1)); float ww = (x == 0 ? 2 : 1) * (y == 0 ? 2 : 1); v += in.read(uint2(q)).a * ww; vw += ww; }
  float sl = k.y * sqrt(max(v / vw, 1e-9f)) + 1e-5f, l0 = dot(c.rgb, lw); float4 s = 0; float sw = 0, sv = 0;
  for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
    int2 q = int2(g) + int2(x, y) * st; if (any(q < 0) || q.x >= W || q.y >= H) continue; float4 cc = in.read(uint2(q)), n = nrm.read(uint2(q));
    float ww = w[abs(x)] * w[abs(y)] * pow(saturate(dot(normalize(n0.xyz + 1e-5f), normalize(n.xyz + 1e-5f))), 48.0f) * exp(-abs(n.w - n0.w) / (0.012f * n0.w * max(1.0f, float(st) * 0.5f) + 1e-4f)) * exp(-abs(dot(cc.rgb, lw) - l0) / sl) * (abs(alb.read(uint2(q)).a - rg) < 0.2f ? 1 : 0);
    s.rgb += cc.rgb * ww; sv += cc.a * ww * ww; sw += ww;
  }
  out.write(sw > 1e-6f ? float4(s.rgb / sw, sv / (sw * sw)) : c, g);
}
kernel void remod(uint2 g [[thread_position_in_grid]], constant float4& k [[buffer(0)]], texture2d<float, access::read> in [[texture(0)]], texture2d<float, access::read> alb [[texture(1)]], texture2d<float, access::read> dir [[texture(2)]], texture2d<float, access::write> out [[texture(3)]]) {
  if (g.x >= out.get_width() || g.y >= out.get_height()) return; out.write(float4(in.read(g).rgb * alb.read(g).rgb + dir.read(g).rgb / k.x, 1), g);
}
static float3 aces(float3 v) {
  const float3x3 a = float3x3(float3(0.59719f, 0.07600f, 0.02840f), float3(0.35458f, 0.90834f, 0.13383f), float3(0.04823f, 0.01566f, 0.83777f));
  const float3x3 b = float3x3(float3(1.60475f, -0.10208f, -0.00327f), float3(-0.53108f, 1.10813f, -0.07276f), float3(-0.07367f, -0.00605f, 1.07602f));
  v = a * v; v = (v * (v + 0.0245786f) - 0.000090537f) / (v * (0.983729f * v + 0.4329510f) + 0.238081f); return saturate(b * v);
}
kernel void finish(uint2 g [[thread_position_in_grid]], constant U& u [[buffer(0)]], texture2d<float> hdr [[texture(0)]], texture2d<float> b1 [[texture(1)]], texture2d<float> b2 [[texture(2)]], texture2d<float> b3 [[texture(3)]], texture2d_array<float> shots [[texture(4)]], texture2d<float, access::write> out [[texture(5)]]) {
  float2 sz = float2(out.get_width(), out.get_height()); if (g.x >= uint(sz.x) || g.y >= uint(sz.y)) return; float2 uv = (float2(g) + 0.5f) / sz;
  float3 c = hdr.sample(edgeS, uv).rgb * 0.86f + b1.sample(edgeS, uv).rgb * 0.07f + b2.sample(edgeS, uv).rgb * 0.045f + b3.sample(edgeS, uv).rgb * 0.025f;
  float2 q = uv * 2 - 1; c *= 1 - 0.20f * smoothstep(0.5f, 1.5f, length(q * float2(0.8f, 1)));
  c = aces(c * u.ui.w); c = pow(c, float3(1 / 2.2f)); c = mix(c, c * c * (3 - 2 * c), 0.18f);
  if (u.phC.w > 0.5f && u.phC.w < 1.5f) {
    float3 dc = float3(q.x * u.camPos.w, -q.y * u.camR.w, 1); float k = dot(u.phC.xyz, u.phN.xyz) / dot(dc, u.phN.xyz); float3 p = dc * k - u.phC.xyz; float2 l = float2(dot(p, u.phR.xyz) / u.phR.w, dot(p, u.phU.xyz) / u.phR.w);
    float2 island = l - float2(0, u.phU.w / u.phR.w - 0.17f); float px = 2.0f / (sz.x * u.phR.w / (u.phC.z * u.camPos.w)); c = mix(c, float3(0.012f), 1 - smoothstep(-px, px, rrect(island, float2(0.17f, 0.052f), 0.052f)));
    // справжній екран застосунку поверх стіни; координати — частки екрана від лівого верхнього кута
    float inner = 1 - 0.030f; float2 s = float2(l.x / inner * 0.5f + 0.5f, 0.5f - l.y / (u.phU.w / u.phR.w - 0.030f) * 0.5f);
    if (all(s > 0) && all(s < 1) && u.shot.w > 0) {
      float4 a = shots.sample(clampS, s, uint(u.shot.x)), b = shots.sample(clampS, s, uint(u.shot.y)), t = mix(a, b, u.shot.z) * u.shot.w; c = c * (1 - t.a) + t.rgb;
      if (u.ui.z >= 0) { float r = length((s - u.ui.xy) * float2(1, 2.174f)), e = u.ui.z; c = mix(c, float3(1.0f, 0.97f, 0.93f), 0.55f * smoothstep(0.055f + 0.05f * e, 0.045f + 0.03f * e, r) * (1 - e)); }
    }
  }
  uint h = hashu(g.x + g.y * 4096u + uint(u.misc.y) * 7919u); float gr = (float(h & 65535u) / 65535.0f + float(h >> 16) / 65535.0f - 1.0f) * 0.030f; c += gr * (1 - 0.6f * dot(c, float3(0.333f)));
  out.write(float4(saturate(c * (1 - u.res.w)), 1), g);
}
