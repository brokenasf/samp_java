#version 330
#extension GL_ARB_separate_shader_objects : require

layout(location = 0) in vec2 offset;
layout(location = 1) in vec4 colour;

layout(location = 0) out vec4 fragColor;

void main() {
    float far = length(offset);
    float edge = max(1.0 - far, 0.0);
    fragColor = vec4((colour.rgb * edge * edge * edge * 0.55 + vec3(1.0) * smoothstep(0.16, 0.0, far) * 0.6) * colour.a, 0.0);
}
