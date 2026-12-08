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
    p = fract(p * vec2(127.34, 439.21));
    p += dot(p, p + 41.32);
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
        p = rot * p * 2.04 + vec2(13.1, 7.7);
        a *= 0.5;
    }
    return v;
}

// 闪烁的星星（含十字星芒与各自独立闪烁频率）
vec3 starLayer(vec2 uv, float time, float seedOffset) {
    vec2 id = floor(uv);
    vec2 gv = fract(uv) - 0.5;
    vec2 rnd = hash22(id + seedOffset);
    vec2 offset = (rnd - 0.5) * 0.64;
    vec2 d = gv - offset;

    float exists = step(0.42, hash21(id + seedOffset * 1.73));
    float size = mix(0.05, 0.19, rnd.x * rnd.x);
    float diamond = abs(d.x) + abs(d.y);
    float crossRay = min(abs(d.x), abs(d.y));
    float circle = length(d);

    float core = smoothstep(size * 0.70, 0.0, circle);
    float flare = pow(max(0.0, 1.0 - diamond / (size * 1.65)), 2.5);
    float sparkle = exp(-crossRay * 42.0) * smoothstep(size * 2.2, 0.0, circle);

    // 明显且自然的双频闪烁
    float phase = time * (2.6 + rnd.y * 4.8) + rnd.x * 6.28318;
    float twinkle = 0.22 + 0.78 * pow(0.5 + 0.5 * sin(phase), 1.8);
    float intensity = exists * (core * 1.25 + flare * 0.95 + sparkle * 0.55) * twinkle;

    float tint = hash21(id + seedOffset * 3.17);
    vec3 starCol = vec3(0.92, 0.96, 1.0);
    if (tint < 0.30) {
        starCol = vec3(0.68, 0.90, 1.0);
    } else if (tint < 0.60) {
        starCol = vec3(0.84, 0.72, 1.0);
    } else if (tint < 0.80) {
        starCol = vec3(0.98, 0.95, 0.84);
    }
    return starCol * intensity;
}

// 划过夜空的流星（明亮星头 + 渐隐冰青紫尾迹）
vec3 meteorStreak(vec2 p, float time, float period, float phaseOffset, vec2 dir, float laneSeed) {
    float cycle = time / period + phaseOffset;
    float idx = floor(cycle);
    float fracT = fract(cycle);

    // 流星在每个周期的前 55% 划过，其余时间留白避免显得机械
    float active = smoothstep(0.0, 0.06, fracT) * smoothstep(0.58, 0.42, fracT);
    if (active <= 0.001) {
        return vec3(0.0);
    }

    vec2 rnd = hash22(vec2(idx, laneSeed));
    vec2 fwd = normalize(dir);
    vec2 right = vec2(-fwd.y, fwd.x);

    // 起始与终止位置围绕镐头星海区域随机分布
    float lateral = (rnd.x - 0.5) * 0.42;
    float progress = mix(-0.34, 0.38, fracT / 0.58);
    vec2 headPos = fwd * progress + right * lateral + vec2((rnd.y - 0.5) * 0.08, (rnd.x - 0.5) * 0.08);

    vec2 rel = p - headPos;
    float along = dot(rel, fwd);    // 0 在星头，负值在尾迹方向
    float perp = abs(dot(rel, right));

    float tailLen = mix(0.14, 0.24, rnd.y);
    float tailT = clamp(-along / tailLen, 0.0, 1.0);
    float inTail = step(along, 0.004) * step(-tailLen, along);

    float width = mix(0.0075, 0.0018, tailT);
    float tailProfile = exp(-pow(perp / width, 2.0)) * pow(1.0 - tailT, 1.85) * inTail;

    // 炽亮流星头 + 十字星芒
    float headDist = length(rel);
    float headGlow = exp(-pow(headDist / 0.013, 2.0));
    float headCross = exp(-(abs(rel.x) + abs(rel.y)) * 55.0) * 0.65;

    vec3 tailCol = mix(vec3(0.86, 0.96, 1.0), vec3(0.60, 0.46, 1.0), tailT);
    vec3 headCol = vec3(1.0, 0.98, 1.0);
    return (tailCol * tailProfile * 1.15 + headCol * (headGlow * 1.35 + headCross)) * active;
}

