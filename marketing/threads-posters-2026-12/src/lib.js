// Спільне для серії: небо сайту (site/js/sky.js) одним кадром, зерно, підпис, квиток.
const $=(h)=>{const t=document.createElement('template');t.innerHTML=h.trim();return t.content.firstElementChild};
const ico=(n,c='')=>`<svg class="${c}" viewBox="0 0 24 24"><use href="#i-${n}"/></svg>`;
function sky(A,B,C,D,seed=0,lift=0){
 const c=document.body.appendChild($('<canvas id="sky" width="1600" height="900"></canvas>')),gl=c.getContext('webgl',{preserveDrawingBuffer:true});
 const F=`precision highp float;uniform vec2 R;uniform float t,l;uniform vec3 A,B,C,D;
 float h(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
 float n(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*f*(f*(f*6.-15.)+10.);return mix(mix(h(i),h(i+vec2(1,0)),f.x),mix(h(i+vec2(0,1)),h(i+vec2(1,1)),f.x),f.y);}
 float f(vec2 p){float s=0.,a=.5;for(int i=0;i<4;i++){s+=a*n(p);p=mat2(1.6,1.2,-1.2,1.6)*p+7.3;a*=.5;}return s;}
 void main(){vec2 u=gl_FragCoord.xy/R;vec2 p=vec2((u.x-.5)*R.x/R.y,u.y);vec2 q=vec2(p.x*.8,p.y*2.3);float w=f(q+vec2(t,-t*.4));float v=f(q*1.25+vec2(w*1.9-t,w*1.1));
 float y=u.y+l+(v-.47)*.42+(w-.47)*.16;vec3 c=mix(D,C,smoothstep(-.08,.26,y));c=mix(c,B,smoothstep(.2,.56,y));c=mix(c,A,smoothstep(.5,.98,y));
 c+=C*smoothstep(.5,.78,v)*smoothstep(.95,.1,u.y)*.26;c-=.05*smoothstep(.5,.2,v);gl_FragColor=vec4(c,1.);}`;
 const p=gl.createProgram();for(const[k,s]of[[gl.VERTEX_SHADER,'attribute vec2 p;void main(){gl_Position=vec4(p,0,1);}'],[gl.FRAGMENT_SHADER,F]]){const o=gl.createShader(k);gl.shaderSource(o,s);gl.compileShader(o);gl.attachShader(p,o)}
 gl.linkProgram(p);gl.useProgram(p);gl.bindBuffer(gl.ARRAY_BUFFER,gl.createBuffer());gl.bufferData(gl.ARRAY_BUFFER,new Float32Array([-1,-1,3,-1,-1,3]),gl.STATIC_DRAW);gl.enableVertexAttribArray(0);gl.bindAttribLocation(p,0,'p');gl.vertexAttribPointer(gl.getAttribLocation(p,'p'),2,gl.FLOAT,false,0,0);
 gl.viewport(0,0,1600,900);const U=n=>gl.getUniformLocation(p,n);gl.uniform2f(U('R'),1600,900);gl.uniform1f(U('t'),seed);gl.uniform1f(U('l'),lift);
 [A,B,C,D].forEach((x,i)=>gl.uniform3fv(U('ABCD'[i]),x.match(/\w\w/g).map(v=>parseInt(v,16)/255)));gl.drawArrays(gl.TRIANGLES,0,3);
}
const ticket=(g,cat,t,place,time,day,css)=>`<div class="tk g-${g}" style="${css}"><div><p class="s"><b>${time}</b><i>${day}</i></p><p class="f"><i>${cat}</i><b>${t}</b><u>${place}</u></p></div></div>`;
function finish(head,note='події міста й люди, з якими піти'){
 document.body.append($(`<h1>${head}</h1>`),$(`<div class="foot"><span><svg viewBox="4 2 16 20"><path fill="currentColor" d="M12 21C12 21 4.8 13.6 4.8 9.4 4.8 5.4 8 2.8 12 2.8s7.2 2.6 7.2 6.6C19.2 13.6 12 21 12 21Z"/><circle cx="12" cy="9.4" r="2.7" fill="#E0582F"/></svg>Поряд</span><small>${note}</small></div>`),
 $('<svg class="grain" width="1600" height="900"><filter id="gr"><feTurbulence type="fractalNoise" baseFrequency=".8" numOctaves="2" seed="4"/><feColorMatrix type="saturate" values="0"/></filter><rect width="1600" height="900" filter="url(#gr)"/></svg>'));
}
