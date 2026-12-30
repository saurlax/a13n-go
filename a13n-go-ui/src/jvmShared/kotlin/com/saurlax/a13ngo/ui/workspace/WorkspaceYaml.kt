package com.saurlax.a13ngo.ui.workspace

import com.saurlax.a13ngo.ui.resources.*
import org.yaml.snakeyaml.DumperOptions
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import org.yaml.snakeyaml.error.YAMLException
import org.yaml.snakeyaml.events.NodeEvent
import org.yaml.snakeyaml.representer.Representer

// Configuration sources can come from a remote workspace. Never construct Java objects
// from tags, or expand anchors that the Harness configuration loader itself rejects.
internal fun parseConfig(text: String): MutableMap<String, Any?> {
    val limits = LoaderOptions().apply {
        setAllowDuplicateKeys(false)
        nestingDepthLimit = 64
        maxAliasesForCollections = 0
    }
    val yaml = Yaml(SafeConstructor(limits))
    try {
        var count = 0
        for (event in yaml.parse(text.reader())) {
            if (event is NodeEvent) require(event.anchor == null && ++count <= 100_000)
        }
        val value = yaml.load<Any?>(text) ?: return linkedMapOf()
        require(value is MutableMap<*, *> && value.keys.all { it is String })
        @Suppress("UNCHECKED_CAST")
        return value as MutableMap<String, Any?>
    } catch (_: YAMLException) {
        // Parser diagnostics may contain credentials or other user-provided source lines.
        throw IllegalArgumentException("Invalid workspace configuration")
    }
}

internal fun dumpConfig(data: Map<String, Any?>): String {
    val options = DumperOptions().apply {
        defaultFlowStyle = DumperOptions.FlowStyle.BLOCK
        splitLines = false
    }
    return Yaml(SafeConstructor(LoaderOptions()), Representer(options), options).dump(data)
}
