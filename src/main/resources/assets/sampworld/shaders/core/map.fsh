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

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in vec3 ray;
layout(location = 3) in vec4 direction;
layout(location = 4) in vec3 night;
layout(location = 5) in vec3 place;
layout(location = 6) flat in float cubes;

layout(location = 0) out vec4 fragColor;

// ModelOffset: light of the hour. ColorModulator: 1 for cut-out surfaces, fog start, fog end, alpha below which a pixel is dropped.
// TextureMat columns: direction of the sun and its strength; upper sky; lower sky; share of the night colours, and the eye in the lattice, below 0 for the smooth world.
// Pixels of Minecraft: 16 to a metre, more for small things.
const float LEAST = 16.0;

// The texture as squares of one colour each.
vec4 pixelated() {
    vec3 px = dFdx(place);
    vec3 py = dFdy(place);
    vec2 ux = dFdx(texCoord0);
    vec2 uy = dFdy(texCoord0);
    float a = dot(px, px);
    float b = dot(px, py);
    float c = dot(py, py);
    float whole = a * c - b * b;
    float pixels = max(LEAST, cubes);
    float cell = 1.0 / pixels;
    float near = 1.0 - smoothstep(0.5, 1.0, sqrt(max(a, c)) / cell);
    if (near <= 0.0 || whole <= 1e-20) {
        return texture(Sampler0, texCoord0);
    }
    // The normal points to the eye. The surface may lie exactly on the lattice; from a little inside the squares do not flicker.
    vec3 face = normalize(cross(px, py));
    vec3 inside = place - face * 0.003;
    vec3 back = (floor(inside * pixels) + 0.5) * cell - inside;
    float ax = dot(back, px);
    float ay = dot(back, py);
    vec2 steps = vec2(ax * c - ay * b, ay * a - ax * b) / whole;
    vec2 uv = texCoord0 + ux * steps.x + uy * steps.y;
    // The average of the square, not one of its many texels.
    float grow = cell / sqrt(max(min(a, c), 1e-12));
    vec4 square = textureGrad(Sampler0, uv, ux * max(grow, 1.0) * 0.7, uy * max(grow, 1.0) * 0.7);
    if (cubes > 63.0) {
        // A wire thinner than a square still fills it.
        square.a = min(square.a * 2.5, 1.0);
    }
    return mix(texture(Sampler0, texCoord0), square, near);
}

float chance(vec3 cell) {
    vec3 p = fract(mod(cell, 256.0) * 0.1031);
    p += dot(p, p.zyx + 31.32);
    return fract((p.x + p.y) * p.z);
}

void main() {
    bool cubic = TextureMat[3].y > -0.5;
    vec4 image = cubic ? pixelated() : texture(Sampler0, texCoord0);
    if (cubic && cubes > 0.5) {
        // No two cubes are quite alike.
        vec3 face = normalize(cross(dFdx(place), dFdy(place)));
        float size = length(fwidth(place)) * cubes;
        float tone = chance(floor((place - face * 0.004) * cubes)) - 0.5;
        image.rgb *= 1.0 + tone * 0.18 * (1.0 - smoothstep(0.3, 1.0, size));
    }
    vec4 color = image * vertexColor;
#ifdef ATMOSPHERE
    vec3 slope = cross(dFdx(ray), dFdy(ray));
#endif
    // Small copies of leaves and fences average to thin alpha; without this they vanish in the distance.
    vec2 texel = texCoord0 * vec2(textureSize(Sampler0, 0));
    vec2 across = dFdx(texel);
    vec2 down = dFdy(texel);
    float level = max(0.0, 0.5 * log2(max(dot(across, across), dot(down, down)) + 1e-6));
    float cover = color.a * (1.0 + ColorModulator.r * min(level, 5.0) * 0.25);
    if (cover < ColorModulator.a) {
        discard;
    }
    float away = length(ray);
    vec3 result = color.rgb * ModelOffset + image.rgb * night * TextureMat[3].x;
    if (dot(direction.xyz, direction.xyz) > 0.01) {
        vec3 normal = normalize(direction.xyz);
        vec3 look = ray / max(away, 0.001);
        // The high part keeps roofs brighter than sides when the sun is low.
        vec3 lamp = TextureMat[0].xyz * (TextureMat[0].y < 0.0 ? -1.0 : 1.0);
        vec3 light = normalize(lamp + vec3(0.25, 0.6, 0.15));
        float turned = dot(normal, light);
        float vehicle = step(0.25, direction.w);
        result *= mix(0.77 + 0.23 * turned, 0.72 + (turned > 0.0 ? 0.28 : 0.2) * turned, vehicle);
        float gloss = clamp(direction.w * 2.0 - 1.0, 0.0, 1.0);
        if (gloss > 0.01) {
            vec3 back = reflect(look, normal);
            vec3 sky = mix(TextureMat[2].rgb, TextureMat[1].rgb, sqrt(clamp(back.y, 0.0, 1.0)));
            vec3 around = mix(vec3(0.22) * ModelOffset, sky, smoothstep(-0.15, 0.15, back.y));
            float mirror = gloss * (0.07 + 0.4 * pow(1.0 - abs(dot(look, normal)), 4.0));
            float shine = pow(max(dot(back, normalize(lamp + vec3(0.0, 0.05, 0.0))), 0.0), 60.0);
            result = mix(result, around, mirror) + ModelOffset * shine * 0.45 * gloss * TextureMat[0].w;
        }
    }
    float fog = clamp((away - ColorModulator.g) / (ColorModulator.b - ColorModulator.g), 0.0, 1.0);
    result = mix(result, FogColor.rgb, fog);
#ifdef ATMOSPHERE
    vec3 view = ray / max(away, 0.001);
    vec3 face = dot(slope, slope) > 1e-14 ? normalize(slope) : -view;
    face = dot(face, view) > 0.0 ? -face : face;
    result = aired(sunlit(result, ray, face, away, hash(gl_FragCoord.xy) * 6.2832), ray, view, away);
#endif
#ifdef SOLID
    // The light over the finished world tells people from the map by the alpha.
    fragColor = vec4(result, 0.5);
#else
    fragColor = vec4(result, color.a);
#endif
}
