package com.sharx.code.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.sharx.code.ui.theme.BlueLight
import com.sharx.code.ui.theme.Navy400
import com.sharx.code.ui.theme.RedLight
import com.sharx.code.ui.theme.YellowLight
import com.sharx.code.ui.theme.YellowSoft

/** Aturan pewarnaan sintaks per bahasa. */
data class LangSyntax(
    val keywords: Set<String>,
    val lineComments: List<String> = listOf("//"),
    val blockComments: List<Pair<String, String>> = listOf("/*" to "*/"),
    val quotes: Set<Char> = setOf('"', '\''),
    val tripleQuotes: Boolean = false,
    val markup: Boolean = false,
    val css: Boolean = false,
    val caseInsensitive: Boolean = false,
    val sigils: Set<Char> = emptySet(),
    val extraWordStart: Set<Char> = emptySet(),
)

private object Palette {
    val keyword = SpanStyle(color = YellowLight, fontWeight = FontWeight.SemiBold)
    val string = SpanStyle(color = Color(0xFFFFC9A8))
    val number = SpanStyle(color = RedLight)
    val comment = SpanStyle(color = Navy400, fontStyle = FontStyle.Italic)
    val type = SpanStyle(color = BlueLight)
    val function = SpanStyle(color = YellowSoft)
    val variable = SpanStyle(color = BlueLight)
    val tag = SpanStyle(color = YellowLight, fontWeight = FontWeight.SemiBold)
    val attr = SpanStyle(color = BlueLight)
}

object Syntax {
    private fun kw(s: String) = s.trim().split(Regex("\\s+")).toSet()

    private val cLike = kw(
        "if else for while do switch case default break continue return goto sizeof typedef struct union enum " +
            "const static extern void int char float double long short unsigned signed bool true false NULL",
    )

