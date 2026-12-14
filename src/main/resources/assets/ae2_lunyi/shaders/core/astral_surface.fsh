#version 150
uniform sampler2D Sampler0;
uniform vec4 ColorModulator;
in vec3 viewPos;
in vec3 radial;
in vec3 localPos;
in vec2 uv;
in vec4 tint;
out vec4 fragColor;

void main() {
    vec3 eye = normalize(-viewPos);
    vec3 key = normalize(vec3(-0.48, 0.67, 0.69));
    vec3 color;
    if (uv.x >= 0.0) {
        vec3 n = normalize(radial);
        vec3 albedo = texture(Sampler0, uv).rgb;
        // Lift ocean shadows while retaining highlight detail on snow and deserts.
        vec3 day = mix(albedo, sqrt(albedo), 0.56);
        float sun = max(dot(n, key), 0.0);
        float rim = 1.0 - clamp(dot(n, eye), 0.0, 1.0);
        color = day * (0.79 + 0.39 * sun) + vec3(0.006,0.038,0.103) * (1.0-day);
        color += vec3(0.22,0.41,0.60) * rim*rim*rim*rim*rim;
    } else {
        vec3 n = normalize(cross(dFdx(viewPos), dFdy(viewPos)));
        vec3 axis = abs(normalize(cross(dFdx(localPos), dFdy(localPos))));
        vec2 panel = axis.y > 0.68 ? localPos.xz : (axis.x > axis.z ? localPos.zy : localPos.xy);
        panel.y = -panel.y;
        vec3 paint = tint.rgb;
        if (uv.x < -1.0) {
            // Use the machine's own machined steel panelling with a planar projection.
            vec2 st = panel / 4.6 + vec2(.5,.35);
            vec3 detail = texture(Sampler0, st).rgb;
            float contrast = .74 * (1.0-smoothstep(.006,.028,length(fwidth(st))));
            paint *= .96 + contrast * (detail-.46);
            float r = length(localPos.xz);
            float occlusion = smoothstep(0.0, 1.15, abs(localPos.y - 3.06));
            float housing = smoothstep(0.0, 2.5, r - 9.55);
            float foot = smoothstep(0.0, 1.8, length(abs(localPos.xz)-10.0)-2.75);
            paint *= .56+.44*max(occlusion,min(housing,foot));
        } else {
            // Graduations engraved around the two rotating scales.
            float phase = atan(localPos.x,localPos.z) * 45.83662;
            float width = clamp(fwidth(phase), .005, .45);
            float tick = 1.0-smoothstep(.045,.045+width,abs(fract(phase)-.5));
            float pos = axis.y > .7 ? length(localPos.xz) - (length(localPos.xz)>16.0?17.05:14.85) : localPos.y;
            if (abs(pos)<.19 && paint.r<.3) paint = mix(paint,vec3(.86,.74,.53),tick);
        }
        vec3 reflected = reflect(-eye,n);
        float sky = smoothstep(-.25,.38,reflected.y);
        float sheen = pow(max(0.0,1.0-abs(reflected.y-.32)),12.0);
        float sun = max(dot(n,key),0.0);
        float gloss = pow(max(dot(n,normalize(key+eye)),0.0),42.0);
        float fresnel = pow(max(0.0,1.0-abs(dot(n,eye))),3.0);
        color = paint * (.44+.35*sun+.32*sky) + (vec3(.06,.09,.12)*sky + .16*sheen + .26*gloss) * (.23+paint);
        color += vec3(.17,.22,.26)*fresnel;
        // Compress grazing highlights without clipping the engraving to white.
        vec3 excess = max(color - .70, vec3(0.0));
        color = min(color, vec3(.70)) + .24 * excess / (excess + .24);
        if (tint.b > .86 && tint.g > .8) color = tint.rgb * (.93+.16*sun);
    }
    fragColor = vec4(color,1.0) * ColorModulator;
}
