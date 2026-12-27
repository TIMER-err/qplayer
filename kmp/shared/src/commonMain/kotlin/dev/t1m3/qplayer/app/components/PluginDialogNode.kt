package dev.t1m3.qplayer.app.components

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.t1m3.qplayer.app.design.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.t1m3.qplayer.app.design.Ui
import dev.t1m3.qplayer.app.design.uiText
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * A parsed plugin dialog description (`PluginDialogState.json`): `{title, icon, refreshMs,
 * body: [node]}`. [title] / [icon] are null when the description leaves them out.
 */
@Immutable
data class PluginDialogDescription(
    val title: String?,
    val icon: String?,
    val refreshMs: Long,
    val body: List<PluginDialogNodeSpec>,
)

/**
 * One body node, validated host-side: `text` / `error` (with [style] `title` / `caption` /
 * body and [center]), `input` ([placeholder], initial [value], [secret]), `switch`
 * ([label], [desc], initial [checked], [enabled] unless false), `button` ([label],
 * [style] = miuix button type, [enabled] only when true), `row` (up to three button
 * [items]) and `spacer` ([height], default 8).
 */
@Immutable
data class PluginDialogNodeSpec(
    val type: String,
    val id: String = "",
    val style: String? = null,
    val text: String = "",
    val center: Boolean = false,
    val placeholder: String = "",
    val value: String = "",
    val secret: Boolean = false,
    val checked: Boolean = false,
    val label: String = "",
    val desc: String = "",
    val enabled: Boolean? = null,
    val height: Double? = null,
    val items: List<PluginDialogNodeSpec> = emptyList(),
)

