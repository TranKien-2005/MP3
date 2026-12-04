package com.example.mp3.gl;

/** GLSL ES 3.00 sources: physically based shading lit by a prefiltered CC0 studio HDRI. */
final class Shaders {

    private Shaders() {
    }

    private static final String V = "#version 300 es\n";
    private static final String HP = "#version 300 es\nprecision highp float;\n";

    // ------------------------------------------------------------------ lit meshes

    static final String LIT_VS = V +
            "uniform mat4 uVP, uModel, uNormal;\n" +
            "in vec3 aPos; in vec3 aNor; in float aAo;\n" +
            "out vec3 vW; out vec3 vN; out vec3 vL; out vec3 vLN; out float vAo;\n" +
            "void main(){\n" +
            "  vec4 w = uModel * vec4(aPos, 1.0);\n" +
            "  vW = w.xyz; vL = aPos; vLN = aNor; vAo = aAo;\n" +
            "  vN = (uNormal * vec4(aNor, 0.0)).xyz;\n" +
            "  gl_Position = uVP * w;\n" +
            "}\n";

    static final String LIT_FS = HP +
            "uniform vec3 uCam, uColor, uA1, uA2, uKeyDir, uKeyCol, uFillDir, uFillCol, uRimDir, uRimCol;\n" +
            "uniform float uMat, uRough, uMetal, uCC, uEmit, uTime, uDim, uHasTex, uSheen, uRefl, uEnvRot, uExposure, uEnvGain;\n" +
            "uniform mat4 uModel;\n" +
            "uniform sampler2D uTex, uEnv, uWood;\n" +
            "in vec3 vW; in vec3 vN; in vec3 vL; in vec3 vLN; in float vAo;\n" +
            "out vec4 frag;\n" +
            "const float PI = 3.14159265;\n" +
            "bool is(float m){ return abs(uMat - m) < 0.1; }\n" +
            "float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }\n" +
            "float vnoise(float x, float seed){ float i = floor(x); float f = fract(x); f = f*f*(3.0-2.0*f);\n" +
            "  return mix(hash(vec2(i, seed)), hash(vec2(i + 1.0, seed)), f); }\n" +
            "vec3 env(vec3 d, float lod){\n" +
            "  float c = cos(uEnvRot), s = sin(uEnvRot);\n" +
            "  d = vec3(c*d.x - s*d.z, d.y, s*d.x + c*d.z);\n" +
            "  vec2 uv = vec2(atan(d.x, -d.z) / (2.0*PI) + 0.5, acos(clamp(d.y, -1.0, 1.0)) / PI);\n" +
            "  return textureLod(uEnv, uv, lod).rgb * uEnvGain;\n" +
            "}\n" +
            "vec2 envBRDF(float r, float nv){\n" +
            "  const vec4 c0 = vec4(-1.0, -0.0275, -0.572, 0.022);\n" +
            "  const vec4 c1 = vec4(1.0, 0.0425, 1.04, -0.04);\n" +
            "  vec4 rr = r * c0 + c1;\n" +
            "  float a004 = min(rr.x * rr.x, exp2(-9.28 * nv)) * rr.x + rr.y;\n" +
            "  return vec2(-1.04, 1.04) * a004 + rr.zw;\n" +
            "}\n" +
            "float ggx(float nh, float a){ float a2 = a*a; float d = nh*nh*(a2 - 1.0) + 1.0; return a2 / (PI * d * d); }\n" +
            "vec3 aces(vec3 x){ return clamp(x*(2.51*x + 0.03) / (x*(2.43*x + 0.59) + 0.14), 0.0, 1.0); }\n" +
            "void main(){\n" +
            "  vec3 N = normalize(vN);\n" +
            "  vec3 V = normalize(uCam - vW);\n" +
            "  if (dot(N, V) < -0.2) N = -N;\n" +
            "  vec3 base = uColor; float rough = uRough; float metal = uMetal; float cc = uCC;\n" +
            "  vec3 emit = vec3(0.0); vec3 extra = vec3(0.0);\n" +
            "  float rr = length(vL.xz);\n" +
            "  float ao = vAo;\n" +
            "  if (is(1.0)) {\n" + // vinyl: grooves, track gaps, anisotropic sheen
            "    float inG = smoothstep(0.355, 0.36, rr) * (1.0 - smoothstep(0.955, 0.96, rr));\n" +
            "    float gap = 1.0 - smoothstep(0.0, 0.006, min(abs(rr - 0.52), min(abs(rr - 0.66), abs(rr - 0.8))));\n" +
            "    inG *= 1.0 - gap;\n" +
            "    float gw = fwidth(rr * 1800.0);\n" +
            "    float g = 0.5 + 0.5 * sin(rr * 1800.0) / (1.0 + gw * gw * 0.5);\n" +
            "    base = vec3(0.008) + vec3(0.006) * g * inG;\n" +
            "    rough = mix(0.12, 0.26, inG);\n" +
            "    mat3 rot = mat3(uModel[0].xyz, uModel[1].xyz, uModel[2].xyz);\n" +
            "    vec3 T = normalize(rot * normalize(vec3(-vL.z + 1e-5, 0.0, vL.x)));\n" +
            "    vec3 H = normalize(normalize(uKeyDir) + V);\n" +
            "    float th = dot(T, H);\n" +
            "    float an = pow(sqrt(max(0.0, 1.0 - th*th)), 260.0);\n" +
            "    vec3 R = reflect(-V, N);\n" +
            "    float tr = dot(T, R);\n" +
            "    vec3 streak = env(normalize(R - T * tr * 0.85), 3.0);\n" +
            "    vec3 rainbow = mix(uA1, uA2, 0.5 + 0.5 * sin(rr * 40.0));\n" +
            "    extra += (an * uKeyCol * 0.25 + streak * 0.12 + an * rainbow * uSheen * 0.4) * inG;\n" +
            "  } else if (is(2.0)) {\n" + // paper label with album art
            "    vec2 uv = vec2(vL.x, -vL.z) / 0.68 + 0.5;\n" +
            "    vec3 tx = pow(texture(uTex, uv).rgb, vec3(2.2));\n" +
            "    base = mix(uA1 * 0.8, tx, uHasTex);\n" +
            "    base *= 1.0 - 0.35 * smoothstep(0.31, 0.34, rr);\n" +
            "    base = mix(base, vec3(0.0), 1.0 - smoothstep(0.024, 0.03, rr));\n" +
            "    rough = 0.6;\n" +
            "  } else if (is(6.0)) { base = uA1; }\n" +
            "  else if (is(8.0)) { base = uA2; }\n" +
            "  else if (is(9.0)) {\n" + // lacquered walnut, triplanar
            "    vec3 bw = pow(abs(normalize(vLN)), vec3(4.0)); bw /= (bw.x + bw.y + bw.z);\n" +
            "    float sc = 0.42;\n" +
            "    vec3 w = texture(uWood, vL.zy * sc).rgb * bw.x + texture(uWood, vL.xz * sc).rgb * bw.y + texture(uWood, vL.xy * sc).rgb * bw.z;\n" +
            "    base = pow(w, vec3(2.4)) * vec3(0.78, 0.62, 0.52);\n" +
            "  } else if (is(10.0)) {\n" + // linear brushed aluminium
            "    float fw = fwidth(vL.z * 600.0);\n" +
            "    float st = mix(0.5, vnoise(vL.z * 600.0, 3.0), 1.0 / (1.0 + fw * fw)) * 0.6 + mix(0.5, vnoise(vL.z * 160.0, 7.0), 1.0 / (1.0 + fw * fw * 0.07)) * 0.4;\n" +
            "    base *= 0.8 + 0.4 * st;\n" +
            "    rough = clamp(rough + (st - 0.5) * 0.14, 0.05, 1.0);\n" +
            "  } else if (is(13.0)) {\n" + // radial brushed (machined)
            "    float fw = fwidth(rr * 600.0);\n" +
            "    float st = mix(0.5, vnoise(rr * 600.0, 5.0), 1.0 / (1.0 + fw * fw)) * 0.6 + mix(0.5, vnoise(rr * 160.0, 9.0), 1.0 / (1.0 + fw * fw * 0.07)) * 0.4;\n" +
            "    base *= 0.8 + 0.4 * st;\n" +
            "    rough = clamp(rough + (st - 0.5) * 0.16, 0.05, 1.0);\n" +
            "  } else if (is(11.0)) {\n" + // felt / fabric
            "    float fw = length(fwidth(vL.xz * 120.0));\n" +
            "    float n = hash(floor(vL.xz * 120.0 + 3.0));\n" +
            "    base *= 1.0 + (n - 0.5) * 0.5 / (1.0 + fw * fw * 4.0);\n" +
            "  }\n" +
            "  if (is(3.0)) { emit = uColor * uEmit; base = uColor * 0.2; }\n" +
            // ---- image based lighting
            "  float a = max(rough * rough, 0.002);\n" +
            "  float nv = max(dot(N, V), 1e-4);\n" +
            "  vec3 F0 = mix(vec3(0.04), base, metal);\n" +
            "  vec3 diffC = base * (1.0 - metal);\n" +
            "  vec3 R = reflect(-V, N);\n" +
            "  vec2 ab = envBRDF(rough, nv);\n" +
            "  float specAo = clamp(pow(nv + ao, exp2(-16.0 * a - 1.0)) - 1.0 + ao, 0.0, 1.0);\n" +
            "  vec3 col = diffC * env(N, 7.5) * ao;\n" +
            "  col += env(R, rough * 6.0) * (F0 * ab.x + ab.y) * specAo;\n" +
            // ---- colored stage lights (accent fill + rim) and a soft key
            "  vec3 Ls[3]; vec3 Cs[3]; Ls[0]=uKeyDir; Cs[0]=uKeyCol; Ls[1]=uFillDir; Cs[1]=uFillCol; Ls[2]=uRimDir; Cs[2]=uRimCol;\n" +
            "  for (int i = 0; i < 3; i++) {\n" +
            "    vec3 L = normalize(Ls[i]);\n" +
            "    float nl = max(dot(N, L), 0.0);\n" +
            "    vec3 H = normalize(L + V);\n" +
            "    float nh = max(dot(N, H), 0.0);\n" +
            "    vec3 F = F0 + (1.0 - F0) * pow(1.0 - max(dot(V, H), 0.0), 5.0);\n" +
            "    float D = ggx(nh, max(a, 0.02));\n" +
            "    vec3 spec = D * F / (4.0 * nv * nl + 0.05) * nl;\n" +
            "    col += Cs[i] * (diffC / PI * nl * (0.4 + 0.6 * ao) + spec * specAo);\n" +
            "  }\n" +
            // ---- clear coat (lacquer / toy vinyl gloss)
            "  if (cc > 0.0) {\n" +
            "    float fc = (0.04 + 0.96 * pow(1.0 - nv, 5.0)) * cc;\n" +
            "    vec3 ccol = env(R, 0.5) * specAo;\n" +
            "    vec3 H = normalize(normalize(uKeyDir) + V);\n" +
            "    ccol += uKeyCol * ggx(max(dot(N, H), 0.0), 0.06) * 0.03;\n" +
            "    col = col * (1.0 - fc) + ccol * fc;\n" +
            "  }\n" +
            "  col += uRimCol * pow(1.0 - nv, 4.0) * 0.12 * ao;\n" +
            "  col += extra + emit;\n" +
            "  col *= uDim * uExposure;\n" +
            "  col = aces(col);\n" +
            "  float rf = uRefl > 0.5 ? exp(vW.y * 1.4) * (1.0 - smoothstep(1.4, 2.6, length(vW.xz))) : 1.0;\n" +
            "  frag = vec4(pow(col, vec3(1.0 / 2.2)) * rf, rf);\n" +
            "}\n";

