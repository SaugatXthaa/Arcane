package com.arcane.player

/**
 * Minimal JSON builders for the :ytplayer bridge — shared by the Android
 * and iOS WebView engines (no serialization dependency on the iOS side).
 * Only ever feeds the web player's bridge, so the shapes here mirror
 * app/embed/bridge.ts exactly.
 */
object PlayerJson {

    fun escape(s: String): String {
        val sb = StringBuilder(s.length + 8)
        for (ch in s) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\u000c")
                else ->
                    if (ch < ' ') sb.append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    else sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun str(s: String): String = "\"" + escape(s) + "\""

    fun num(v: Long): String = v.toString()

    fun num(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    fun bool(v: Boolean): String = if (v) "true" else "false"

    /** PlayerSource → the setSource command payload. */
    fun sourceCommand(source: PlayerSource): String {
        val sb = StringBuilder(512)
        sb.append("{\"type\":\"setSource\",\"source\":{")
        sb.append("\"url\":").append(str(source.url))
        sb.append(",\"type\":").append(str(source.type.ifEmpty { "hls" }))
        // headers
        val headerList = ArrayList<Pair<String, String>>()
        source.headers.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) headerList.add(k to v)
        }
        headerList.add("User-Agent" to TRANSPORT_UA)
        val origin = originOf(source.url)
        val hasReferer = headerList.any { it.first.equals("Referer", true) }
        if (!hasReferer && origin.isNotEmpty()) headerList.add("Referer" to "$origin/")
        sb.append(",\"headers\":{")
        headerList.forEachIndexed { i, (k, v) ->
            if (i > 0) sb.append(",")
            sb.append(str(k)).append(":").append(str(v))
        }
        sb.append("}")
        // subtitles
        sb.append(",\"subtitles\":[")
        source.subtitles.forEachIndexed { i, sub ->
            if (i > 0) sb.append(",")
            sb.append("{\"label\":").append(str(sub.label))
            sb.append(",\"url\":").append(str(sub.url))
            if (!sub.lang.isNullOrEmpty()) sb.append(",\"lang\":").append(str(sub.lang))
            sb.append("}")
        }
        sb.append("]")
        sb.append(",\"autoplay\":").append(bool(source.autoplay))
        sb.append(",\"startPositionMs\":").append(num(source.startPositionMs.coerceAtLeast(0)))
        sb.append(",\"title\":").append(str(source.title))
        sb.append(",\"episodeLabel\":").append(str(source.episodeLabel))
        source.introWindow?.let { (a, b) ->
            sb.append(",\"introWindow\":[").append(num(a / 1000.0)).append(",").append(num(b / 1000.0)).append("]")
        }
        source.outroWindow?.let { (a, b) ->
            if (b > a && a > 0) {
                sb.append(",\"outroWindow\":[").append(num(a / 1000.0)).append(",").append(num(b / 1000.0)).append("]")
            }
        }
        sb.append(",\"hasNext\":").append(bool(source.hasNext))
        sb.append(",\"hasPrev\":").append(bool(source.hasPrev))
        sb.append(",\"serverLabel\":").append(str(source.serverLabel))
        sb.append(",\"audioLang\":").append(str(source.audioLang))
        sb.append("}}")
        return sb.toString()
    }

    fun cmd1(type: String, key: String, value: String): String =
        "{\"type\":${str(type)},\"$key\":${str(value)}}"

    fun cmdBool(type: String, key: String, value: Boolean): String =
        "{\"type\":${str(type)},\"$key\":${bool(value)}}"

    fun cmdNum(type: String, key: String, value: Long): String =
        "{\"type\":${str(type)},\"$key\":${num(value)}}"

    fun cmdNum(type: String, key: String, value: Double): String =
        "{\"type\":${str(type)},\"$key\":${num(value)}}"

    fun cmdRaw(type: String): String = "{\"type\":${str(type)}}"

    /** Quoted JS string literal for evaluateJavaScript/loadUrl hand-off. */
    fun jsStringArg(json: String): String = str(json)

    const val TRANSPORT_UA: String =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/140 Mobile Safari/537.36"

    private fun originOf(url: String): String {
        val m = Regex("^(https?://[^/]+)").find(url) ?: return ""
        return m.groupValues[1]
    }
}
