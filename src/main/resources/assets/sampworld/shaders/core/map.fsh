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

layout(location = 0) out vec4 fragColor;

// ModelOffset: light of the hour. ColorModulator: 1 for cut-out surfaces, fog start, fog end, alpha below which a pixel is dropped.
// TextureMat columns: direction of the sun and its strength; upper sky; lower sky; share of the night colours.
void main() {
    vec4 image = texture(Sampler0, texCoord0);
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
