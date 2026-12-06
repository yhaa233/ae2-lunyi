#version 150

uniform sampler2D Sampler0;

uniform vec4 ColorModulator;
uniform float CosmicTime;
uniform float CosmicYaw;
uniform float CosmicPitch;
uniform float CosmicExternalScale;

in vec4 vertexColor;
in vec2 texCoord0;
in vec3 viewDir;

out vec4 fragColor;

float hash21(vec2 p) {
    p = fract(p * vec2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

vec2 hash22(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    float a = hash21(i);
    float b = hash21(i + vec2(1.0, 0.0));
    float c = hash21(i + vec2(0.0, 1.0));
    float d = hash21(i + vec2(1.0, 1.0));
    return mix(mix(a, b, f.x), mix(c, d, f.x), f.y);
}

float fbm(vec2 p) {
    float v = 0.0;
    float a = 0.5;
    mat2 rot = mat2(0.8, 0.6, -0.6, 0.8);
    for (int i = 0; i < 4; i++) {
        v += a * noise(p);
        p = rot * p * 2.04 + vec2(11.7, 5.3);
        a *= 0.5;
    }
    return v;
}

vec3 starLayer(vec2 uv, float time, float seedOffset) {
    vec2 id = floor(uv);
    vec2 gv = fract(uv) - 0.5;
    vec2 rnd = hash22(id + seedOffset);
    vec2 offset = (rnd - 0.5) * 0.62;
    vec2 d = gv - offset;

    float exists = step(0.46, hash21(id + seedOffset * 1.73));
    float size = mix(0.055, 0.19, rnd.x * rnd.x);
    float diamond = abs(d.x) + abs(d.y);
    float circle = length(d);

    float core = smoothstep(size * 0.72, 0.0, circle);
    float flare = pow(max(0.0, 1.0 - diamond / (size * 1.45)), 2.6);
    float twinkle = 0.55 + 0.45 * sin(time * (2.4 + rnd.y * 3.4) + rnd.x * 6.28318);
    float intensity = exists * (core * 1.15 + flare * 0.9) * twinkle;

    float tint = hash21(id + seedOffset * 3.17);
    vec3 starCol = vec3(1.0, 0.94, 0.74);
    if (tint < 0.30) {
        starCol = vec3(1.0, 0.68, 0.22);
    } else if (tint < 0.55) {
        starCol = vec3(1.0, 0.38, 0.66);
    } else if (tint < 0.75) {
        starCol = vec3(1.0, 0.42, 0.18);
    }
    return starCol * intensity;
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    if (mask.a < 0.05) {
        discard;
    }

    float t = CosmicTime;
    vec2 guardCenter = vec2(45.5 / 128.0, 83.5 / 128.0);
    vec2 fromGuard = texCoord0 - guardCenter;

    // Region A: Slowly rotating golden sun orb embedded right inside the rose-gold crossguard arch
    if (mask.r < 0.5) {
        float rNorm = clamp(length(fromGuard) / (8.5 / 128.0), 0.0, 1.0);
        // Periodic integer harmonics around atan -> 100% seam-free slow rotation
        float ang = atan(fromGuard.y, fromGuard.x) + t * 0.30;
        float spokes = 0.5 + 0.5 * sin(ang * 6.0 + rNorm * 3.2);
        float flare = 0.5 + 0.5 * sin(ang * 10.0 - rNorm * 4.5 - t * 0.6);
        float pulse = 0.92 + 0.08 * sin(t * 1.8);

        vec3 orbCol = mix(vec3(1.0, 0.86, 0.32), vec3(0.95, 0.38, 0.04), pow(rNorm, 1.25));
        orbCol += vec3(0.45, 0.30, 0.06) * pow(spokes, 2.2) * (1.0 - rNorm * 0.55);
        orbCol += vec3(0.55, 0.42, 0.14) * pow(flare, 3.0) * (1.0 - rNorm * 0.35);
        orbCol = mix(orbCol, vec3(1.0, 0.97, 0.82), smoothstep(0.42, 0.0, rNorm) * 0.75);
        orbCol = clamp(orbCol * pulse, 0.0, 1.35);

        fragColor = vec4(orbCol * vertexColor.rgb * ColorModulator.rgb, mask.a * vertexColor.a * ColorModulator.a);
        return;
    }

    // Region B: Flowing crimson-gold cosmic blade with embedded slowly rotating sun & sunbeams
    float innerWeight = clamp(mask.g, 0.0, 1.0);

    // Smooth, branch-cut-free 3D camera parallax across all 360 degrees
    vec3 dir = normalize(viewDir);
    vec2 viewPlane = dir.xy / max(abs(dir.z), 0.35);
    vec2 skyUV = vec2(CosmicYaw * 0.72, -CosmicPitch * 0.72) + viewPlane * 0.65;

    // Blade-diagonal coordinates: x runs from sun crossguard toward blade tip
    vec2 bladeUV = vec2(texCoord0.x - texCoord0.y, texCoord0.x + texCoord0.y) * 1.45;
    vec2 baseUV = mix(bladeUV * 1.30 + viewDir.xy * 0.35, skyUV * 1.9 + bladeUV * 0.65, CosmicExternalScale);

    // Continuous flow streaming outward along the blade
    vec2 flow = vec2(-0.34, 0.12) * t;

    // 1. Deep obsidian-crimson cosmos base
    vec3 col = vec3(0.065, 0.008, 0.036);

    // 2. Deep crimson-plum nebula layer
    vec2 p1 = baseUV * 1.65 + flow * 0.55 + skyUV * (0.45 * CosmicExternalScale);
    float n1 = fbm(p1 + vec2(fbm(p1 + t * 0.08), fbm(p1 - t * 0.06)) * 0.75);
    col += vec3(0.46, 0.03, 0.15) * pow(n1, 1.85);

    // 3. Mid eclipse-crimson & magenta-rose flowing ribbons
    vec2 p2 = baseUV * 2.55 + flow * 0.95 + skyUV * (0.95 * CosmicExternalScale);
    float warp = fbm(p2 * 1.15 - flow * 0.35);
    float n2 = fbm(p2 + vec2(warp * 1.35, -warp * 0.95));
    col += vec3(0.82, 0.07, 0.28) * pow(n2, 2.35);
    col += vec3(0.72, 0.10, 0.44) * pow(max(0.0, n2 - 0.32), 2.1);

    // 4. Flowing scarlet-gold solar plasma veins
    vec2 p3 = baseUV * 2.95 + flow * 1.40 + skyUV * (1.35 * CosmicExternalScale);
    float w3 = fbm(p3 * 0.9 + vec2(0.0, t * 0.14));
    float ridgeRaw = 1.0 - abs(fbm(p3 + vec2(w3 * 1.6, -w3 * 1.2)) * 2.0 - 1.0);
    float veinOuter = pow(max(0.0, ridgeRaw), 4.8);
    float veinCore = pow(max(0.0, ridgeRaw), 10.5);
    float veinPulse = 0.80 + 0.20 * sin(t * 2.2 + bladeUV.x * 4.0);
    col += vec3(0.95, 0.14, 0.22) * veinOuter * 0.72 * veinPulse;
    col += vec3(1.0, 0.74, 0.22) * veinCore * 1.05 * veinPulse;

    // 5. Four parallax depth layers of twinkling diamond stars
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float scale = 5.2 + fi * 3.6;
        float depth = 0.55 + fi * 0.55;
        vec2 suv = baseUV * scale
                + flow * (0.45 + fi * 0.35)
                + skyUV * (depth * 1.20 * CosmicExternalScale)
                + vec2(fi * 17.3, fi * 9.7);
        float layerWeight = mix(1.0, 0.55, fi / 3.0);
        col += starLayer(suv, t, fi * 13.37 + 1.0) * layerWeight;
    }

    // 6. Slowly rotating golden sunbeams sweeping outward from the sun crossguard into the blade
    float guardDist = length(fromGuard);
    float guardAng = atan(fromGuard.y, fromGuard.x) + t * 0.28;
    float guardRays = pow(0.5 + 0.5 * sin(guardAng * 10.0), 4.5);
    float guardFalloff = smoothstep(0.36, 0.08, guardDist);
    col += vec3(1.0, 0.62, 0.18) * guardRays * guardFalloff * 0.58;
    col += vec3(0.50, 0.14, 0.06) * guardFalloff * guardFalloff * 0.55;

    // 7. Slowly rotating eclipse sun embedded deep inside the cosmic blade
    vec2 bladeSunCenter = vec2(0.67, 0.33) + vec2(sin(t * 0.18), cos(t * 0.18)) * 0.008;
    vec2 toSun = texCoord0 - bladeSunCenter;
    float sunDist = length(toSun);
    float sunAng = atan(toSun.y, toSun.x) + t * 0.24;
    float sunLongRays = pow(0.5 + 0.5 * sin(sunAng * 8.0), 6.0);
    float sunShortRays = pow(0.5 + 0.5 * sin(sunAng * 8.0 + 3.14159), 6.0);
    float rayMask = smoothstep(0.022, 0.044, sunDist) * smoothstep(0.145, 0.042, sunDist);
    float shortRayMask = smoothstep(0.022, 0.040, sunDist) * smoothstep(0.105, 0.040, sunDist);
    float coronaRing = exp(-pow((sunDist - 0.036) / 0.010, 2.0));
    float innerHalo = exp(-pow(sunDist / 0.070, 2.0));
    float eclipseCore = smoothstep(0.033, 0.018, sunDist);

    // Darken the center slightly into an eclipse disc while lighting up its rotating golden corona & rays
    col = mix(col, vec3(0.10, 0.012, 0.045), eclipseCore * 0.72);
    col += vec3(1.0, 0.42, 0.10) * innerHalo * 0.32;
    col += vec3(1.0, 0.80, 0.28) * coronaRing * (0.90 + 0.15 * sin(sunAng * 6.0));
    col += vec3(1.0, 0.72, 0.22) * (sunLongRays * rayMask * 0.75 + sunShortRays * shortRayMask * 0.45);

    // 8. Subtle warm rim reflection along the blade border
    float rim = pow(1.0 - innerWeight, 2.4);
    col += vec3(0.38, 0.06, 0.12) * rim;

    col = clamp(col, 0.0, 1.35);
    fragColor = vec4(col * vertexColor.rgb * ColorModulator.rgb, mask.a * vertexColor.a * ColorModulator.a);
}
