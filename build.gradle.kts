import com.android.ide.common.vectordrawable.Svg2Vector
import java.io.ByteArrayOutputStream

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.compose.compiler) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.ksp) apply false
  alias(libs.plugins.room) apply false
}

tasks.register("convertLauncherIcon") {
  group = "graphics"
  description = "Convert the launcher icon SVG layers to Android VectorDrawables."

  val layers = listOf("ic_launcher_foreground", "ic_launcher_background").associate { name ->
    layout.projectDirectory.file("assets/$name.svg").asFile to
      layout.projectDirectory.file("app/src/main/res/drawable/$name.xml").asFile
  }
  inputs.files(layers.keys)
  outputs.files(layers.values)

  doLast {
    val converted = layers.map { (svg, drawable) ->
      val xml = ByteArrayOutputStream()
      val diagnostics = Svg2Vector.parseSvgToXml(svg.toPath(), xml)
      check(diagnostics.isNullOrBlank() && xml.size() > 0) {
        "Could not convert ${svg.name} to VectorDrawable.\n${diagnostics.orEmpty()}".trimEnd()
      }
      drawable to xml.toByteArray()
    }
    converted.forEach { (drawable, xml) -> drawable.writeBytes(xml) }
  }
}
