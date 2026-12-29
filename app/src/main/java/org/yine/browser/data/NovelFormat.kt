package org.yine.browser.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Only same-origin chapter links survive the boundary from page content to the reader. */
data class Chapter(
    val article: Article, val bookTitle: String, val previous: String? = null, val next: String? = null,
    val indexUrl: String? = null, val contents: List<Link> = emptyList(), val number: Int = 0,
    val directory: Boolean = false
) {
    val local get() = article.link.url.isEmpty()

    fun encode(): String {
        require(!local && !directory)
        val list = JSONArray()
        contents.forEach { list.put(JSONArray().put(it.title).put(it.url)) }
        return JSONObject(article.encode()).put("chapters",JSONObject().put("name",bookTitle)
            .put("prev",previous).put("next",next).put("index",indexUrl).put("list",list)).toString()
    }

    companion object {
        fun parse(raw: String?, source: Link): Chapter? = runCatching {
            if (raw == null || raw.length !in 2..Article.MAX_INPUT) return null
            val json = JSONObject(raw)
            val meta = json.optJSONObject("chapters") ?: return null
            val page = Address.external(source.url)?.substringBefore('#') ?: return null
            fun link(value: String, self: Boolean = false): String? {
                if (value.length !in 1..1024) return null
                val url = Address.external(value)?.substringBefore('#') ?: return null
                return url.takeIf { (self || url != page) && Address.sameOrigin(page,url) }
            }
            val list = meta.optJSONArray("list") ?: JSONArray()
            val chapters = (0 until minOf(3000,list.length())).mapNotNull { i ->
                val entry = list.optJSONArray(i) ?: return@mapNotNull null
                val url = link(entry.optString(1),true) ?: return@mapNotNull null
                val text = entry.optString(0).take(100)
                if (text.isBlank()) null else Link(Address.safeTitle(text,url),url)
            }.distinctBy(Link::url)
            val directory = chapters.isNotEmpty() && (meta.optBoolean("directory") ||
                json.getJSONArray("paragraphs").length() == 0)
            if (directory) json.put("paragraphs",JSONArray().put("章节目录"))
            json.remove("chapters")
            val body = Article.parse(json.toString(),source) ?: return null
            val position = chapters.indexOfFirst { it.url == page }
            val name = meta.optString("name").ifBlank { body.link.title }
            Chapter(body,Address.safeTitle(name,page).take(90),link(meta.optString("prev")) ?:
                chapters.getOrNull(position-1)?.url, link(meta.optString("next")) ?:
                if (position != -1) chapters.getOrNull(position+1)?.url else null,
                link(meta.optString("index")),chapters,position.coerceAtLeast(0),directory)
        }.getOrNull()
    }
}

/** The archive is generated internally. Never extract file names or paths supplied by the user. */
object NovelText {
    const val MAX_BYTES = 16 * 1024 * 1024
    private const val MAX_CHAPTERS = 8000
    private val heading = Regex("""^(?:正文\s*)?(?:第\s*[零〇一二三四五六七八九十百千万亿两壹贰叁肆伍陆柒捌玖拾佰仟０-９0-9]{1,16}\s*[章節节卷回话話篇部集]|chapter\s+[0-9ivxlcdm]+(?:\b|[.、:：])|序章|序言|楔子|引子|前言|尾声|后记|终章|番外|prologue\b|epilogue\b)""",RegexOption.IGNORE_CASE)
    private val controls = Regex("[\\p{Cc}\\p{Cf}]+")
    fun title(name: String): String = name.substringBeforeLast('.',name).replace(controls," ")
        .trim().take(90).ifEmpty { "本地小说" }

