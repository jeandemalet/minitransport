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
            shading(Shading.LIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); uniformParameter(UniformType.FLOAT, "rough"); uniformParameter(UniformType.FLOAT, "glow")
            material("""void material(inout MaterialInputs material) {
                prepareMaterial(material);
                vec4 v = getColor(); vec3 own = pow(v.rgb, vec3(2.2));
                float lamp = step(0.25, v.a) * step(v.a, 0.75);
                vec3 c = v.a < 0.25 || (lamp > 0.0 && v.r > 0.999 && v.b > 0.999) ? own * materialParams.tint.rgb : own;
                material.baseColor = vec4(c, 1.0);
                material.roughness = mix(materialParams.rough, 0.2, lamp); material.metallic = 0.0; material.reflectance = 0.42;
                material.emissive = vec4(c * lamp * materialParams.glow, 0.0);
            }""")
        }
        make("clear") {
            shading(Shading.UNLIT); require(VertexAttribute.COLOR); uniformParameter(UniformType.FLOAT4, "tint"); blending(BlendingMode.ADD); depthWrite(false); doubleSided(true)
            material("""void material(inout MaterialInputs material) {
                prepareMaterial(material);
                float a = getColor().a; material.baseColor = vec4(materialParams.tint.rgb * a * a * materialParams.tint.a * 0.5, 0.0);
            }""")
        }
        make("water") {
            shading(Shading.LIT); uniformParameter(UniformType.FLOAT4, "tint"); uniformParameter(UniformType.FLOAT, "clock")
            material("""void material(inout MaterialInputs material) {
                vec3 p = getWorldPosition(); float t = materialParams.clock;
                float flat_ = step(0.5, getWorldGeometricNormalVector().y);
                vec2 g = vec2(cos(p.x * 5.1 + p.z * 1.7 + t * 0.9) * 0.5 + cos(p.x * 11.0 - p.z * 7.3 + t * 1.4) * 0.35 + cos(p.x * 23.0 + p.z * 19.0 - t * 2.1) * 0.18,
                              cos(p.z * 6.3 - p.x * 2.1 + t * 0.8) * 0.5 + cos(p.z * 13.0 + p.x * 8.1 - t * 1.2) * 0.35 + cos(p.z * 27.0 - p.x * 16.0 + t * 1.9) * 0.18);
                material.normal = normalize(vec3(g * 0.05 * flat_, 1.0));
                prepareMaterial(material);
                float crest = smoothstep(0.62, 1.0, g.x * g.y * 1.6 + 0.3);
                material.baseColor = vec4(materialParams.tint.rgb * (0.92 + 0.12 * crest * flat_), 1.0);
                material.roughness = 0.22; material.metallic = 0.0; material.reflectance = 0.5;
            }""")
        }
    }
}
