#version 300 es
// Stanza e oggetti: metri, occhi nell'origine quando la testa è al centro, schermo in fondo a -z.
precision highp float;
uniform mat4 uMvp;
uniform mat4 uPose;      // dove sta l'oggetto; identità per la stanza
uniform float uUnit;     // metri per unità di aPos
uniform float uObject;
layout(location = 0) in vec4 aPos;   // w = materiale
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aLight;
layout(location = 3) in vec2 aDetail;
out vec3 vPos;
out vec3 vNormal;
out vec3 vLocal;
centroid out vec2 vLight;
out vec2 vDetail;
flat out int vMat;
void main() {
    vLocal = aPos.xyz * uUnit;
    vPos = (uPose * vec4(vLocal, 1.0)).xyz;
    vNormal = mat3(uPose) * aNormal;
    vLight = aLight;
    vDetail = aDetail * mix(1.0 / 2048.0, 1.0 / 32000.0, uObject);
    vMat = int(aPos.w + 0.5);
    gl_Position = uMvp * vec4(vPos, 1.0);
}