    fun forLanguage(id: String): LangSyntax = when (id) {
        "html" -> LangSyntax(emptySet(), emptyList(), listOf("<!--" to "-->"), emptySet(), markup = true)
        "css" -> LangSyntax(kw("!important @media @keyframes @import from to"), emptyList(), css = true)
        "javascript", "typescript" -> LangSyntax(
            kw(
                "const let var function return if else for while do switch case default break continue new class " +
                    "extends super this import export from as async await try catch finally throw typeof instanceof " +
                    "of in null undefined true false yield static get set delete void interface type enum implements " +
                    "public private protected readonly number string boolean any unknown never keyof",
            ),
            quotes = setOf('"', '\'', '`'),
        )
        "python" -> LangSyntax(
            kw(
                "def return if elif else for while break continue pass class import from as try except finally raise " +
                    "with lambda yield and or not in is None True False global nonlocal async await assert del match case print self",
            ),
            listOf("#"), emptyList(), tripleQuotes = true,
        )
        "java", "csharp", "kotlin", "scala", "dart", "swift" -> LangSyntax(
            kw(
                "public private protected internal static final void class interface enum extends implements new return " +
                    "if else for while do switch case default break continue try catch finally throw throws this super " +
                    "import package using namespace var val fun let func def object trait sealed data override abstract " +
                    "open when is in as null nil true false int double float long boolean bool char string String " +
                    "record struct async await yield get set init guard where mutating inout extension protocol lazy " +
                    "final const late required dynamic Future match with lateinit companion suspend typealias out " +
                    "foreach readonly ref params decimal Int Double Bool Unit List Map Set Array",
            ),
            tripleQuotes = id in setOf("kotlin", "scala", "dart", "swift"),
            extraWordStart = setOf('@'),
        )
        "go" -> LangSyntax(
            kw(
                "package import func return if else for range switch case default break continue go defer chan select " +
                    "struct interface map type var const nil true false make new len cap append string int float64 bool error byte rune any",
            ),
            quotes = setOf('"', '\'', '`'),
        )
        "rust" -> LangSyntax(
            kw(
                "fn let mut const static if else match loop while for in return break continue struct enum impl trait " +
                    "pub use mod crate self Self super where as ref move true false Some None Ok Err Box Vec String i32 i64 " +
                    "u8 u32 u64 usize f32 f64 bool char str Option Result dyn async await unsafe",
            ),
        )
        "c", "cpp" -> LangSyntax(
            cLike + kw(
                "#include #define #ifdef #ifndef #endif #pragma class public private protected virtual override " +
                    "namespace using template typename new delete this auto std string vector map nullptr try catch throw " +
                    "constexpr inline operator friend cout cin endl",
            ),
            extraWordStart = setOf('#'),
        )
        "php" -> LangSyntax(
            kw(
                "<?php echo print function return if else elseif for foreach while do switch case default break continue " +
                    "class new public private protected static extends implements interface try catch finally throw " +
                    "true false null array as fn match readonly enum namespace use const",
            ),
            listOf("//", "#"), sigils = setOf('$'),
        )
        "ruby" -> LangSyntax(
            kw(
                "def end if elsif else unless while until for in do return class module self nil true false yield " +
                    "begin rescue ensure raise puts print require attr_accessor attr_reader new then case when lambda proc each map",
            ),
            listOf("#"), emptyList(), sigils = setOf('@'),
        )
        "sql" -> LangSyntax(
            kw(
                "SELECT FROM WHERE AND OR NOT INSERT INTO VALUES UPDATE SET DELETE CREATE TABLE DROP ALTER ADD PRIMARY KEY " +
                    "FOREIGN REFERENCES JOIN LEFT RIGHT INNER OUTER ON GROUP BY ORDER ASC DESC HAVING LIMIT OFFSET AS " +
                    "DISTINCT COUNT SUM AVG MIN MAX INTEGER TEXT REAL NULL IN BETWEEN LIKE IS CASE WHEN THEN ELSE END " +
                    "VIEW INDEX UNIQUE DEFAULT WITH UNION ALL EXISTS BEGIN COMMIT ROLLBACK TRANSACTION",
            ),
            listOf("--"), caseInsensitive = true,
        )
        "bash" -> LangSyntax(
            kw(
                "if then else elif fi for while do done case esac in function return echo printf local read exit " +
                    "export source declare let shift test true false",
            ),
            listOf("#"), emptyList(), sigils = setOf('$'),
        )
        "lua" -> LangSyntax(
            kw("local function end if then elseif else for while do repeat until return break in and or not nil true false print"),
            listOf("--"), listOf("--[[" to "]]"),
        )
        "perl" -> LangSyntax(
            kw("my our sub return if elsif else unless while for foreach last next use strict warnings print say die eval local package"),
            listOf("#"), emptyList(), sigils = setOf('$', '@', '%'),
        )
        "r" -> LangSyntax(
            kw("function return if else for while repeat break next TRUE FALSE NULL NA in library print cat paste c list"),
            listOf("#"), emptyList(),
        )
        "elixir" -> LangSyntax(
            kw("def defp defmodule do end fn if else unless case cond when with for in true false nil import alias use receive send spawn IO Enum"),
            listOf("#"), emptyList(), tripleQuotes = true,
        )
        else -> LangSyntax(cLike, listOf("//", "#"))
    }