void main() {
    vec4 mask = texture(Sampler0, texCoord0);
    if (mask.a < 0.05) {
        discard;
    }

    float t = CosmicTime;
    vec2 eclipseCenter = vec2(71.5 / 128.0, 57.5 / 128.0);
    vec2 fromEclipse = texCoord0 - eclipseCenter;

    // Region A: 中心皎洁明月核心（淡金银弯月高光 + 月海陨石坑 + 柔和月晕）
    if (mask.r < 0.5) {
        vec2 mPos = fromEclipse / (7.65 / 128.0);
        float rNorm = clamp(length(mPos), 0.0, 1.0);
        float nz = sqrt(max(0.0, 1.0 - rNorm * rNorm));
        float light = clamp(dot(normalize(vec3(mPos, nz)), normalize(vec3(-0.52, -0.52, 0.68))), 0.0, 1.0);

        // 缓慢漂移的柔和月表纹理（月海与微光）
        float mare = fbm(mPos * 2.8 + vec2(t * 0.03, -t * 0.02));
        float shadowDist = length(mPos - vec2(0.35, 0.26));
        float crescent = smoothstep(0.64, 0.80, shadowDist);
        float pulse = 0.94 + 0.06 * sin(t * 1.9);

        vec3 darkFace = mix(vec3(0.46, 0.50, 0.74), vec3(0.64, 0.68, 0.90), mare * 0.8 + light * 0.35);
        vec3 litMoon = mix(vec3(0.84, 0.88, 1.0), vec3(1.0, 0.98, 0.88), light);
        litMoon *= mix(0.88, 1.04, mare);

        vec3 moonCol = mix(darkFace, litMoon, crescent);
        float rimGlow = smoothstep(0.75, 1.0, rNorm);
        moonCol += vec3(0.28, 0.32, 0.50) * rimGlow * 0.45;
        moonCol = clamp(moonCol * pulse, 0.0, 1.25);

        fragColor = vec4(moonCol * vertexColor.rgb * ColorModulator.rgb, mask.a * vertexColor.a * ColorModulator.a);
        return;
    }

    // Region B: 暮初镐身夜空（流动行云 + 闪烁繁星 + 划过天际的流星）
    float innerWeight = clamp(mask.g, 0.0, 1.0);

    vec3 dir = normalize(viewDir);
    vec2 viewPlane = dir.xy / max(abs(dir.z), 0.35);
    vec2 skyUV = vec2(CosmicYaw * 0.68, -CosmicPitch * 0.68) + viewPlane * 0.60;

    // 镐身坐标系（以镐头星海为中心）
    vec2 headLocal = texCoord0 - vec2(0.70, 0.34);
    vec2 baseUV = mix(headLocal * 2.35 + viewDir.xy * 0.25, skyUV * 1.85 + headLocal * 1.45, CosmicExternalScale);

    // 1. 深邃午夜黑曜蓝紫基底
    vec3 col = vec3(0.022, 0.014, 0.062);

    // 2. 流动的行云（两层域扭曲夜云，分别以不同方向和速度飘过夜空）
    vec2 cloudDrift1 = vec2(-0.22, 0.08) * t;
    vec2 cUV1 = baseUV * 1.75 + cloudDrift1 + skyUV * (0.45 * CosmicExternalScale);
    vec2 warp1 = vec2(fbm(cUV1 * 0.9 + vec2(t * 0.05, -t * 0.04)),
                      fbm(cUV1 * 0.9 + vec2(-t * 0.04, t * 0.06) + 5.2));
    float cloud1 = fbm(cUV1 + warp1 * 1.15);
    float cloudBand1 = smoothstep(0.32, 0.82, cloud1);
    col += vec3(0.18, 0.14, 0.44) * cloudBand1 * 0.85;
    col += vec3(0.34, 0.22, 0.62) * pow(cloudBand1, 2.1) * 0.72;

    // 上层轻薄流云（月光银蓝 + 紫罗兰云絮，飘动更轻快）
    vec2 cloudDrift2 = vec2(-0.38, 0.15) * t;
    vec2 cUV2 = baseUV * 2.65 + cloudDrift2 + skyUV * (0.85 * CosmicExternalScale);
    float w2 = fbm(cUV2 * 1.1 - cloudDrift2 * 0.35);
    float cloud2 = fbm(cUV2 + vec2(w2 * 1.35, -w2 * 1.05));
    float wisp = smoothstep(0.42, 0.86, cloud2);
    float wispEdge = smoothstep(0.48, 0.72, cloud2) * (1.0 - smoothstep(0.72, 0.95, cloud2));
    col += vec3(0.30, 0.42, 0.78) * wisp * 0.58;
    col += vec3(0.68, 0.76, 1.0) * wispEdge * 0.42;

    // 3. 闪烁的星星（4 层视差繁星，云层较厚处略微遮掩增添纵深感）
    float cloudOcclude = mix(1.0, 0.58, cloudBand1 * wisp);
    for (int i = 0; i < 4; i++) {
        float fi = float(i);
        float scale = 5.4 + fi * 3.8;
        float depth = 0.50 + fi * 0.55;
        vec2 suv = baseUV * scale
                + vec2(-0.06, 0.02) * t * (0.35 + fi * 0.25)
                + skyUV * (depth * 1.15 * CosmicExternalScale)
                + vec2(fi * 19.1, fi * 11.3);
        float layerWeight = mix(1.05, 0.58, fi / 3.0);
        col += starLayer(suv, t, fi * 15.73 + 2.0) * layerWeight * cloudOcclude;
    }

    // 4. 流星（3 条错峰轨道，斜向掠过镐头夜空）
    vec2 meteorSpace = headLocal + skyUV * (0.06 * CosmicExternalScale);
    col += meteorStreak(meteorSpace, t, 2.8, 0.12, vec2(-0.82, 0.57), 11.3);
    col += meteorStreak(meteorSpace, t, 3.7, 0.56, vec2(-0.76, 0.65), 29.7);
    col += meteorStreak(meteorSpace, t, 4.9, 0.83, vec2(-0.88, 0.47), 47.1);

    // 5. 镐刃内缘的微弱月紫反光
    float rim = pow(1.0 - innerWeight, 2.3);
    col += vec3(0.32, 0.18, 0.55) * rim * 0.85;

    col = clamp(col, 0.0, 1.35);
    fragColor = vec4(col * vertexColor.rgb * ColorModulator.rgb, mask.a * vertexColor.a * ColorModulator.a);
}