/** Parses a plugin dialog description; null for "" or malformed JSON. */
fun parsePluginDialogDescription(json: String): PluginDialogDescription? {
    if (json.isBlank()) return null
    val root = runCatching { MiniJson(json).parse() }.getOrNull() as? Map<*, *> ?: return null
    val body = (root["body"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.let(::nodeOf) }
    return PluginDialogDescription(
        title = root["title"] as? String,
        icon = root["icon"] as? String,
        refreshMs = (root["refreshMs"] as? Double)?.toLong() ?: 0L,
        body = body,
    )
}

private fun nodeOf(m: Map<*, *>): PluginDialogNodeSpec = PluginDialogNodeSpec(
    type = m["type"] as? String ?: "",
    id = m["id"] as? String ?: "",
    style = m["style"] as? String,
    text = m["text"] as? String ?: "",
    center = m["center"] == true,
    placeholder = m["placeholder"] as? String ?: "",
    value = m["value"] as? String ?: "",
    secret = m["secret"] == true,
    checked = m["checked"] == true,
    label = m["label"] as? String ?: "",
    desc = m["desc"] as? String ?: "",
    enabled = m["enabled"] as? Boolean,
    height = m["height"] as? Double,
    items = (m["items"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.let(::nodeOf) },
)

/**
 * The edited values of a plugin dialog's inputs and switches. [toJson] builds the
 * `inputsJson` of `PluginsBridge.pluginDialogAction` from the nodes currently in [body]:
 * `{inputId: text, switchId: bool}`.
 */
@Stable
class PluginDialogInputs {
    internal val values = mutableStateMapOf<String, Any>()

    fun toJson(body: List<PluginDialogNodeSpec>): String {
        val sb = StringBuilder("{")
        var first = true
        for (node in body) {
            if (node.type != "input" && node.type != "switch") continue
            val v = values[node.id] ?: if (node.type == "switch") node.checked else node.value
            if (!first) sb.append(',')
            first = false
            sb.append(jsonString(node.id)).append(':')
            if (v is Boolean) sb.append(v) else sb.append(jsonString(v.toString()))
        }
        return sb.append('}').toString()
    }
}

/**
 * The QML `PluginDialogNode`: renders one [node] with QPlayer's own components. An input
 * or switch seeds its value from the node when its type/id first appears in this slot or
 * a new dialog session starts ([sessionRevision]); description refreshes keep edits.
 * Edits go to [inputs]; buttons, row buttons and switch toggles call [onSubmit] with the
 * node / item id (a switch updates [inputs] first). Everything is disabled while [busy].
 */
@Composable
fun PluginDialogNode(
    node: PluginDialogNodeSpec,
    inputs: PluginDialogInputs,
    sessionRevision: Long,
    busy: Boolean,
    onSubmit: (actionId: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ui.colors
    // Seed once per (session, type, id) in this slot.
    LaunchedEffect(sessionRevision, node.type, node.id) {
        when (node.type) {
            "input" -> inputs.values[node.id] = node.value
            "switch" -> inputs.values[node.id] = node.checked
        }
    }
    when (node.type) {
        "spacer" -> Spacer(modifier.height((node.height ?: 8.0).dp))
        "text", "error" -> {
            val style = node.style ?: "body"
            BasicText(
                node.text,
                modifier.fillMaxWidth(),
                style = uiText(
                    when (style) {
                        "title" -> Ui.textHeadline
                        "caption" -> Ui.textCaption
                        else -> Ui.textCallout
                    },
                    bold = style == "title",
                    color = when {
                        node.type == "error" -> colors.danger
                        style == "caption" -> colors.textSecondary
                        else -> colors.textPrimary
                    },
                ).copy(textAlign = if (node.type == "error" || node.center) TextAlign.Center else TextAlign.Start),
            )
        }
        "input" -> {
            val text = inputs.values[node.id] as? String ?: node.value
            val source = remember { MutableInteractionSource() }
            val focused by source.collectIsFocusedAsState()
            val scheme = MiuixTheme.colorScheme
            TextField(
                value = text,
                onValueChange = { inputs.values[node.id] = it },
                modifier = modifier
                    .textInputFocus()
                    .fillMaxWidth()
                    .then(if (!focused) Modifier.border(1.dp, scheme.outline, RoundedCornerShape(16.dp)) else Modifier),
                label = node.placeholder,
                enabled = !busy,
                singleLine = true,
                visualTransformation = if (node.secret) PasswordVisualTransformation() else VisualTransformation.None,
                interactionSource = source,
            )
        }
        "switch" -> {
            val checked = inputs.values[node.id] as? Boolean ?: node.checked
            val rowEnabled = node.enabled != false && !busy
            val activate = {
                if (rowEnabled) {
                    inputs.values[node.id] = !checked
                    onSubmit(node.id)
                }
            }
            Row(
                modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .then(
                        if (rowEnabled) Modifier.clickable(remember { MutableInteractionSource() }, indication = null) { activate() }
                        else Modifier,
                    )
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).alpha(if (rowEnabled) 1f else 0.45f)) {
                    BasicText(node.label, style = uiText(Ui.textHeadline, color = colors.textPrimary))
                    if (node.desc.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        BasicText(node.desc, style = uiText(Ui.textCallout, color = colors.textSecondary))
                    }
                }
                Spacer(Modifier.width(Ui.space4))
                Switch(checked = checked, onCheckedChange = { activate() }, enabled = rowEnabled)
            }
        }
        "button" -> MiuixButton(
            text = node.label,
            onClick = { onSubmit(node.id) },
            modifier = modifier.fillMaxWidth().height(44.dp),
            type = ButtonType.of(node.style),
            enabled = node.enabled == true && !busy,
        )
        "row" -> Row(modifier.fillMaxWidth().height(44.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            node.items.take(3).forEach { item ->
                MiuixButton(
                    text = item.label,
                    onClick = { onSubmit(item.id) },
                    modifier = Modifier.weight(1f).height(44.dp),
                    type = ButtonType.of(item.style),
                    enabled = item.enabled == true && !busy,
                )
            }
        }
        else -> Box(modifier)
    }
}

private fun jsonString(s: String): String {
    val sb = StringBuilder("\"")
    for (c in s) {
        when (c) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            '\b' -> sb.append("\\b")
            '\u000C' -> sb.append("\\f")
            else -> if (c < ' ') sb.append("\\u").append(c.code.toString(16).padStart(4, '0')) else sb.append(c)
        }
    }
    return sb.append('"').toString()
}

/** A small strict JSON reader: objects → Map, arrays → List, numbers → Double. */
private class MiniJson(private val s: String) {
    private var i = 0

    fun parse(): Any? {
        val v = value()
        ws()
        require(i == s.length) { "trailing data" }
        return v
    }

    private fun ws() {
        while (i < s.length && s[i].isWhitespace()) i++
    }

    private fun value(): Any? {
        ws()
        require(i < s.length) { "unexpected end" }
        return when (val c = s[i]) {
            '{' -> obj()
            '[' -> arr()
            '"' -> str()
            't' -> literal("true", true)
            'f' -> literal("false", false)
            'n' -> literal("null", null)
            else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("bad value")
        }
    }

    private fun literal(word: String, v: Any?): Any? {
        require(s.startsWith(word, i)) { "bad literal" }
        i += word.length
        return v
    }

    private fun obj(): Map<String, Any?> {
        i++
        val m = LinkedHashMap<String, Any?>()
        ws()
        if (s[i] == '}') { i++; return m }
        while (true) {
            ws()
            val k = str()
            ws()
            require(s[i] == ':') { "expected :" }
            i++
            m[k] = value()
            ws()
            when (s[i]) {
                ',' -> i++
                '}' -> { i++; return m }
                else -> throw IllegalArgumentException("expected , or }")
            }
        }
    }

    private fun arr(): List<Any?> {
        i++
        val l = ArrayList<Any?>()
        ws()
        if (s[i] == ']') { i++; return l }
        while (true) {
            l += value()
            ws()
            when (s[i]) {
                ',' -> i++
                ']' -> { i++; return l }
                else -> throw IllegalArgumentException("expected , or ]")
            }
        }
    }

    private fun str(): String {
        require(s[i] == '"') { "expected string" }
        i++
        val sb = StringBuilder()
        while (true) {
            val c = s[i++]
            when (c) {
                '"' -> return sb.toString()
                '\\' -> {
                    when (val e = s[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            sb.append(s.substring(i, i + 4).toInt(16).toChar())
                            i += 4
                        }
                        else -> throw IllegalArgumentException("bad escape $e")
                    }
                }
                else -> sb.append(c)
            }
        }
    }

    private fun num(): Double {
        val start = i
        if (s[i] == '-') i++
        while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
        return s.substring(start, i).toDouble()
    }
}
