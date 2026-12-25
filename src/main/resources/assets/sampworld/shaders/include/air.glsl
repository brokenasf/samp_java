#ifndef SAMPWORLD_AIR_GLSL
#define SAMPWORLD_AIR_GLSL

// Light, haze and sand for everything that is drawn. Needs scene.glsl and a ShadowSampler above.
const vec2 DISC[9] = vec2[](vec2(0.0), vec2(0.94, 0.12), vec2(-0.42, 0.85), vec2(-0.78, -0.45), vec2(0.33, -0.9),
        vec2(0.45, 0.4), vec2(-0.25, 0.3), vec2(-0.35, -0.3), vec2(0.35, -0.35));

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

// How strongly the air shines around the sun.
float halo(vec3 look) {
    float toSun = max(dot(look, Disc.xyz), 0.0);
    return (pow(toSun, 6.0) * 0.35 + pow(toSun, 40.0) * 0.35) * SunColour.a * (1.0 - SkyBottom.a) * (1.0 - Options.w);
}

vec3 sunlit(vec3 color, vec3 position, vec3 normal, float away, float turn) {
    float strength = Sun.w * (1.0 - Options.w);
    if (strength <= 0.004) {
        return color;
    }
    float facing = smoothstep(0.0, 0.22, dot(normal, Sun.xyz));
    // What the player holds before the eyes is lit from beside the body, not from inside its shadow.
    vec3 from = position + (More.x > 0.5 && away < 1.3 ? Sun.xyz * 0.7 : vec3(0.0));
    float light = facing > 0.0 && away < 260.0 ? facing * sunlight(from, normal, away, turn) : facing;
    // Far away the baked shadows of the game have to do.
    light = mix(light, 1.0, smoothstep(120.0, 260.0, away));
    vec3 shade = mix(vec3(0.42, 0.5, 0.66), vec3(0.5, 0.55, 0.65), 1.0 - SunColour.a);
    vec3 bright = mix(vec3(1.0), SunColour.rgb * 1.12, SunColour.a);
    return color * mix(vec3(1.0), mix(shade, bright, light), strength);
}

// Haze thicker near the sea level and brighter towards the sun, then sand.
vec3 aired(vec3 color, vec3 position, vec3 look, float away) {
    if (Options.w > 0.5) {
        return color;
    }
    float glow = halo(look);
    float height = max(Eye.w + position.y * 0.5, 0.0);
    float haze = (1.0 - exp(-away * Air.x * 0.0011 * exp(-height / 90.0))) * 0.55;
    color = mix(color, SkyBottom.rgb + SunColour.rgb * glow, haze);
    color += SunColour.rgb * glow * haze * 0.5;
    return Air.w > 0.01 ? sandstorm(color, look, away) : color;
}

#endif
