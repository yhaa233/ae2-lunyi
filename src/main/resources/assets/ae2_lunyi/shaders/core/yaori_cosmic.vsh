#version 150

in vec3 Position;
in vec4 Color;
in vec2 UV0;
in ivec2 UV1;
in ivec2 UV2;
in vec3 Normal;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform float CosmicExternalScale;

out vec4 vertexColor;
out vec2 texCoord0;
out vec3 viewDir;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;

    vertexColor = Color;
    texCoord0 = UV0;

    vec3 worldRay = normalize(viewPos.xyz);
    vec3 guiRay = vec3(gl_Position.xy / max(abs(gl_Position.w), 0.0001), -1.0);
    viewDir = mix(guiRay, worldRay, CosmicExternalScale);
}
