// MapLibre для кабінету: вантажиться, лише коли мапа справді потрібна.
let libre = null;
export const loadLibre = () => libre ??= new Promise((resolve, reject) => {
  const css = Object.assign(document.createElement("link"), { rel: "stylesheet", href: "vendor/maplibre-gl@4.7.1/maplibre-gl.css" });
  const js = Object.assign(document.createElement("script"), { src: "vendor/maplibre-gl@4.7.1/maplibre-gl.js" });
  js.onload = resolve;
  js.onerror = () => { libre = null; reject(new Error("maplibre")); };
  document.head.append(css, js);
});
