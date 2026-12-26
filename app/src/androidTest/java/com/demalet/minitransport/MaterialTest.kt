package com.demalet.minitransport

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.filament.filamat.MaterialBuilder
import com.google.android.filament.filamat.MaterialBuilder.*
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Fabrique les matieres de la maquette. A relancer quand Filament change de version : tools/materials.sh les range dans assets. */
@RunWith(AndroidJUnit4::class)
class MaterialTest {
    private fun make(name: String, setup: MaterialBuilder.() -> Unit) {
        val p = MaterialBuilder().name(name).platform(Platform.MOBILE).targetApi(TargetApi.OPENGL).optimization(Optimization.PERFORMANCE).apply(setup).build()
        assertTrue(name, p.isValid)
        val b = ByteArray(p.buffer.remaining()); p.buffer.get(b)
        File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "$name.filamat").writeBytes(b)
    }
    @Test fun materials() {
        MaterialBuilder.init()
        // Alpha du sommet : 1 couleur propre, 0 multiple de la teinte, entre les deux une fenetre qui s'allume.
        make("solid") {
            shading(Shading.LIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); uniformParameter(UniformType.FLOAT, "rough"); uniformParameter(UniformType.FLOAT, "glow"); uniformParameter(UniformType.FLOAT4, "year"); uniformParameter(UniformType.FLOAT, "leafy"); specularAntiAliasing(true)
            material(NOISE + SEASONS + """void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec4 v = getColor(); vec3 own = pow(v.rgb, vec3(2.2));
                float lamp = step(0.25, v.a) * step(v.a, 0.75);
                vec3 c = v.a < 0.25 || (lamp > 0.0 && v.r > 0.999 && v.b > 0.999) ? own * materialParams.tint.rgb : own;
                vec4 y = materialParams.year;
                float pink = 0.0;
                if (materialParams.leafy > 0.0 && v.a > 0.75) {
                    // Les cerisiers ne sont roses qu'au printemps ; le reste de l'annee, verts comme les autres.
                    pink = smoothstep(0.12, 0.2, c.r - c.g) * step(c.g, c.b);
                    c = mix(c, dot(c, vec3(0.3, 0.6, 0.1)) * vec3(0.4, 0.62, 0.3), pink * (1.0 - smoothstep(0.05, 0.6, y.z)));
                }
                if (y.x + y.y + y.z > 0.004) {
                    highp vec3 p = getUserWorldPosition();
                    float grass = 1.0;
                    if (materialParams.leafy < 0.0) {
                        // Le gazon d'une maison : lui seul prend la saison, le toit garde la couleur du jeu.
                        grass = v.a > 0.75 ? smoothstep(0.0, 0.02, min(c.g - c.r, c.g - c.b)) : 0.0;
                        c *= mix(vec3(1.0), vec3(1.12, 0.93, 0.68), 0.7 * y.y * grass) * mix(vec3(1.0), vec3(0.95, 1.05, 0.82), 0.8 * y.z * grass);
                    } else if (materialParams.leafy > 0.0) {
                        float leaf = v.a < 0.25 ? 1.0 : v.a > 0.75 ? smoothstep(0.0, 0.05, min(c.g - c.r, c.g - c.b)) : 0.0;
                        // Chaque arbre tourne a son heure.
                        float one = noise(p.xz * 3.3 + 17.0); float two = noise(p.xz * 3.3 + 61.0);
                        float turned = materialParams.leafy * smoothstep(two * 0.7, two * 0.7 + 0.3, y.y);
                        c = mix(c, autumn(one, y.w) * (v.a < 0.25 ? v.g : 1.0), turned * max(leaf, pink));
                        float bud = materialParams.leafy * leaf * smoothstep(0.52, 0.6, one) * smoothstep(two * 0.5, two * 0.5 + 0.5, y.z) * step(v.a, 0.25);
                        c = mix(c * mix(vec3(1.0), vec3(1.08, 1.12, 0.8), y.z * leaf), mix(vec3(0.86, 0.5, 0.58), vec3(0.9, 0.82, 0.8), smoothstep(0.66, 0.74, one)) * mix(vec3(1.0), vec3(0.3, 0.34, 0.46), y.w), bud);
                        // L'hiver, le bois nu grise sous la neige.
                        c = mix(c, vec3(dot(c, vec3(0.3, 0.6, 0.1))) * vec3(1.06, 0.98, 0.9), 0.6 * y.x * materialParams.leafy * max(leaf, pink));
                    }
                    float top = smoothstep(0.28, 0.72, getWorldGeometricNormalVector().y + 0.3 * (noise(p.xz * 13.0 + p.y * 9.0) - 0.5));
                    c = mix(c, white(y.w), 0.95 * top * smoothstep(0.0, 0.7, y.x) * (1.0 - lamp) * grass);
                }
                material.baseColor = vec4(c * shade(getUserWorldPosition().xz), 1.0);
                material.roughness = mix(materialParams.rough, 0.2, lamp); material.metallic = 0.0; material.reflectance = 0.42;
                material.emissive = vec4(c * lamp * materialParams.glow, 0.0);
            }""")
        }
        // Terrain : la couleur vient de la hauteur, de la pente et de la place sur la carte. Sommet : r nuance, g colline boisee, b plage.
        make("land") {
            shading(Shading.LIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); uniformParameter(UniformType.FLOAT, "rough"); uniformParameter(UniformType.FLOAT, "glow"); uniformParameter(UniformType.FLOAT4, "year")
            material(NOISE + SEASONS + """void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec4 v = getColor(); highp vec3 p = getUserWorldPosition(); vec3 t = materialParams.tint.rgb; float arid = 1.0 - materialParams.tint.a;
                float wide = noise(p.xz * 0.55); float fine = noise(p.xz * 6.0);
                vec3 c = t * (0.84 + 0.2 * v.r) * (0.95 + 0.1 * wide) * (0.97 + 0.06 * fine);
                c = mix(c, t * mix(vec3(0.46, 0.66, 0.4), vec3(0.95, 0.86, 0.74), arid), v.g);
                // Herbe : des plaques plus grasses ou plus seches, des touffes, des brins, et quelques fleurs. Chaque grain s'efface avant de scintiller.
                float px = length(fwidth(p.xz)); float near1 = 1.0 - smoothstep(0.05, 0.16, px); float near2 = 1.0 - smoothstep(0.014, 0.05, px);
                float lush = smoothstep(0.36, 0.66, noise(p.xz * 1.25 + 3.0) * 0.6 + noise(p.xz * 3.1) * 0.4);
                c *= mix(vec3(1.04, 1.0, 0.88), mix(vec3(0.86, 0.98, 0.8), vec3(0.97, 0.93, 0.84), arid), lush);
                if (near1 > 0.0) {
                highp vec2 q1 = p.xz + 0.05 * vec2(noise(p.xz * 5.0), noise(p.xz * 5.0 + 9.0));
                float tuft = noise(q1 * 17.0) * 0.55 + noise(q1 * 34.0 + 5.0) * 0.45; float blade = near2 > 0.0 ? noise(q1 * vec2(120.0, 46.0)) * 0.5 + noise(q1.yx * vec2(120.0, 46.0) + 3.0) * 0.5 : 0.5;
                c *= 1.0 + near1 * 0.34 * (tuft - 0.5) + near2 * 0.3 * (blade - 0.5);
                highp vec2 fl = p.xz * 15.0; float bud = 1.0 - smoothstep(0.1, 0.17, length(fract(fl) - 0.5 + 0.5 * (vec2(hash(floor(fl)), hash(floor(fl) + 7.0)) - 0.5)));
                c = mix(c, hash(floor(fl) + 2.0) > 0.5 ? vec3(1.5, 1.35, 0.55) * t : vec3(1.7) * t, (1.0 - arid) * bud * near1 * step(0.86 - 0.3 * materialParams.year.z, hash(floor(fl) + 4.0)) * (1.0 - materialParams.year.y) * smoothstep(0.5 - 0.3 * materialParams.year.z, 0.7 - 0.25 * materialParams.year.z, noise(p.xz * 0.9 + 11.0)) * (1.0 - v.b) * smoothstep(0.75, 0.9, getWorldGeometricNormalVector().y) * 0.8);
                }
                // Au loin, des champs : parcelles de travers, une teinte chacune, une haie entre deux.
                highp vec2 e = max(abs(p.xz - vec2(8.0, 4.5)) - vec2(8.6, 5.4), 0.0);
                float out_ = (1.0 - 0.9 * arid) * smoothstep(0.6, 3.0, length(e)) * smoothstep(0.42, 0.56, noise(p.xz * 0.16 + 7.0)) * (1.0 - smoothstep(0.5, 1.3, p.y));
                highp vec2 q = mat2(0.82, 0.57, -0.57, 0.82) * p.xz / vec2(2.3, 1.5); q.x += 0.5 * mod(floor(q.y), 2.0);
                highp vec2 id = floor(q); vec2 f = fract(q); float h = hash(id);
                vec3 crop = h < 0.3 ? vec3(1.08, 0.98, 0.62) : h < 0.55 ? vec3(0.66, 0.86, 0.5) : h < 0.8 ? vec3(0.86, 1.0, 0.72) : vec3(0.92, 0.78, 0.6);
                float w = 0.02 + length(fwidth(q)); vec2 g = min(f, 1.0 - f); float hedge = 1.0 - smoothstep(0.03, 0.03 + w, min(g.x * 1.5, g.y));
                c = mix(c, mix(t * crop, t * vec3(0.42, 0.6, 0.38), hedge * 0.7), out_ * 0.85);
                // Relief lisible d'un coup d'oeil : les hauteurs plus chaudes, les creux plus frais, et de fines courbes de niveau.
                c *= mix(mix(vec3(0.86, 0.97, 0.9), vec3(0.98, 0.95, 0.88), arid), vec3(1.1, 1.02, 0.88), smoothstep(-0.3, 0.38, p.y));
                float steep = 1.0 - getWorldGeometricNormalVector().y;
                highp float q8 = p.y / 0.085; float w8 = fwidth(q8); float line = (1.0 - smoothstep(0.03 + w8 * 0.5, 0.03 + w8 * 1.6, abs(fract(q8) - 0.5))) * (1.0 - smoothstep(0.25, 0.6, w8));
                c *= 1.0 - 0.13 * line * (1.0 - smoothstep(0.7, 1.2, p.y)) * (1.0 - smoothstep(0.18, 0.34, steep));
                // Saisons : l'herbe se dore, reverdit, puis la neige vient par plaques et finit par tout couvrir. Les parois restent nues.
                vec4 y = materialParams.year;
                if (y.x + y.y + y.z > 0.004) {
                    c *= mix(vec3(1.0), vec3(1.12, 0.93, 0.68), 0.7 * y.y) * mix(vec3(1.0), vec3(0.95, 1.05, 0.82), 0.8 * y.z);
                    float leaves = smoothstep(0.6, 0.74, noise(p.xz * 2.4 + 31.0) * 0.6 + noise(p.xz * 8.0) * 0.4) * y.y; c = mix(c, autumn(noise(p.xz * 9.0), y.w) * 0.9, 0.4 * leaves);
                    c = mix(c, vec3(dot(c, vec3(0.3, 0.6, 0.1))) * vec3(1.04, 0.98, 0.88), 0.5 * smoothstep(0.0, 0.5, y.x));
                    float n8 = noise(p.xz * 1.9 + 23.0) * 0.6 + noise(p.xz * 6.5) * 0.4;
                    float cover = smoothstep(n8 - 0.14, n8 + 0.14, y.x * 1.32 - 0.14) * (1.0 - smoothstep(0.22, 0.42, steep));
                    c = mix(c, white(y.w) * (0.93 + 0.07 * wide) * (0.97 + 0.05 * fine) * (1.0 - 0.1 * line * (1.0 - smoothstep(0.7, 1.2, p.y))) * mix(1.0, 0.94, hedge * out_), 0.96 * cover);
                }
                // Plage, roche des pentes, neige des sommets.
                float lum = dot(t, vec3(0.333));
                c = mix(c, vec3(1.72, 1.45, 1.05) * lum * (0.94 + 0.1 * fine) * mix(0.72, 1.0, smoothstep(-0.062, -0.045, p.y)), smoothstep(0.35, 0.65, v.b + 0.12 * (fine - 0.5)) * 0.95);
                // Au desert, la roche est de gres rouge, en bancs superposes.
                vec3 stone = mix(vec3(0.98, 0.93, 0.9) * lum * (0.8 + 0.3 * wide), t * vec3(1.02, 0.7, 0.52) * (0.9 + 0.14 * smoothstep(-0.4, 0.4, sin(p.y * 26.0 + 2.0 * wide))), arid);
                // Montagne : la roche se ravine et se strate, la neige tient sur les replats et laisse nus les a-pics.
                float peak = smoothstep(0.9, 1.9, p.y); float rocky = smoothstep(0.16, 0.34, steep) * smoothstep(0.1, 0.34, p.y);
                if (p.y < 0.88) c = mix(c, stone, rocky * (0.72 + 0.28 * smoothstep(0.35, 0.6, noise(p.xz * 9.0 + p.y * 14.0))));
                else {
                    float crag = noise(p.xz * 1.6 + p.y * 0.7) * 0.5 + noise(p.xz * 3.9 - p.y * 1.7) * 0.32 + mix(0.5, noise(p.xz * 11.0 + p.y * 4.0), 1.0 - smoothstep(0.03, 0.12, px)) * 0.18;
                    // Couloirs : des stries qui descendent la paroi, lues de face quel que soit son cap.
                    vec2 face = getWorldGeometricNormalVector().xz; face = face * face + 0.0001; float side = smoothstep(0.3, 0.7, face.x / (face.x + face.y));
                    float gully = 0.62 * mix(noise(vec2(p.x * 3.1 + crag, p.y * 0.42 + 7.0)), noise(vec2(p.z * 3.1 + crag, p.y * 0.42)), side) + 0.38 * mix(noise(vec2(p.x * 8.3, p.y * 0.9)), noise(vec2(p.z * 8.3, p.y * 0.9 + 4.0)), side);
                    stone *= mix(1.0, (0.62 + 0.5 * crag) * (0.7 + 0.56 * smoothstep(0.22, 0.75, gully)) * (0.95 + 0.07 * sin(p.y * 7.5 + 5.0 * crag)), peak);
                    c = mix(c, stone, max(rocky, (1.0 - arid) * smoothstep(1.5, 2.1, p.y + 0.8 * (crag - 0.5))));
                    float hold = 1.0 - smoothstep(0.27, 0.37, steep + 0.42 * (crag - 0.5) + 0.2 * (gully - 0.5) - 0.035 * (p.y - 2.6));
                    vec3 snow = vec3(2.0, 2.05, 2.15) * lum * mix(vec3(0.84, 0.9, 0.98), vec3(1.0), smoothstep(0.3, 0.6, gully) * 0.5 + 0.5 * smoothstep(0.35, 0.6, crag));
                    c = mix(c, snow, (1.0 - arid) * smoothstep(2.0, 2.8, p.y + 0.9 * (crag - 0.4) - steep) * hold);
                }
                material.baseColor = vec4(c * shade(p.xz), 1.0); material.roughness = materialParams.rough; material.metallic = 0.0; material.reflectance = 0.35;
            }""")
        }
        make("clear") {
            shading(Shading.UNLIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); blending(BlendingMode.ADD); depthWrite(false); doubleSided(true)
            material("""void material(inout MaterialInputs material) {
                prepareMaterial(material);
                float a = getColor().a; material.baseColor = vec4(materialParams.tint.rgb * a * a * materialParams.tint.a * 0.5, 0.0);
            }""")
        }
        // Eau. Sommet r : distance a la rive, 0 au bord, 1 au large. La houle est calee sur la carte, jamais sur la camera.
        make("water") {
            shading(Shading.LIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); uniformParameter(UniformType.FLOAT, ParameterPrecision.HIGH, "clock")
            material(NOISE + """void material(inout MaterialInputs material) {
                highp vec2 p = getUserWorldPosition().xz; highp float t = materialParams.clock; float deep = (getColor().r - 0.15) / 0.85;
                // Vue de loin, une vague plus petite que le pixel s'efface au lieu de scintiller.
                float px = length(fwidth(p)); float a1 = 1.0 - smoothstep(0.1, 0.35, px); float a2 = 1.0 - smoothstep(0.05, 0.16, px);
                highp vec2 q = p + 0.12 * vec2(sin(p.y * 2.1 + t * 0.5), cos(p.x * 1.7 - t * 0.4));
                vec2 g = 0.5 * vec2(cos(q.x * 5.1 + q.y * 1.7 + t * 0.9), cos(q.y * 6.3 - q.x * 2.1 + t * 0.8))
                       + 0.4 * a1 * vec2(cos(q.x * 9.0 - q.y * 7.3 + t * 1.4), cos(q.y * 10.0 + q.x * 8.1 - t * 1.2))
                       + 0.25 * a2 * vec2(cos(q.x * 19.0 + q.y * 15.0 - t * 2.1), cos(q.y * 21.0 - q.x * 14.0 + t * 1.9));
                material.normal = normalize(vec3(g * 0.055, 1.0));
                prepareMaterial(material);
                vec3 c = materialParams.tint.rgb; vec3 shallow = c * vec3(1.35, 1.3, 1.16) + 0.02;
                c = mix(shallow, c * (0.93 + 0.1 * noise(p * 0.5 + t * 0.03)), smoothstep(0.0, 0.55, deep));
                // Deux lisieres d'ecume viennent mourir sur la plage.
                float d = deep * 7.0; float w = max(0.12, 0.8 * fwidth(d)); float n = noise(p * 4.0 + t * 0.2);
                float s1 = 0.35 + 0.18 * sin(t * 0.8 + 3.0 * noise(p * 0.8)); float s2 = 1.15 + 0.35 * sin(t * 0.55 + 4.0 * noise(p * 0.6 + 3.0));
                float foam = (1.0 - smoothstep(s1, s1 + w, d)) * 0.75 + (1.0 - smoothstep(0.05, 0.05 + w, abs(d - s2))) * 0.4 * smoothstep(0.35, 0.6, n) * (1.0 - getColor().g);
                float lum = dot(materialParams.tint.rgb, vec3(0.333)); c = mix(c, vec3(2.3) * lum + 0.05, clamp(foam, 0.0, 1.0) * 0.8);
                material.baseColor = vec4(c * shade(p), 1.0); material.roughness = mix(0.2, 0.55, foam); material.metallic = 0.0; material.reflectance = 0.55;
            }""")
        }
    }
    private companion object {
        /** Couleurs des feuilles d'automne et de la neige ; la nuit les assombrit. */
        const val SEASONS = """
            vec3 autumn(float one, float night) { vec3 c = mix(vec3(0.7, 0.42, 0.08), vec3(0.64, 0.23, 0.05), smoothstep(0.36, 0.48, one)); c = mix(c, vec3(0.44, 0.1, 0.06), smoothstep(0.58, 0.7, one)); return c * mix(vec3(1.0), vec3(0.3, 0.36, 0.5), night); }
            vec3 white(float night) { return mix(vec3(0.76, 0.81, 0.88), vec3(0.22, 0.28, 0.4), night); }
        """
        /** Bruit doux et ombre des nuages qui passent. Calculs en pleine precision : la demi precision des telephones se voit sur les grandes cartes. */
        const val NOISE = """
            highp float hash(highp vec2 p) { highp vec3 q = fract(vec3(p.xyx) * 0.1031); q += dot(q, q.yzx + 33.33); return fract((q.x + q.y) * q.z); }
            float noise(highp vec2 p) { highp vec2 i = floor(p); highp vec2 f = p - i; f = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y); }
            float shade(highp vec2 p) { highp vec2 q = p * 0.13 - vec2(0.018, 0.007) * getUserTime().x; float n = noise(q) * 0.65 + noise(q * 2.3 + 5.0) * 0.35; return 1.0 - 0.26 * smoothstep(0.54, 0.72, n); }
        """
    }
}
