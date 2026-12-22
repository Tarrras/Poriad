// Небо головної: шовкові хмари заходу, що з прокруткою переходять у ніч. Малюється в половину роздільності (дрібних деталей
// нема), стоїть, коли сцену не видно або вкладка схована. Без WebGL лишається градієнт із film.css.
const FRAG = `precision highp float;
uniform vec2 R,m;uniform float t;uniform vec3 A,B,C,D;
float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}
float f(vec2 p){float s=0.,a=.5;for(int i=0;i<4;i++){s+=a*n(p);p=mat2(1.6,1.2,-1.2,1.6)*p+7.3;a*=.5;}return s;}
void main(){vec2 u=gl_FragCoord.xy/R;vec2 p=vec2((u.x-.5)*R.x/R.y,u.y)+m*.03;
vec2 q=vec2(p.x*.8,p.y*2.3);float w=f(q+vec2(t*.016,-t*.007));float v=f(q*1.25+vec2(w*1.9-t*.022,w*1.1));
float y=u.y+(v-.47)*.42+(w-.47)*.16;
vec3 c=mix(D,C,smoothstep(-.08,.26,y));c=mix(c,B,smoothstep(.2,.56,y));c=mix(c,A,smoothstep(.5,.98,y));
c+=C*smoothstep(.5,.78,v)*smoothstep(.95,.1,u.y)*.26;c-=.05*smoothstep(.5,.2,v);
c+=(fract(52.9829189*fract(dot(gl_FragCoord.xy,vec2(.06711056,.00583715))))-.5)*.008;gl_FragColor=vec4(c,1.);}`;
const hex = (s) => s.match(/\w\w/g).map((x) => parseInt(x, 16) / 255);

/** `stops` — [момент прокрутки, зеніт, верх, обрій, світло знизу]; `at()` — поточний момент. */
export function sky(canvas, stops, at, calm) {
  const gl = canvas.getContext("webgl", { antialias: false, alpha: false, powerPreference: "low-power" });
  if (!gl) return () => {};
  const pr = gl.createProgram();
  for (const [type, src] of [[gl.VERTEX_SHADER, "attribute vec2 p;void main(){gl_Position=vec4(p,0,1);}"], [gl.FRAGMENT_SHADER, FRAG]]) {
    const s = gl.createShader(type); gl.shaderSource(s, src); gl.compileShader(s); gl.attachShader(pr, s);
  }
  gl.linkProgram(pr);
  if (!gl.getProgramParameter(pr, gl.LINK_STATUS)) return () => {};
  gl.useProgram(pr);
  gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
  const u = Object.fromEntries(["R", "m", "t", "A", "B", "C", "D"].map((k) => [k, gl.getUniformLocation(pr, k)]));
  const keys = stops.map(([s, ...c]) => [s, ...c.map(hex)]);
  const size = () => { const k = innerWidth < 900 ? .4 : .5; canvas.width = Math.round(canvas.clientWidth * k); canvas.height = Math.round(canvas.clientHeight * k); gl.viewport(0, 0, canvas.width, canvas.height); };
  new ResizeObserver(size).observe(canvas); size(); // і зміна вікна, і переїзд полотна у фінал
  canvas.classList.add("on");
  return (now, mx = 0, my = 0) => {
    const s = at(); let i = 0;
    while (i < keys.length - 2 && s > keys[i + 1][0]) i++;
    const [a, b] = [keys[i], keys[i + 1]], x = Math.min(1, Math.max(0, (s - a[0]) / (b[0] - a[0])));
    ["A", "B", "C", "D"].forEach((k, j) => gl.uniform3fv(u[k], a[j + 1].map((v, c) => v + (b[j + 1][c] - v) * x)));
    gl.uniform2f(u.R, canvas.width, canvas.height); gl.uniform2f(u.m, mx, my); gl.uniform1f(u.t, calm ? 40 : 40 + now / 1000);
    gl.drawArrays(gl.TRIANGLES, 0, 3);
  };
}
