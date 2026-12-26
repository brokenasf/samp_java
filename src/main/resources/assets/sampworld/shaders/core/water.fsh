#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

#ifdef ATMOSPHERE
#include <sampworld:scene.glsl>
uniform sampler2D ShadowSampler;
#include <sampworld:air.glsl>
#endif

// Metres of the game: x to the east, y to the north.
layout(location = 0) in vec2 spot;
// From the eye to the water, in axes of Minecraft.
layout(location = 1) in vec3 ray;

layout(location = 0) out vec4 fragColor;

// TextureMat columns: direction of the sun and its strength; upper sky and time; lower sky and rain; water and its opacity.
// ColorModulator: fog start, fog end, 1 for a world in cubes. ModelOffset: light of the hour.
const float TEXEL = 1.5 / 256.0;
// Squares to a metre near the eye.
const float PIXELS = 4.0;

vec2 place;

float height(vec2 uv) {
    return dot(texture(Sampler0, uv).rgb, vec3(0.333));
}

// Slope of one layer of the wave texture, and its height.
vec3 layer(vec2 uv) {
    float here = height(uv);
    return vec3(height(uv + vec2(TEXEL, 0.0)) - here, height(uv + vec2(0.0, TEXEL)) - here, here);
}

vec2 swell(vec2 way, float size, float speed, float time) {
    return way * cos(dot(place, way) * 6.2832 / size + time * speed);
}

// Rings of rain drops, one drop at a time in every cell.
vec2 drops(vec2 p, float time) {
    vec2 cell = floor(p);
    vec2 random = fract(sin(vec2(dot(cell, vec2(127.1, 311.7)), dot(cell, vec2(269.5, 183.3)))) * 43758.5453);
    float age = fract(time * 1.3 + random.x);
    vec2 offset = fract(p) - 0.3 - 0.4 * random;
    float far = length(offset);
    float edge = far - age * 0.45;
    float ring = sin(edge * 45.0) * (1.0 - smoothstep(0.0, 0.08, abs(edge))) * (1.0 - age);
    return offset / max(far, 0.01) * ring;
}

void main() {
    float time = TextureMat[1].w;
    float rain = TextureMat[2].w;
    float away = length(ray);
    place = ColorModulator.b > 0.5 ? mix((floor(spot * PIXELS) + 0.5) / PIXELS, spot, smoothstep(0.3, 1.0, length(fwidth(spot)) * PIXELS)) : spot;
    vec3 look = ray / away;

    // Three turned layers of different sizes do not repeat together.
    mat2 turnA = mat2(0.8, 0.6, -0.6, 0.8);
    mat2 turnB = mat2(0.28, 0.96, -0.96, 0.28);
    vec3 big = layer(turnB * place / 71.0 + time * vec2(0.004, 0.006));
    vec3 middle = layer(place / 23.0 + time * vec2(0.013, 0.009));
    vec3 fine = layer(turnA * place / 8.7 - time * vec2(0.021, 0.027));
    float near = 1.0 / (1.0 + away / 60.0);
    float open = 1.0 / (1.0 + away / 400.0);
    vec2 slope = (transpose(turnB) * big.xy * 1.6 + middle.xy * 1.6) * open + transpose(turnA) * fine.xy * 1.8 * near;
    slope += (swell(vec2(0.8, 0.6), 19.0, 1.7, time) * 0.035 + swell(vec2(-0.5, 0.866), 11.0, 2.2, time) * 0.025
            + swell(vec2(0.97, -0.24), 31.0, 1.2, time) * 0.03) * open;
    slope *= 1.0 + rain * 0.5;
    if (rain > 0.01 && away < 60.0) {
        slope += (drops(place * 1.1, time) + drops(place * 1.7 + 5.3, time + 0.4)) * 0.35 * rain * (1.0 - away / 60.0);
    }
    vec3 normal = normalize(vec3(-slope.x, 1.0, slope.y));
    if (look.y > 0.0) {
        normal.y = -normal.y;
    }

    float facing = max(dot(-look, normal), 0.0);
    float mirror = 0.04 + 0.66 * pow(1.0 - facing, 4.0);
    // Waves turned away from the eye would mirror the sea bed, so the reflection stays above the horizon.
    vec3 back = reflect(look, normal);
    back.y = abs(back.y);
    vec3 sky = mix(TextureMat[2].rgb, TextureMat[1].rgb, sqrt(clamp(back.y, 0.0, 1.0)));

    float relief = (big.z * 0.3 + middle.z * 0.4 + fine.z * 0.3 - 0.5) * open;
    vec3 body = TextureMat[3].rgb * ModelOffset * (0.62 + relief * 0.7);
    vec3 color = mix(body, sky, mirror);

    vec3 sun = TextureMat[0].xyz;
    bool day = sun.y > 0.0;
    vec3 lamp = day ? mix(vec3(1.0, 0.5, 0.2), vec3(1.0, 0.95, 0.82), smoothstep(0.0, 0.45, sun.y)) : vec3(0.35, 0.42, 0.55);
    float shine = max(dot(back, day ? sun : -sun), 0.0);
    color += lamp * TextureMat[0].w * smoothstep(0.0, 0.08, abs(sun.y)) * (pow(shine, 260.0) * 1.1 + pow(shine, 28.0) * 0.16);

    float fog = clamp((away - ColorModulator.r) / (ColorModulator.g - ColorModulator.r), 0.0, 1.0);
    float alpha = TextureMat[3].a * mix(0.86, 1.0, clamp(mirror * 2.0, 0.0, 1.0));
    color = mix(color, FogColor.rgb, fog);
    alpha = mix(alpha, 1.0, fog);
#ifdef ATMOSPHERE
    color = aired(sunlit(color, ray, vec3(0.0, 1.0, 0.0), away, hash(gl_FragCoord.xy) * 6.2832), ray, look, away);
#endif
    fragColor = vec4(color, alpha);
}
