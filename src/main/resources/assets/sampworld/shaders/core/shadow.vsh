#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 4) in vec4 Row0;
layout(location = 5) in vec4 Row1;
layout(location = 6) in vec4 Row2;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out float alpha;

void main() {
    vec4 local = vec4(Position, 1.0);
    gl_Position = ModelViewMat * vec4(dot(Row0, local), dot(Row1, local), dot(Row2, local), 1.0);
    texCoord0 = UV0;
    alpha = Color.a;
}
