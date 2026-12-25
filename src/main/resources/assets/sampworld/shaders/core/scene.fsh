#version 330
#extension GL_ARB_separate_shader_objects : require

#include <sampworld:scene.glsl>

uniform sampler2D ColorSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ShadowSampler;

layout(location = 0) in vec2 texCoord;
layout(location = 1) in vec4 start;
layout(location = 2) flat in vec4 stride;

layout(location = 0) out vec4 fragColor;

const float NEAR_REACH = 22.0;
const float FAR_REACH = 110.0;
const vec2 DISC[9] = vec2[](vec2(0.0), vec2(0.94, 0.12), vec2(-0.42, 0.85), vec2(-0.78, -0.45), vec2(0.33, -0.9),
        vec2(0.45, 0.4), vec2(-0.25, 0.3), vec2(-0.35, -0.3), vec2(0.35, -0.35));

vec3 place(ivec2 pixel) {
    ivec2 size = textureSize(DepthSampler, 0);
    pixel = clamp(pixel, ivec2(0), size - 1);
    float depth = texelFetch(DepthSampler, pixel, 0).r;
    vec2 shift = vec2(pixel) + 0.5 - gl_FragCoord.xy;
    vec4 here = start + dFdx(start) * shift.x + dFdy(start) * shift.y + stride * depth;
    return here.xyz / here.w;
}

float hash(vec2 p) {
    return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453);
}

float noise(vec2 p) {
    vec2 cell = floor(p);
    vec2 f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(cell), hash(cell + vec2(1.0, 0.0)), f.x), mix(hash(cell + vec2(0.0, 1.0)), hash(cell + vec2(1.0, 1.0)), f.x), f.y);
}

// Sheets of sand that the wind drives past the eye, thicker with the distance.
vec3 sandstorm(vec3 color, vec3 look, float away) {
    float sheets = 0.0;
    float far = 3.0;
    for (int i = 0; i < 4; i++) {
        vec3 at = look * far + vec3(Eye.x, Eye.w, Eye.z);
        vec2 drift = vec2((at.x * 0.8 + at.z * 0.6) - Eye.y * 17.0, at.y * 2.6 + (at.z * 0.8 - at.x * 0.6) * 0.5);
        float thick = noise(drift * 0.16 + float(i) * 7.3) * 0.65 + noise(drift * vec2(0.5, 1.3)) * 0.35;
        sheets += smoothstep(0.42, 0.85, thick) * step(far, away);
        far *= 2.3;
    }
    float amount = 1.0 - exp(-min(away, 400.0) * 0.014) * (1.0 - min(sheets * 0.16, 0.5));
    vec3 dust = SkyBottom.rgb * 0.35 + vec3(0.8, 0.6, 0.37) * (0.08 + 0.52 * SunColour.a);
    return mix(color, dust, clamp(amount, 0.0, 0.93) * Air.w);
}

// 1 where the light arrives. half: 0 for the near half of the map, 1 for the far one.
float lit(vec3 at, float part, float soft, float turn) {
    float texel = Options.z;
    mat2 spin = mat2(cos(turn), sin(turn), -sin(turn), cos(turn));
    int taps = Options.y > 0.5 ? 9 : 5;
    float sum = 0.0;
    for (int i = 0; i < taps; i++) {
        vec2 uv = clamp(at.xy + spin * DISC[i] * soft * texel, vec2(texel), vec2(1.0 - texel));
        sum += step(at.z, texture(ShadowSampler, vec2((uv.x + part) * 0.5, uv.y)).r);
    }
    return sum / float(taps);
}

float sunlight(vec3 position, vec3 normal, float away, float turn) {
    vec3 near = (ShadowNear * vec4(position + normal * 0.05, 1.0)).xyz;
    vec3 far = (ShadowFar * vec4(position + normal * 0.22, 1.0)).xyz;
    vec2 edge = abs(near.xy - 0.5) * 2.0;
    float outside = smoothstep(0.85, 0.97, max(edge.x, edge.y));
    float result = 1.0;
    if (outside < 1.0) {
        result = lit(near - vec3(0.0, 0.0, 0.00025), 0.0, 2.2, turn);
    }
    if (outside > 0.0) {
        edge = abs(far.xy - 0.5) * 2.0;
        float gone = smoothstep(0.8, 0.97, max(edge.x, edge.y));
        float wide = gone < 1.0 ? mix(lit(far - vec3(0.0, 0.0, 0.0006), 1.0, 1.4, turn), 1.0, gone) : 1.0;
        result = mix(result, wide, outside);
    }
    return result;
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
    float glow = (pow(toSun, 6.0) * 0.35 + pow(toSun, 40.0) * 0.35) * day * (1.0 - SkyBottom.a) * (1.0 - Options.w);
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
    vec3 base = color;

    float strength = Sun.w * (1.0 - Options.w);
    if (strength > 0.004) {
        float facing = smoothstep(0.0, 0.22, dot(normal, Sun.xyz));
        float light = facing > 0.0 && away < 260.0 ? facing * sunlight(position, normal, away, turn) : facing;
        // Far away the baked shadows of the game have to do.
        light = mix(light, 1.0, smoothstep(120.0, 260.0, away));
        vec3 shade = mix(vec3(0.42, 0.5, 0.66), vec3(0.5, 0.55, 0.65), 1.0 - day);
        vec3 bright = mix(vec3(1.0), SunColour.rgb * 1.12, day);
        color *= mix(vec3(1.0), mix(shade, bright, light), strength);
    }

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
    vec2 ground = position.xz + Eye.xz;
    float puddle = 0.0;
    if (wet > 0.01) {
        puddle = smoothstep(0.42, 0.68, noise(ground * 0.23) * 0.7 + noise(ground * 0.9) * 0.3);
        float mirror = pow(1.0 - max(dot(-look, normal), 0.0), 3.0);
        color *= 1.0 - wet * (0.1 + 0.18 * puddle);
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
        color += (base * 6.0 + 0.03) * added * Air.z + shine * wet * (0.3 + 0.9 * puddle) * Air.z;
    }

    // Thicker near the sea level, brighter towards the sun.
    if (Options.w < 0.5) {
        float height = max(Eye.w + position.y * 0.5, 0.0);
        float haze = (1.0 - exp(-away * Air.x * 0.0011 * exp(-height / 90.0))) * 0.55;
        vec3 air = SkyBottom.rgb + SunColour.rgb * glow;
        color = mix(color, air, haze);
        color += SunColour.rgb * glow * haze * 0.5;
    }
    if (Air.w > 0.01) {
        color = sandstorm(color, look, away);
    }
    color += base * Air.y * vec3(1.5, 1.65, 1.9) * (0.4 + 0.6 * max(normal.y, 0.0));
    fragColor = vec4(color, 1.0);
}