    fun archive(input: InputStream, target: File): List<String> {
        val raw = File(target.parentFile,target.name+".part")
        try {
            raw.outputStream().buffered().use { out ->
                val array = ByteArray(16384)
                var total = 0
                while (true) {
                    val count = input.read(array)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_BYTES) { "请选择不超过 16 MB 的 TXT 文件" }
                    out.write(array,0,count)
                }
                require(total > 0) { "文件为空" }
            }
            val bom = raw.inputStream().use { it.read()*256 + it.read() }
            return when (bom) {
                0xFEFF,0xFFFE -> split(raw,target,Charsets.UTF_16)
                else -> try { split(raw,target,Charsets.UTF_8) }
                catch (_: CharacterCodingException) { split(raw,target,Charset.forName("GB18030")) }
            }
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally { raw.delete() }
    }

    private fun split(raw: File, target: File, charset: Charset): List<String> {
        val titles = mutableListOf<String>()
        var label = "正文"
        val paragraphs = mutableListOf<String>()
        var size = 0
        var part = 1
        ZipOutputStream(target.outputStream().buffered()).use { archive ->
            fun entry(name: String, text: String) {
                archive.putNextEntry(ZipEntry(name))
                archive.write(text.toByteArray())
                archive.closeEntry()
            }
            fun flush() {
                if (paragraphs.isEmpty()) return
                require(titles.size < MAX_CHAPTERS) { "章节数量超过 8000 章" }
                entry(titles.size.toString(),paragraphs.joinToString("\n"))
                titles.add(if (part == 1) label else "$label · $part")
                paragraphs.clear()
                part++
                size = 0
            }
            fun line(value: String, complete: Boolean) {
                require('\u0000' !in value) { "请选择纯文本小说" }
                val clean = value.replace(controls," ").trim()
                if (clean.isEmpty()) return
                if (complete && clean.length <= 90 && heading.containsMatchIn(clean)) {
                    flush()
                    if (label != "正文" && part == 1) paragraphs.add(label)
                    label = clean
                    part = 1
                } else {
                    if (paragraphs.size >= 1100 || size + clean.length > 50000) flush()
                    paragraphs.add(clean)
                    size += clean.length
                }
            }
            // Stream even a book with no line breaks in bounded pieces.
            InputStreamReader(raw.inputStream(),charset.newDecoder()).buffered().use { reader ->
                val buffer = CharArray(8192)
                val line = StringBuilder()
                var fragment = false
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    for (i in 0 until n) {
                        val c = buffer[i]
                        if (c == '\n' || c == '\r' || c == '\u2028' || c == '\u2029') {
                            if (line.isNotEmpty()) line(line.toString(),!fragment)
                            line.setLength(0)
                            fragment = false
                        } else {
                            line.append(c)
                            if (line.length >= 1800 && !c.isHighSurrogate()) {
                                line(line.toString(),false)
                                line.setLength(0)
                                fragment = true
                            }
                        }
                    }
                }
                if (line.isNotEmpty()) line(line.toString(),!fragment)
            }
            if (label != "正文" && paragraphs.isEmpty() && part == 1) paragraphs.add(label)
            flush()
            require(titles.isNotEmpty()) { "未识别到可阅读的正文" }
            entry("titles",JSONArray(titles).toString())
        }
        return titles
    }

    fun chapter(file: File, bookTitle: String, number: Int, existing: List<Link>? = null): Chapter =
        ZipFile(file).use { archive ->
            fun entry(name: String, limit: Int): String {
                val item = requireNotNull(archive.getEntry(name))
                require(item.size in 1..limit.toLong())
                return archive.getInputStream(item).bufferedReader().use { it.readText() }
            }
            val contents = existing ?: run {
                val titles = JSONArray(entry("titles",4_000_000))
                require(titles.length() in 1..MAX_CHAPTERS)
                (0 until titles.length()).map { Link(titles.getString(it),"") }
            }
            val at = number.coerceIn(0,contents.lastIndex)
            val article = Article(contents[at],entry(at.toString(),220000).lines())
            Chapter(article,bookTitle,contents=contents,number=at)
        }
}
