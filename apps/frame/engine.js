// מנוע העריכה של "פריים": מנתח תמונה, בוחר מראה ומרנדר אותו ב-WebGL2 על המכשיר עצמו.
// שלב 1 (מעבד): ניתוח בגודל קטן - היסטוגרמה, איזון לבן, מסנן מונחה (guided filter) וזוהר.
// שלב 2 (GPU): מעבר אחד על התמונה ברזולוציה מלאה.
const Engine = (() => {
  const LOOKS = {
    cinema:   { name: 'קולנוע', note: 'צללי טורקיז ועור חם', con: .34, sat: .06, vib: .34, teal: .55, sh: [-.075, .008, .058], hi: [.066, .014, -.070], lift: .012, bloom: .30, vig: .34, grain: 0.006, warm: .015, detail: 1.34, bw: 0 },
    epic:     { name: 'אפי', note: 'נופים עמוקים ושמיים עזים', con: .38, sat: .10, vib: .46, teal: .4, sh: [-.030, .004, .030], hi: [.038, .016, -.034], lift: .004, bloom: .22, vig: .30, grain: 0.004, warm: .02, detail: 1.38, bw: 0 },
    gold:     { name: 'שעת זהב', note: 'שמש נמוכה וזוהר רך', con: .24, sat: .05, vib: .30, teal: .12, sh: [.006, -.004, .008], hi: [.115, .034, -.120], lift: .018, bloom: .52, vig: .28, grain: 0.004, warm: .10, detail: 1.23, bw: 0 },
    night:    { name: 'לילה', note: 'שחור עמוק ואורות זוהרים', con: .30, sat: .08, vib: .42, teal: .42, sh: [-.050, -.002, .072], hi: [.050, .004, -.030], lift: .006, bloom: .72, vig: .36, grain: 0.007, warm: -.01, detail: 1.26, bw: 0 },
    film:     { name: 'פילם', note: 'דהוי, רך ונוסטלגי', con: .14, sat: -.24, vib: .16, teal: .22, sh: [-.010, .022, .030], hi: [.050, .034, -.055], lift: .085, bloom: .34, vig: .20, grain: 0.021, warm: .025, detail: 1.11, bw: 0 },
    portrait: { name: 'פורטרט', note: 'גוני עור טבעיים ואור עדין', con: .22, sat: .02, vib: .20, teal: .20, sh: [-.022, .002, .022], hi: [.030, .012, -.022], lift: .014, bloom: .36, vig: .32, grain: 0.004, warm: .02, detail: 1.09, bw: 0 },
    noir:     { name: 'שחור־לבן', note: 'ניגוד חד וגרעין של סרט', con: .46, sat: 0, vib: 0, teal: 0, sh: [0, 0, .008], hi: [.010, .005, 0], lift: .010, bloom: .28, vig: .42, grain: 0.023, warm: 0, detail: 1.52, bw: 1 },
  };

  const VS = `#version 300 es
  in vec2 p; out vec2 v; uniform vec4 crop;
  void main(){ v = crop.xy + vec2(p.x, 1.-p.y)*crop.zw; gl_Position = vec4(p*2.-1.,0,1); }`;

  // ניקוי רעש ודחיסה: מסנן דו-צדדי בכמה סקאלות. רעש צבע מנוקה חזק יותר מרעש בהירות.
  const FC = `#version 300 es
  precision highp float; in vec2 v; out vec4 o;
  uniform sampler2D T; uniform vec2 texel; uniform float sl, sc;
  vec3 yc(vec3 c){ float y = dot(c, vec3(.299,.587,.114)); return vec3(y, c.b-y, c.r-y); }
  void main(){
    vec3 a = yc(texture(T,v).rgb); vec3 s = a; vec2 w = vec2(1.);
    for(int y=-2;y<=2;y++) for(int x=-2;x<=2;x++){
      if((x==0&&y==0) || x*x+y*y>5) continue;
      vec3 n = yc(texture(T, v+vec2(x,y)*texel).rgb), d = n-a;
      float g = exp(-float(x*x+y*y)*.22), e = d.x*d.x;
      float wy = g*exp(-e/(2.*sl*sl)), wc = g*exp(-e/(18.*sl*sl) - dot(d.yz,d.yz)/(2.*sc*sc));
      s += vec3(n.x*wy, n.yz*wc); w += vec2(wy,wc);
    }
    s /= vec3(w.x, w.yy);
    float r = s.x+s.z, b = s.x+s.y; o = vec4(r, (s.x-.299*r-.114*b)/.587, b, 1.);
  }`;

  const FS = `#version 300 es
  precision highp float; precision highp sampler2D;
  in vec2 v; out vec4 o;
  uniform sampler2D T, G, B, C;   // T מקור, C מקור נקי
  uniform vec2 csize, tsize;
  uniform vec4 crop; uniform vec2 texel, outSize;
  uniform vec3 wb, shT, hiT;
  uniform float bp, wp, gam, con, sat, vib, teal, lift, bloom, vig, grain, detail, sharp, bw, amount, light, noise;
  const vec3 W = vec3(.2126,.7152,.0722);
  float lum(vec3 c){ return dot(c,W); }
  float val(vec3 c){ return mix(lum(c), max(c.r,max(c.g,c.b)), .4); }   // בהירות נתפסת: אדום וכחול רוויים לא נחשבים חושך
  // דגימה דו-מעוקבת (Catmull-Rom): הגדלה חדה בלי מדרגות
  vec3 cub(sampler2D S, vec2 uv, vec2 csize){
    vec2 p = uv*csize, q = floor(p-.5)+.5, f = p-q;
    vec2 w0 = f*(-.5+f*(1.-.5*f)), w1 = 1.+f*f*(-2.5+1.5*f), w2 = f*(.5+f*(2.-1.5*f)), w3 = f*f*(-.5+.5*f);
    vec2 w = w1+w2, a = (q-1.)/csize, b = (q+w2/w)/csize, c = (q+2.)/csize;
    vec3 r = texture(S,vec2(b.x,a.y)).rgb*w.x*w0.y + texture(S,vec2(a.x,b.y)).rgb*w0.x*w.y + texture(S,b).rgb*w.x*w.y
           + texture(S,vec2(c.x,b.y)).rgb*w3.x*w.y + texture(S,vec2(b.x,c.y)).rgb*w.x*w3.y;
    return clamp(r/(w.x*w0.y+w0.x*w.y+w.x*w.y+w3.x*w.y+w.x*w3.y),0.,1.);
  }
  float hash(vec2 p){ vec3 q = fract(vec3(p.xyx)*.1031); q += dot(q,q.yzx+33.33); return fract((q.x+q.y)*q.z); }
  float curve(float x){
    x = clamp((x-bp)/(wp-bp), 0., 1.2);
    x = pow(max(x,1e-4), gam*exp2(-light));
    x = x < .8 ? x : .8 + .2*(1.-exp(-(x-.8)/.2))/.632;            // כתף רכה, כמו פילם
    float s = clamp(x,0.,1.); s = s*s*(3.-2.*s);
    return mix(x, s, con);
  }
  void main(){
    vec3 src = cub(T,v,tsize), c = cub(C,v,csize);
    // חידוד בשני רדיוסים, חסום לטווח השכנים כדי שלא ייווצרו הילות
    float L0 = lum(c), m1 = 0., m2 = 0., lo = L0, hi = L0;
    for(int i=0;i<8;i++){
      float an = float(i)*.7853982; vec2 dr = vec2(cos(an),sin(an))*texel;
      float a1 = lum(texture(C,v+dr).rgb); m1 += a1; m2 += lum(texture(C,v+dr*2.6).rgb);
      lo = min(lo,a1); hi = max(hi,a1);
    }
    float d1 = L0-m1/8., d2 = L0-m2/8., real = smoothstep(noise*.7, noise*2.5+.006, abs(d1)+abs(d2)*.5);
    float room = .035+.25*(hi-lo), up = (d1*1.5+d2*.7)*sharp*real;
    c = clamp(c + clamp(up, lo-L0-room, hi-L0+room), 0., 1.);
    // הפרדה בין תאורה לפרטים: הטון משתנה על התאורה, המרקם נשמר ומודגש
    float L = val(c); vec2 ab = texture(G,v).rg;
    float base = clamp(ab.x*L+ab.y, 0., 1.);
    float nL = max(curve(base) + (L-base)*detail, 0.);
    nL = nL < .86 ? nL : .86 + .14*(1.-exp(-(nL-.86)/.14));    // אין שריפה פתאומית בבהירים
    // מסכת גוון עור, כדי לא לצבוע פנים בטורקיז
    float mx = max(c.r,max(c.g,c.b)), mn = min(c.r,min(c.g,c.b)), sa = (mx-mn)/max(mx,.01);
    float hue = (c.g-c.b)/max(mx-mn,.01);
    float skin = step(c.g,c.r)*step(c.b,c.g+.02)*smoothstep(.02,.22,hue)*(1.-smoothstep(.62,.85,hue))*smoothstep(.10,.2,sa)*(1.-smoothstep(.55,.75,sa))*smoothstep(.15,.35,mx);
    c *= wb; float cl = max(val(c),.004);
    c *= min(nL/cl, 5.);
    c = mix(vec3(nL), c, smoothstep(0.,.05,L)*.6+.4);          // פחות רעש צבע בשחורים
    mx = max(c.r,max(c.g,c.b)); float l0;
    l0 = lum(c); if(mx>1.) c = mix(c, vec3(min(l0,1.)), clamp((mx-1.)/max(mx-l0,1e-3),0.,1.));
    // צבע
    mx = max(c.r,max(c.g,c.b)); mn = min(c.r,min(c.g,c.b)); sa = (mx-mn)/max(mx,.01);
    float l = lum(c);
    c = mix(vec3(l), c, 1. + sat + vib*(1.-sa)*(1.-.65*skin));
    float cool = max(min(c.b,c.g*1.15)-c.r,0.)*teal;
    c += vec3(-.10,.16,-.14)*cool*1.6;
    float leaf = max(c.g-max(c.r,c.b),0.)*teal;
    c += vec3(.30,-.42,.06)*leaf;
    c = mix(c, vec3(dot(c,vec3(.36,.52,.12))), bw);
    l = clamp(lum(c),0.,1.);
    c += shT*(1.-l)*(1.-l)*(.25+.75*smoothstep(0.,.18,l))*(1.-.6*skin) + hiT*smoothstep(.35,1.,l)*(1.-.35*l);
    // זוהר סביב מקורות אור
    vec3 bl = texture(B,v).rgb; bl = mix(bl, vec3(lum(bl)), bw);
    c = 1.-(1.-clamp(c,0.,1.))*(1.-clamp(bl*bloom*vec3(1.05,.95,.86),0.,1.));
    c = c*(1.-lift)+lift*vec3(.92,1.,1.08);
    // עדשה וגרעין
    vec2 q = (v-crop.xy)/crop.zw - .5; float ar = outSize.x/outSize.y;
    float r = length(q*(ar>1.?vec2(1.,.8):vec2(.8,1.)))*1.45;
    c *= 1.-vig*smoothstep(.32,1.02,r)*(1.-.35*lum(c));
    float gs = max(max(outSize.x,outSize.y)/1500.,1.);
    vec2 gp = (v-crop.xy)/crop.zw*outSize/gs; vec2 gi = floor(gp), gf = fract(gp);
    float g = mix(mix(hash(gi),hash(gi+vec2(1,0)),gf.x),mix(hash(gi+vec2(0,1)),hash(gi+1.),gf.x),gf.y) + hash(gi+71.) - 1.;
    l = clamp(lum(c),0.,1.);
    c += g*grain*(.35+2.6*l*(1.-l));
    c = mix(src, c, amount) + (hash(gl_FragCoord.xy)-.5)/255.;
    o = vec4(clamp(c,0.,1.),1.);
  }`;

  let gl, cv, P, U, PC, UC, maxTex = 4096;
  // iOS מגביל קנבס ל-16.7 מגה-פיקסל
  const touch = matchMedia('(pointer: coarse)').matches, maxArea = touch ? 16.5e6 : 36e6;
  function init() {
    if (gl && !gl.isContextLost()) return true;
    cv = document.createElement('canvas');
    gl = cv.getContext('webgl2', { alpha: false, antialias: false, preserveDrawingBuffer: true });
    if (!gl) return false;
    const build = fs => {
      const prog = gl.createProgram();
      for (const [t, src] of [[gl.VERTEX_SHADER, VS], [gl.FRAGMENT_SHADER, fs]]) {
        const sh = gl.createShader(t); gl.shaderSource(sh, src); gl.compileShader(sh);
        if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) { console.error(gl.getShaderInfoLog(sh)); return null; }
        gl.attachShader(prog, sh);
      }
      gl.bindAttribLocation(prog, 0, 'p'); gl.linkProgram(prog); return prog;
    };
    const names = prog => new Proxy({}, { get: (m, k) => m[k] ??= gl.getUniformLocation(prog, k) });
    P = build(FS); PC = build(FC); if (!P || !PC) { gl = null; return false; }
    U = names(P); UC = names(PC);
    gl.bindBuffer(gl.ARRAY_BUFFER, gl.createBuffer());
    gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([0, 0, 1, 0, 0, 1, 1, 1]), gl.STATIC_DRAW);
    gl.enableVertexAttribArray(0); gl.vertexAttribPointer(0, 2, gl.FLOAT, false, 0, 0);
    gl.useProgram(P); gl.uniform1i(U.T, 0); gl.uniform1i(U.G, 1); gl.uniform1i(U.B, 2); gl.uniform1i(U.C, 3);
    maxTex = Math.min(8192, gl.getParameter(gl.MAX_TEXTURE_SIZE), ...gl.getParameter(gl.MAX_VIEWPORT_DIMS));
    return true;
  }

  function tex(unit, upload) {
    const t = gl.createTexture(); gl.activeTexture(gl.TEXTURE0 + unit); gl.bindTexture(gl.TEXTURE_2D, t);
    for (const [k, x] of [[gl.TEXTURE_MIN_FILTER, gl.LINEAR], [gl.TEXTURE_MAG_FILTER, gl.LINEAR], [gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE], [gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE]]) gl.texParameteri(gl.TEXTURE_2D, k, x);
    upload(); return t;
  }

  // ממוצע חלון בזמן קבוע לפיקסל
  function box(src, w, h, r) {
    const tmp = new Float32Array(w * h), out = new Float32Array(w * h);
    const pass = (a, b, n, m, sn, sm) => {
      for (let j = 0; j < m; j++) {
        let s = 0, c = 0; const o = j * sm;
        for (let i = 0; i < Math.min(r, n); i++) { s += a[o + i * sn]; c++; }
        for (let i = 0; i < n; i++) {
          if (i + r < n) { s += a[o + (i + r) * sn]; c++; }
          if (i - r - 1 >= 0) { s -= a[o + (i - r - 1) * sn]; c--; }
          b[o + i * sn] = s / c;
        }
      }
    };
    pass(src, tmp, w, h, 1, w); pass(tmp, out, h, w, w, 1); return out;
  }

  // עוצמת הרעש בפועל: סטיית לפלסיאן באזורים החלקים ביותר, בגודל אמיתי
  function noiseOf(source, W, H) {
    const s = Math.min(96, W, H), c = document.createElement('canvas'); c.width = s * 4; c.height = s * 3;
    const x = c.getContext('2d', { willReadFrequently: true });
    for (let j = 0; j < 3; j++) for (let i = 0; i < 4; i++) x.drawImage(source, Math.round((W - s) * (i + .5) / 4), Math.round((H - s) * (j + .5) / 3), s, s, i * s, j * s, s, s);
    const d = x.getImageData(0, 0, s * 4, s * 3).data, w = s * 4, Y = (a, b) => { const i = (b * w + a) * 4; return .299 * d[i] + .587 * d[i + 1] + .114 * d[i + 2]; }, v = [];
    for (let by = 0; by + 16 <= s * 3; by += 16) for (let bx = 0; bx + 16 <= w; bx += 16) {
      let sum = 0, mean = 0;
      for (let b = by + 1; b < by + 15; b++) for (let a = bx + 1; a < bx + 15; a++) { sum += Math.abs(Y(a - 1, b - 1) - 2 * Y(a, b - 1) + Y(a + 1, b - 1) - 2 * Y(a - 1, b) + 4 * Y(a, b) - 2 * Y(a + 1, b) + Y(a - 1, b + 1) - 2 * Y(a, b + 1) + Y(a + 1, b + 1)); mean += Y(a, b); }
      mean /= 196; if (mean > 8 && mean < 247) v.push(sum / 196 * .2089 / 255);
    }
    v.sort((a, b) => a - b); return Math.min(.06, v.length ? v[v.length * .15 | 0] : 0);
  }

  // מחזיר טקסטורה נקייה. 10 ביט לערוץ, כדי ששמיים חלקים לא יתפרקו לפסים
  function clean(T, w, h, noise) {
    const mk = () => tex(3, () => gl.texStorage2D(gl.TEXTURE_2D, 1, gl.RGB10_A2, w, h));
    let A = mk(), Bt = mk(), src = T; const fb = gl.createFramebuffer(), passes = noise > .022 ? 4 : noise > .008 ? 3 : 2;
    gl.useProgram(PC); gl.uniform1i(UC.T, 0); gl.uniform4f(UC.crop, 0, 1, 1, -1); gl.viewport(0, 0, w, h);
    gl.bindFramebuffer(gl.FRAMEBUFFER, fb); gl.activeTexture(gl.TEXTURE0);
    for (let i = 0; i < passes; i++) {
      gl.framebufferTexture2D(gl.FRAMEBUFFER, gl.COLOR_ATTACHMENT0, gl.TEXTURE_2D, A, 0); gl.bindTexture(gl.TEXTURE_2D, src);
      const st = 1 << i; gl.uniform2f(UC.texel, st / w, st / h);
      gl.uniform1f(UC.sl, Math.max(.003, noise * 1.5) / (1 + i * .7)); gl.uniform1f(UC.sc, Math.max(.014, noise * 4.5));
      gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4); src = A; [A, Bt] = [Bt, A];
    }
    gl.bindFramebuffer(gl.FRAMEBUFFER, null); gl.deleteFramebuffer(fb); gl.deleteTexture(src === A ? Bt : A); return src;
  }

  function analyze(source, sw, sh) {
    const k = 256 / Math.max(sw, sh), w = Math.max(2, Math.round(sw * k)), h = Math.max(2, Math.round(sh * k)), n = w * h;
    const c = document.createElement('canvas'); c.width = w; c.height = h;
    const x = c.getContext('2d', { willReadFrequently: true }); x.imageSmoothingQuality = 'high'; x.drawImage(source, 0, 0, w, h);
    const d = x.getImageData(0, 0, w, h).data, L = new Float32Array(n), hist = new Uint32Array(256);
    let sat = 0, skin = 0, sky = 0, glow = 0, green = 0, R = 0, Gg = 0, Bb = 0, cnt = 0;
    for (let i = 0; i < n; i++) {
      const r = d[i * 4] / 255, g = d[i * 4 + 1] / 255, b = d[i * 4 + 2] / 255, l = .6 * (.2126 * r + .7152 * g + .0722 * b) + .4 * Math.max(r, g, b);
      L[i] = l; hist[Math.min(255, l * 255 | 0)]++;
      const mx = Math.max(r, g, b), mn = Math.min(r, g, b), s = mx > .02 ? (mx - mn) / mx : 0, hue = (g - b) / Math.max(mx - mn, .01);
      sat += s * Math.min(1, mx * 2);
      if (r > g && g > b - .02 && hue > .12 && hue < .7 && s > .18 && s < .58 && mx > .3) skin++;
      if (b > r + .04 && b >= g - .03 && l > .3 && i < n * .6) sky++;
      if (i < n * .4 && r > b + .2 && r >= g && l > .5) glow++;   // שמיים חמים: שקיעה או זריחה
      if (g > r + .02 && g > b + .04) green++;
      if (l > .12 && l < .92 && s < .45) { R += r; Gg += g; Bb += b; cnt++; }
    }
    const pct = q => { let s = 0; for (let i = 0; i < 256; i++) if ((s += hist[i]) >= q * n) return i / 255; return 1; };
    const p1 = pct(.008), p50 = pct(.5), p99 = pct(.992), avg = cnt ? [R / cnt, Gg / cnt, Bb / cnt] : [.5, .5, .5];
    const gray = (avg[0] + avg[1] + avg[2]) / 3;

    const r = Math.max(3, Math.round(Math.max(w, h) / 18)), LL = L.map(v => v * v), m = box(L, w, h, r), mm = box(LL, w, h, r);
    let A = new Float32Array(n), Bx = new Float32Array(n);
    for (let i = 0; i < n; i++) { const vr = mm[i] - m[i] * m[i], a = vr / (vr + .012); A[i] = a; Bx[i] = m[i] * (1 - a); }
    A = box(A, w, h, r); Bx = box(Bx, w, h, r);
    const ab = new Float32Array(n * 2); for (let i = 0; i < n; i++) { ab[i * 2] = A[i]; ab[i * 2 + 1] = Bx[i]; }

    // זוהר: רק האזורים הבהירים ביחס לתמונה, מטושטשים
    const th = Math.max(.72, p99 * .86), bl = new Float32Array(n * 4);
    const br = Math.max(2, Math.round(Math.max(w, h) / 40));
    const share = L.reduce((s, v) => s + (v > th), 0) / n, damp = Math.min(1, .10 / Math.max(share, .02));
    for (let ch = 0; ch < 3; ch++) {
      let p = new Float32Array(n);
      for (let i = 0; i < n; i++) p[i] = d[i * 4 + ch] / 255 * Math.min(1, Math.max(0, (L[i] - th) / (1.001 - th) * 1.6));
      p = box(box(p, w, h, br), w, h, br); const wide = box(p, w, h, br * 3);
      for (let i = 0; i < n; i++) bl[i * 4 + ch] = (p[i] * .6 + wide[i] * .7) * (.3 + .7 * damp);
    }

    // מרכז העניין לאורך ולרוחב, לחיתוך חכם
    let ex = 0, ey = 0, e = 1e-6;
    for (let y = 1; y < h - 1; y++) for (let xx = 1; xx < w - 1; xx++) {
      const i = y * w + xx, g = Math.abs(L[i + 1] - L[i - 1]) + Math.abs(L[i + w] - L[i - w]), q = g * g; ex += q * xx / w; ey += q * y / h; e += q;
    }
    const s = { w, h, ab, bl, p1, p50, p99, avg, gray, sat: sat / n, skin: skin / n, sky: sky / n, green: green / n, glow: glow / n, focus: [ex / e, ey / e] };
    s.look = pick(s); return s;
  }

  function pick(s) {
    const warm = s.avg[0] - s.avg[2];
    if (s.sat < .06) return 'noir';
    if (s.p50 < .2) return 'night';
    if (s.glow > .16) return 'gold';
    if (s.green + s.sky > .24) return 'epic';
    if (warm > .2 && s.skin < .35) return 'gold';
    if (s.skin > .2) return 'portrait';
    return 'cinema';
  }

  // source: canvas / ImageBitmap. מחזיר תמונה מוכנה לרינדור; לקרוא ל-free בסיום.
  // original: המקור לתצוגת "לפני", כשהתמונה עצמה היא גרסה משופרת
  function load(source, original) {
    if (!init()) throw new Error('no-webgl');
    const w = source.width, h = source.height, st = analyze(source, w, h);
    const T = tex(0, () => { gl.pixelStorei(gl.UNPACK_ALIGNMENT, 1); gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source); });
    const G = tex(1, () => gl.texImage2D(gl.TEXTURE_2D, 0, gl.RG16F, st.w, st.h, 0, gl.RG, gl.FLOAT, st.ab));
    const B = tex(2, () => gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA16F, st.w, st.h, 0, gl.RGBA, gl.FLOAT, st.bl));
    const noise = noiseOf(source, w, h), C = clean(T, w, h, noise), own = gl; let O = T, tw = w, th = h;
    if (original) { tw = original.width; th = original.height; O = tex(0, () => gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, original)); gl.deleteTexture(T); }
    return { w, h, stats: st, noise, tw, th, T: O, G, B, C, own, free() { if (own === gl) for (const t of [O, G, B, C]) own.deleteTexture(t); } };
  }

  function cropRect(w, h, ratio, pos, focus) {
    if (!ratio) return [0, 0, 1, 1];
    // תמונה לאורך עם יחס 4:5 נשארת כמו שהיא ביחס; היחס תמיד רוחב/גובה
    const a = w / h; let cw = 1, ch = 1; if (a > ratio) cw = ratio / a; else ch = a / ratio;
    const at = (f, s) => Math.min(1 - s, Math.max(0, f - s / 2));
    return [pos ? pos[0] * (1 - cw) : at(focus[0], cw), pos ? pos[1] * (1 - ch) : at(focus[1], ch), cw, ch];
  }

  // o: {look, amount 0..1, light -1..1, warm -1..1, ratio, pos, max, only, full}. full: תמונה קטנה מוגדלת עד פי 2
  function render(img, o, target) {
    if (img.own !== gl || gl.isContextLost()) throw new Error('context-lost');
    const s = img.stats, k = { ...LOOKS[o.look && LOOKS[o.look] ? o.look : s.look], ...o.only };
    const cr = cropRect(img.w, img.h, o.ratio, o.pos, s.focus);
    let W = img.w * cr[2], H = img.h * cr[3]; let f = Math.min(1, (o.max || maxTex) / Math.max(W, H));
    if (o.full) f = Math.min(Math.max(1, Math.min(2, 4096 / Math.max(W, H))), maxTex / Math.max(W, H), Math.sqrt(maxArea / (W * H)));
    W = Math.max(1, Math.round(W * f)); H = Math.max(1, Math.round(H * f));
    if (cv.width !== W || cv.height !== H) { cv.width = W; cv.height = H; }
    gl.useProgram(P); gl.viewport(0, 0, W, H); gl.uniform2f(U.csize, img.w, img.h); gl.uniform2f(U.tsize, img.tw, img.th); gl.uniform1f(U.noise, img.noise);
    [img.T, img.G, img.B, img.C].forEach((t, i) => { gl.activeTexture(gl.TEXTURE0 + i); gl.bindTexture(gl.TEXTURE_2D, t); });
    const night = s.p50 < .2, bp = o.noTone ? 0 : Math.min(s.p1, .14) * .85, wp = o.noTone ? 1 : Math.max(s.p99, night ? .8 : .62);
    const m = Math.min(.95, Math.max(.03, (s.p50 - bp) / (wp - bp))), goal = m + (.43 - m) * (night ? .22 : .5);
    const gam = o.noTone ? 1 : Math.min(1.12, Math.max(.58, Math.log(goal) / Math.log(m)));
    const wbK = (o.look === 'gold' || s.look === 'gold' || night || s.sky > .3) ? .08 : .32, lim = v => Math.min(1.14, Math.max(.88, v));
    const warm = k.warm + (o.warm || 0) * .16;
    const wb = o.noTone ? [1, 1, 1] : s.avg.map((v, i) => lim(1 + (s.gray / Math.max(v, .05) - 1) * wbK) * (1 + warm * [1, .1, -1][i]));
    const f1 = { bp, wp, gam, con: k.con * .78, sat: k.sat - Math.max(0, s.sat - .34) * .7, vib: k.vib, teal: k.teal, lift: k.lift, bloom: k.bloom, vig: k.vig, grain: k.grain, detail: o.crisp ? 1 + (k.detail - 1) * .6 : k.detail, sharp: k.sharp ?? (o.crisp ? .15 : .5), bw: k.bw, amount: o.amount ?? 1, light: (o.light || 0) * .8 };
    for (const n in f1) gl.uniform1f(U[n], f1[n]);
    gl.uniform3fv(U.wb, wb); gl.uniform3fv(U.shT, k.sh); gl.uniform3fv(U.hiT, k.hi);
    gl.uniform4fv(U.crop, cr); gl.uniform2f(U.outSize, W, H);
    gl.uniform2f(U.texel, Math.max(1, 1 / f) / img.w, Math.max(1, 1 / f) / img.h);
    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    const out = target || document.createElement('canvas');
    if (out.width !== W || out.height !== H) { out.width = W; out.height = H; }
    out.getContext('2d').drawImage(cv, 0, 0); return out;
  }

  // קובץ -> canvas, מוקטן לצלע ארוכה max. כולל סיבוב EXIF.
  async function decode(blob, max) {
    init(); max = Math.min(max, maxTex);
    let src, w, h, url;
    try { src = await createImageBitmap(blob, { imageOrientation: 'from-image' }); w = src.width; h = src.height; }
    catch {
      url = URL.createObjectURL(blob); src = new Image(); src.src = url;
      try { await src.decode(); } catch (e) { URL.revokeObjectURL(url); throw new Error('bad-image'); }
      w = src.naturalWidth; h = src.naturalHeight;
    }
    const f = Math.min(1, max / Math.max(w, h), Math.sqrt(maxArea / (w * h))), c = document.createElement('canvas');
    c.width = Math.max(1, Math.round(w * f)); c.height = Math.max(1, Math.round(h * f));
    const x = c.getContext('2d'); x.imageSmoothingQuality = 'high';
    x.fillStyle = '#fff'; x.fillRect(0, 0, c.width, c.height); x.drawImage(src, 0, 0, c.width, c.height);
    src.close?.(); if (url) URL.revokeObjectURL(url);
    c.full = [w, h]; return c;
  }

  const toBlob = (c, q = .92) => new Promise((ok, no) => c.toBlob(b => b ? ok(b) : no(new Error('encode')), 'image/jpeg', q));
  return { LOOKS, maxArea, touch, init, load, render, decode, toBlob, cropRect };
})();
