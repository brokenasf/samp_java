#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D ColorSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

#ifdef BRIGHT
void main() {
    vec2 texel = 1.0 / vec2(textureSize(ColorSampler, 0));
    vec3 sum = texture(ColorSampler, texCoord + texel * vec2(-1.0, -1.0)).rgb + texture(ColorSampler, texCoord + texel * vec2(1.0, -1.0)).rgb
            + texture(ColorSampler, texCoord + texel * vec2(-1.0, 1.0)).rgb + texture(ColorSampler, texCoord + texel).rgb;
    sum *= 0.25;
    float peak = max(sum.r, max(sum.g, sum.b));
    fragColor = vec4(sum * smoothstep(0.72, 1.0, peak), 1.0);
}
#else
#ifdef SIDEWAYS
const vec2 WAY = vec2(1.0, 0.0);
#else
const vec2 WAY = vec2(0.0, 1.0);
#endif
void main() {
    vec2 step = WAY / vec2(textureSize(ColorSampler, 0));
    vec3 sum = texture(ColorSampler, texCoord).rgb * 0.16;
    float weight = 0.16;
    for (int i = 1; i < 8; i++) {
        float share = exp(-float(i * i) / 18.0) * 0.16;
        float at = float(i) * 1.8;
        sum += (texture(ColorSampler, texCoord + step * at).rgb + texture(ColorSampler, texCoord - step * at).rgb) * share;
        weight += share * 2.0;
    }
    fragColor = vec4(sum / weight, 1.0);
}
#endif