    // ------------------------------------------------------------------ ground effects (shadow, glow, dance floor)

    static final String GROUND_VS = V +
            "uniform mat4 uVP; uniform vec3 uCenter; uniform vec2 uSize;\n" +
            "in vec2 aQ;\n" +
            "out vec2 vQ;\n" +
            "void main(){ vQ = aQ; gl_Position = uVP * vec4(uCenter + vec3(aQ.x*uSize.x, 0.0, aQ.y*uSize.y), 1.0); }\n";

    static final String GROUND_FS = HP +
            "uniform float uMode, uTime, uLevel, uBeat, uBeatIdx, uTiles;\n" +
            "uniform vec3 uA1, uA2; uniform vec3 uRip; uniform vec2 uVp;\n" +
            "in vec2 vQ;\n" +
            "out vec4 frag;\n" +
            "float hash(vec2 p){ return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }\n" +
            "float ef(){ vec2 s = gl_FragCoord.xy / uVp; return smoothstep(0.0, 0.14, s.x) * smoothstep(1.0, 0.86, s.x) * smoothstep(0.0, 0.1, s.y) * smoothstep(1.0, 0.9, s.y); }\n" +
            "void main(){\n" +
            "  float r = length(vQ);\n" +
            "  if (uMode < 0.5) {\n" + // soft contact shadow
            "    float d = length(max(abs(vQ) - vec2(0.62), 0.0));\n" +
            "    float a = 0.75 * (1.0 - smoothstep(0.0, 0.38, d));\n" +
            "    frag = vec4(0.0, 0.0, 0.0, a * ef());\n" +
            "  } else if (uMode < 1.5) {\n" + // glowing ring + beat ripples
            "    float ang = atan(vQ.y, vQ.x);\n" +
            "    vec3 c = mix(uA1, uA2, 0.5 + 0.5 * sin(ang * 2.0 + uTime * 0.8));\n" +
            "    float ring = exp(-pow((r - 0.86) * 22.0, 2.0)) * (0.25 + uLevel * 0.9);\n" +
            "    float halo = exp(-pow((r - 0.86) * 6.0, 2.0)) * 0.08 * (0.4 + uLevel);\n" +
            "    float rip = 0.0;\n" +
            "    for (int i = 0; i < 3; i++) { float rp = uRip[i]; rip += exp(-pow((r - rp) * 22.0, 2.0)) * max(0.0, 1.0 - (rp - 0.6) / 0.45) * step(0.01, rp); }\n" +
            "    float dash = 0.6 + 0.4 * step(0.5, fract(ang * 9.549 + uTime * 0.6));\n" +
            "    float i = (ring * dash + halo + rip * 0.9) * (1.0 - smoothstep(0.95, 1.0, r));\n" +
            "    frag = vec4(c * i * ef(), 0.0);\n" +
            "  } else {\n" + // glossy dance floor tiles
            "    vec2 p = vQ * uTiles;\n" +
            "    vec2 cell = floor(p); vec2 f = fract(p);\n" +
            "    float edge = smoothstep(0.0, 0.05, min(min(f.x, f.y), min(1.0 - f.x, 1.0 - f.y)));\n" +
            "    float h = hash(cell + vec2(uBeatIdx * 3.17, uBeatIdx * 1.31));\n" +
            "    float lit = step(0.62, h) * (0.25 + 0.75 * uBeat);\n" +
            "    float spot = exp(-r * r * 6.0);\n" +
            "    vec3 tile = mix(uA1, uA2, hash(cell));\n" +
            "    vec3 c = vec3(0.02, 0.02, 0.03) * edge;\n" +
            "    c += tile * lit * edge * (0.3 + 0.8 * uLevel);\n" +
            "    c += (1.0 - edge) * mix(uA1, uA2, 0.5) * 0.15 * (0.5 + uLevel);\n" +
            "    c += mix(uA1, vec3(1.0), 0.3) * spot * (0.1 + 0.2 * uBeat);\n" +
            "    float rip = 0.0;\n" +
            "    for (int i = 0; i < 3; i++) { float rp = uRip[i]; rip += exp(-pow((r - rp) * 18.0, 2.0)) * max(0.0, 1.0 - rp) * step(0.01, rp); }\n" +
            "    c += uA2 * rip * 0.8;\n" +
            "    float fade = (1.0 - smoothstep(0.55, 1.0, r)) * ef();\n" +
            "    frag = vec4(c * fade, fade * 0.84);\n" +
            "  }\n" +
            "}\n";

    // ------------------------------------------------------------------ sparkles

    static final String PART_VS = V +
            "uniform mat4 uVP; uniform float uScale;\n" +
            "in vec4 aP; in vec4 aC;\n" +
            "out vec4 vC;\n" +
            "void main(){ vec4 p = uVP * vec4(aP.xyz, 1.0); gl_Position = p; gl_PointSize = max(1.0, aP.w * uScale / p.w); vC = aC; }\n";

    static final String PART_FS = "#version 300 es\nprecision mediump float;\n" +
            "in vec4 vC;\n" +
            "out vec4 frag;\n" +
            "void main(){\n" +
            "  vec2 d = gl_PointCoord - 0.5;\n" +
            "  float l = length(d);\n" +
            "  float a = smoothstep(0.5, 0.0, l); a *= a;\n" +
            "  a += (exp(-abs(d.x) * 30.0) * exp(-abs(d.y) * 7.0) + exp(-abs(d.y) * 30.0) * exp(-abs(d.x) * 7.0)) * 0.6 * smoothstep(0.5, 0.2, l);\n" +
            "  frag = vec4(vC.rgb * a * vC.a, 0.0);\n" +
            "}\n";
}