    fun highlight(code: String, syntax: LangSyntax): AnnotatedString {
        val builder = AnnotatedString.Builder(code)
        val n = code.length
        var i = 0
        var cssDepth = 0
        fun style(s: SpanStyle, from: Int, to: Int) {
            if (to > from) builder.addStyle(s, from, to.coerceAtMost(n))
        }
        fun isWordStart(c: Char) = c.isLetter() || c == '_' || c in syntax.extraWordStart
        fun isWord(c: Char) = c.isLetterOrDigit() || c == '_' || (syntax.css && c == '-')

        outer@ while (i < n) {
            for ((open, close) in syntax.blockComments) {
                if (code.startsWith(open, i)) {
                    val end = code.indexOf(close, i + open.length).let { if (it < 0) n else it + close.length }
                    style(Palette.comment, i, end); i = end; continue@outer
                }
            }
            for (prefix in syntax.lineComments) {
                if (code.startsWith(prefix, i)) {
                    val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                    style(Palette.comment, i, end); i = end; continue@outer
                }
            }
            val c = code[i]
            if (syntax.markup && c == '<') {
                i = highlightTag(code, i, builder); continue
            }
            if (c in syntax.quotes) {
                val triple = syntax.tripleQuotes && code.startsWith("$c$c$c", i)
                val end = if (triple) {
                    code.indexOf("$c$c$c", i + 3).let { if (it < 0) n else it + 3 }
                } else {
                    var j = i + 1
                    while (j < n && code[j] != c && (code[j] != '\n' || c == '`')) {
                        if (code[j] == '\\') j++
                        j++
                    }
                    (j + 1).coerceAtMost(n)
                }
                style(Palette.string, i, end); i = end; continue
            }
            if (syntax.css) {
                when (c) {
                    '{' -> cssDepth++
                    '}' -> cssDepth = (cssDepth - 1).coerceAtLeast(0)
                }
                if (cssDepth == 0 && (c == '.' || c == '#') && i + 1 < n && isWordStart(code[i + 1])) {
                    var j = i + 1
                    while (j < n && isWord(code[j])) j++
                    style(Palette.type, i, j); i = j; continue
                }
                if (cssDepth > 0 && c == '#') {
                    var j = i + 1
                    while (j < n && code[j].isLetterOrDigit()) j++
                    style(Palette.number, i, j); i = j; continue
                }
            }
            if (c in syntax.sigils && i + 1 < n && (isWordStart(code[i + 1]) || code[i + 1] == '{')) {
                var j = i + 1
                while (j < n && (isWord(code[j]) || code[j] == '{' || code[j] == '}')) j++
                style(Palette.variable, i, j); i = j; continue
            }
            if (c.isDigit()) {
                var j = i
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_' || code[j] == '%')) j++
                style(Palette.number, i, j); i = j; continue
            }
            if (isWordStart(c) || (c == '<' && code.startsWith("<?php", i))) {
                var j = i + 1
                if (c == '<') j = i + 5
                while (j < n && (isWord(code[j]) || (syntax.css && code[j] == '-'))) j++
                val word = code.substring(i, j)
                var k = j
                while (k < n && code[k] == ' ') k++
                val next = if (k < n) code[k] else ' '
                val isKeyword = if (syntax.caseInsensitive) word.uppercase() in syntax.keywords else word in syntax.keywords
                when {
                    syntax.css && cssDepth > 0 && next == ':' -> style(Palette.attr, i, j)
                    syntax.css && cssDepth == 0 -> style(Palette.tag, i, j)
                    isKeyword -> style(Palette.keyword, i, j)
                    c == '@' -> style(Palette.keyword, i, j)
                    next == '(' -> style(Palette.function, i, j)
                    word.first().isUpperCase() && word.length > 1 -> style(Palette.type, i, j)
                }
                i = j; continue
            }
            i++
        }
        return builder.toAnnotatedString()
    }

    /** Pewarnaan tag HTML: <nama atribut="nilai">. Mengembalikan indeks setelah tag. */
    private fun highlightTag(code: String, start: Int, builder: AnnotatedString.Builder): Int {
        val n = code.length
        var i = start + 1
        if (i < n && (code[i] == '/' || code[i] == '!')) i++
        val nameStart = i
        while (i < n && (code[i].isLetterOrDigit() || code[i] == '-')) i++
        if (i == nameStart) return start + 1
        builder.addStyle(Palette.tag, start, i)
        while (i < n && code[i] != '>') {
            val c = code[i]
            when {
                c == '"' || c == '\'' -> {
                    val end = code.indexOf(c, i + 1).let { if (it < 0) n else it + 1 }
                    builder.addStyle(Palette.string, i, end); i = end
                }
                c.isLetter() -> {
                    val s = i
                    while (i < n && (code[i].isLetterOrDigit() || code[i] == '-' || code[i] == ':')) i++
                    builder.addStyle(Palette.attr, s, i)
                }
                else -> i++
            }
        }
        if (i < n) {
            builder.addStyle(Palette.tag, i, i + 1); i++
        }
        return i
    }
}

/** VisualTransformation untuk editor: teks sama, hanya diberi warna. */
class HighlightTransformation(private val syntax: LangSyntax) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(Syntax.highlight(text.text, syntax), OffsetMapping.Identity)
}
