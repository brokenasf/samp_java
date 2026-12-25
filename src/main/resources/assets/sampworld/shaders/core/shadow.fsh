#version 330
#extension GL_ARB_separate_shader_objects : require

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in float alpha;

void main() {
    if (texture(Sampler0, texCoord0).a * alpha < 0.4) {
        discard;
    }
}
