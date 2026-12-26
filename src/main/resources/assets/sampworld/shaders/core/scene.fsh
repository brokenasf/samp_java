#version 330
#extension GL_ARB_separate_shader_objects : require

#include <sampworld:scene.glsl>

uniform sampler2D ColorSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ShadowSampler;
uniform sampler2D RoofSampler;

#include <sampworld:air.glsl>

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 start;
layout(location = 2) flat in vec4 stride;

layout(location = 0) out vec4 fragColor;

vec3 place(ivec2 pixel) {
    ivec2 size = textureSize(DepthSampler, 0);
    pixel = clamp(pixel, ivec2(0), size - 1);
    float depth = texelFetch(DepthSampler, pixel, 0).r;
    vec2 shift = vec2(pixel) + 0.5 - gl_FragCoord.xy;
    vec4 here = start + dFdx(start) * shift.x + dFdy(start) * shift.y + stride * depth;
    return here.xyz / here.w;
}

// 1 under the open sky, 0 under a roof.
float open(vec3 position) {
    vec3 at = (Roof * vec4(position + vec3(0.0, 0.6, 0.0), 1.0)).xyz;
    if (max(abs(at.x - 0.5), abs(at.y - 0.5)) > 0.49) {
        return 1.0;
    }
    float sum = 0.0;
    for (int i = 0; i < 5; i++) {
        sum += step(at.z, texture(RoofSampler, at.xy + DISC[i] * 0.004).r);
    }
    return sum / 5.0;
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    vec3 color = texelFetch(ColorSampler, pixel, 0).rgb;
    float depth = texelFetch(DepthSampler, pixel, 0).r;
    vec4 ahead = start + stride * max(depth, 1e-6);
    vec3 position = ahead.xyz / ahead.w;
    float away = length(position);
    vec3 look = position / max(away, 0.001);
    float day = SunColour.a;
    float toSun = max(dot(look, Disc.xyz), 0.0);
    float glow = halo(look);
    if (depth <= 0.0) {
        float low = 1.0 - smoothstep(0.0, 0.35, abs(look.y));
        color += SunColour.rgb * glow * (0.25 + 0.75 * low) * Air.x;
        if (day > 0.0) {
            float turned = acos(min(toSun, 1.0));
            float body = smoothstep(0.034, 0.028, turned) + 0.45 * exp(-max(turned - 0.03, 0.0) * 26.0);
            color = mix(color, mix(SunColour.rgb, vec3(1.0), 0.6), clamp(body * day * Disc.w * (1.0 - Options.w), 0.0, 1.0));
        }
        if (Air.w > 0.01) {
            color = sandstorm(color, look, 400.0 * (1.0 - 0.6 * max(look.y, 0.0)));
        }
        fragColor = vec4(color + vec3(0.45, 0.5, 0.6) * Air.y, 1.0);
        return;
    }

    // The nearer neighbour on each side keeps edges sharp.
    vec3 right = place(pixel + ivec2(1, 0)) - position;
    vec3 left = position - place(pixel - ivec2(1, 0));
    vec3 up = place(pixel + ivec2(0, 1)) - position;
    vec3 down = position - place(pixel - ivec2(0, 1));
    vec3 across = dot(right, right) < dot(left, left) ? right : left;
    vec3 along = dot(up, up) < dot(down, down) ? up : down;
    vec3 normal = cross(across, along);
    normal = dot(normal, normal) > 1e-14 ? normalize(normal) : -look;
    if (dot(normal, look) > 0.0) {
        normal = -normal;
    }
    // Neighbouring pixels take evenly spread angles; that looks calmer than chance.
    float turn = fract(52.9829189 * fract(dot(vec2(pixel), vec2(0.06711056, 0.00583715)))) * 6.2832;
    // Minecraft has shaded its people already; that comes off, or their dark sides would be darkened twice.
    if (Options.w < 0.5 && texelFetch(ColorSampler, pixel, 0).a > 0.75) {
        float shaded = min(0.4 + 0.6 * (max(dot(normal, normalize(vec3(0.2, 1.0, -0.7))), 0.0) + max(dot(normal, normalize(vec3(-0.2, 1.0, 0.7))), 0.0)), 1.0);
        color *= (0.85 + 0.15 * normal.y) / shaded;
    }
    vec3 base = color;

    color = sunlit(color, position, normal, away, turn);

    if (Options.y > 0.5 && away < 70.0) {
        float reach = clamp(0.55 / away * float(textureSize(DepthSampler, 0).y), 4.0, 90.0);
        float closed = 0.0;
        for (int i = 0; i < 12; i++) {
            float angle = turn + float(i) * 2.4;
            vec3 to = place(pixel + ivec2(vec2(cos(angle), sin(angle)) * reach * (float(i) + 0.7) / 12.0)) - position;
            float far = length(to);
            closed += max(dot(normal, to / max(far, 0.001)) - 0.12, 0.0) * (1.0 - smoothstep(0.4, 1.1, far));
        }
        color *= 1.0 - min(closed / 12.0 * 1.2, 0.45) * (1.0 - smoothstep(40.0, 70.0, away));
    }

    float wet = SkyTop.a * (1.0 - Options.w) * smoothstep(0.75, 0.95, normal.y);
    if (wet > 0.01) {
        wet *= open(position);
    }
    vec2 ground = position.xz + Eye.xz;
    float puddle = 0.0;
    if (wet > 0.01) {
        puddle = smoothstep(0.42, 0.68, noise(ground * 0.23) * 0.7 + noise(ground * 0.9) * 0.3);
        float mirror = pow(1.0 - max(dot(-look, normal), 0.0), 3.0);
        color *= 1.0 - wet * (0.1 + 0.18 * puddle) * mix(0.4, 1.0, day);
        color = mix(color, SkyBottom.rgb * 1.5 + 0.03, wet * mirror * (0.3 + 0.6 * puddle) * (1.0 - smoothstep(60.0, 220.0, away)));
    }

    if (Air.z > 0.01) {
        vec3 added = vec3(0.0);
        vec3 shine = vec3(0.0);
        vec3 back = reflect(look, normal);
        int count = int(Options.x);
        for (int i = 0; i < count; i++) {
            vec4 lamp = Lamps[i * 3];
            vec3 to = lamp.xyz - position;
            float far = length(to);
            if (far < lamp.w) {
                to /= max(far, 0.01);
                vec4 tone = Lamps[i * 3 + 1];
                float fall = 1.0 - far / lamp.w;
                fall *= fall;
                if (tone.a > 0.5) {
                    fall *= smoothstep(0.82, 0.97, dot(-to, Lamps[i * 3 + 2].xyz)) * smoothstep(0.0, 2.5, far);
                }
                added += tone.rgb * fall * (0.1 + 0.9 * max(dot(normal, to), 0.0));
                shine += tone.rgb * fall * pow(max(dot(back, to), 0.0), 24.0);
            }
        }
        // Many lamps together do not burn the ground out.
        added /= 1.0 + 0.9 * max(added.r, max(added.g, added.b));
        color += (base * 8.0 + 0.045) * added * Air.z + shine * wet * (0.3 + 0.9 * puddle) * Air.z;
    }

    color = aired(color, position, look, away);
    color += base * Air.y * vec3(1.5, 1.65, 1.9) * (0.4 + 0.6 * max(normal.y, 0.0));
    fragColor = vec4(color, 1.0);
}
