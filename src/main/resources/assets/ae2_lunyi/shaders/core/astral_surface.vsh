#version 150
uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
in vec3 Position;
in vec2 UV0;
in vec4 Color;
out vec3 viewPos;
out vec3 radial;
out vec3 localPos;
out vec2 uv;
out vec4 tint;
void main() {
    vec4 p = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * p;
    viewPos = p.xyz;
    radial = mat3(ModelViewMat) * Position;
    localPos = Position;
    uv = UV0;
    tint = Color;
}
