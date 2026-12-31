package com.bioos

import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardOpenOption.CREATE_NEW

/** Only the opt-in switches may be read before the respective boundary. */
internal class TestLab(private val env: (String) -> String? = System::getenv) {
    companion object { val current = TestLab() }

    fun option(name: String): String? =
        if (env("BIOOS_LAB") == "1") env(name)?.takeIf { it.isNotBlank() } else null

    fun input(child: String, override: String? = null): File {
        val root = option("BIOOS_LAB_INPUT")
        assumeTrue("Set BIOOS_LAB=1 and BIOOS_LAB_INPUT to run lab fixtures", root != null)
        return override?.let(::option)?.let(::File) ?: File(checkNotNull(root), child)
    }

    fun networkOption(name: String): String? =
        if (option("BIOOS_LAB_NETWORK") == "1") option(name) else null

    fun providerKey(switch: String): String? {
        if (networkOption(switch) != "1") return null
        return networkOption("GEMINI_API_KEY")
            ?: networkOption("BIOOS_LAB_KEY_FILE")?.let { File(it).readText().trim().removePrefix("\uFEFF").trim() }
    }

    // Public, in-tree fixtures need no permission. Never reuse a previous run directory.
    fun reports(prefix: String): File {
        require(prefix.matches(Regex("[a-zA-Z0-9_-]+")))
        val root = File(option("BIOOS_LAB_OUTPUT") ?: "build/reports/lab")
        Files.createDirectories(root.toPath())
        return Files.createTempDirectory(root.toPath(), "$prefix-").toFile().also {
            println("BioOS QA reports → $it")
        }
    }
}

internal fun File.writeNew(text: String, charset: java.nio.charset.Charset = Charsets.UTF_8) {
    Files.write(toPath(), text.toByteArray(charset), CREATE_NEW)
}
