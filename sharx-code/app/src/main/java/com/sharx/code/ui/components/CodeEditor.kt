package com.sharx.code.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sharx.code.ui.theme.EditorBg
import com.sharx.code.ui.theme.MonoStyle
import com.sharx.code.ui.theme.Navy400
import com.sharx.code.ui.theme.Navy700
import com.sharx.code.ui.theme.Navy800
import com.sharx.code.ui.theme.YellowLight

/** Editor kode dengan nomor baris, pewarnaan sintaks, dan baris simbol untuk mengetik di ponsel. */
@Composable
fun CodeEditor(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    languageId: String,
    modifier: Modifier = Modifier,
    readOnly: Boolean = false,
    showSymbols: Boolean = !readOnly,
) {
    val syntax = remember(languageId) { Syntax.forLanguage(languageId) }
    val transformation = remember(syntax) { HighlightTransformation(syntax) }
    val lineCount = value.text.count { it == '\n' } + 1

    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(EditorBg),
    ) {
        Row(Modifier.padding(top = 12.dp, bottom = 12.dp)) {
            // Satu Text multi-baris dengan gaya yang sama persis dengan editor,
            // agar tinggi setiap baris nomor selalu sejajar dengan baris kode.
            Text(
                text = (1..lineCount).joinToString("\n"),
                style = MonoStyle.copy(color = Navy400),
                textAlign = TextAlign.End,
                softWrap = false,
                modifier = Modifier.padding(start = 8.dp, end = 8.dp).widthIn(min = 22.dp),
            )
            Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    readOnly = readOnly,
                    textStyle = MonoStyle,
                    cursorBrush = SolidColor(YellowLight),
                    visualTransformation = transformation,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                    ),
                    modifier = Modifier.padding(end = 24.dp).widthIn(min = 240.dp),
                )
            }
        }
        if (showSymbols) {
            SymbolBar(onInsert = { symbol -> onValueChange(value.insert(symbol)) })
        }
    }
}

private val SYMBOLS = listOf("⇥", "{", "}", "(", ")", "[", "]", ";", ":", "\"", "'", "<", ">", "=", "+", "-", "*", "/", "_", "$", "#", ".", ",", "!", "&", "|")

@Composable
private fun SymbolBar(onInsert: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Navy800)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SYMBOLS.forEach { symbol ->
            Text(
                text = symbol,
                style = MonoStyle.copy(color = YellowLight, fontSize = 15.sp),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Navy700)
                    .clickable { onInsert(if (symbol == "⇥") "    " else symbol) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

private fun TextFieldValue.insert(text: String): TextFieldValue {
    val start = selection.min
    val end = selection.max
    val next = this.text.substring(0, start) + text + this.text.substring(end)
    return copy(text = next, selection = TextRange(start + text.length))
}
