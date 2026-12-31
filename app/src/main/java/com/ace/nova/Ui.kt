package com.ace.nova

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

fun colorSchemeFor(t: NovaTheme) = darkColorScheme(
    primary = Color(t.accent), onPrimary = Color(t.bg), background = Color(t.bg), onBackground = Color(t.text),
    surface = Color(t.surface), onSurface = Color(t.text), surfaceVariant = Color(t.panel), secondary = Color(t.accent2), outline = Color(t.accent).copy(alpha = 0.5f)
)

data class SourceLink(val title: String, val url: String)

class ChatMsg(val role: String, val content: String, val model: String = "", val sources: List<SourceLink> = emptyList(), val images: List<String> = emptyList(), val note: String = "", val links: List<Pair<String, String>> = emptyList())

fun parseSegments(s: String): List<Pair<String?, String>> {
    val out = ArrayList<Pair<String?, String>>()
    var idx = 0
    val re = Regex("```([^\\n`]*)\\n([\\s\\S]*?)```")
    for (m in re.findAll(s)) {
        if (m.range.first > idx) out.add(Pair(null, s.substring(idx, m.range.first)))
        out.add(Pair(m.groupValues[1].trim(), m.groupValues[2]))
        idx = m.range.last + 1
    }
    if (idx < s.length) out.add(Pair(null, s.substring(idx)))
    return out
}

private val codeKeywords = setOf("fun", "val", "var", "if", "else", "for", "while", "return", "class", "object", "import", "package", "def", "from", "as", "with", "and", "or", "not", "in", "None", "True", "False", "true", "false", "null", "let", "const", "function", "async", "await", "throw", "try", "catch", "finally", "public", "private", "static", "void", "int", "string", "bool", "new", "this", "self", "override", "when", "data", "interface", "enum", "using", "namespace")

fun highlightCode(code: String, t: NovaTheme): AnnotatedString {
    val base = Color(t.text)
    val re = Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|//[^\\n]*|#[^\\n]*|/\\*[\\s\\S]*?\\*/|[0-9]+(?:\\.[0-9]+)?|\\b[A-Za-z_][A-Za-z0-9_]*\\b")
    return buildAnnotatedString {
        var last = 0
        for (m in re.findAll(code)) {
            if (m.range.first > last) append(code.substring(last, m.range.first))
            val tok = m.value
            val c = when {
                tok.startsWith("//") || tok.startsWith("#") || tok.startsWith("/*") -> Color(0xFF7F8C9A)
                tok.startsWith("\"") || tok.startsWith("'") -> Color(0xFF9AE88A)
                tok[0].isDigit() -> Color(0xFFFFB86B)
                codeKeywords.contains(tok) -> Color(t.accent2)
                else -> base
            }
            withStyle(SpanStyle(color = c)) { append(tok) }
            last = m.range.last + 1
        }
        if (last < code.length) append(code.substring(last))
    }
}

@Composable
fun CodeBlockView(lang: String, code: String, t: NovaTheme) {
    val ctx = LocalContext.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Color(t.surface), RoundedCornerShape(10.dp))) {
        Row(modifier = Modifier.fillMaxWidth().padding(start = 10.dp, end = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(lang.ifBlank { "code" }, color = Color(t.accent), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            TextButton(onClick = {
                try {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("code", code))
                    Toast.makeText(ctx, "copied", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) { }
            }) { Text("copy", color = Color(t.accent2), fontSize = 12.sp) }
        }
        Text(text = highlightCode(code.trimEnd(), t), color = Color(t.text), fontFamily = FontFamily.Monospace, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 10.dp))
    }
}

@Composable
fun NetImage(url: String, t: NovaTheme) {
    var bmp by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bmp = withContext(Dispatchers.IO) {
            try { URL(url).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() } } catch (e: Exception) { null }
        }
    }
    val b = bmp
    if (b != null) Image(bitmap = b, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 340.dp).padding(vertical = 4.dp))
    else Text("image: " + url, color = Color(t.accent2), fontSize = 11.sp)
}

@Composable
fun MessageBubble(msg: ChatMsg, t: NovaTheme, onOpenUrl: (String) -> Unit) {
    val isUser = msg.role == "user"
    val ctx = LocalContext.current
    if (isUser) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.End) {
            Surface(color = Color(t.accent).copy(alpha = 0.22f), shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomEnd = 4.dp, bottomStart = 18.dp)) {
                Text(msg.content, color = Color(t.text), fontSize = 15.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
            }
        }
        return
    }
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.Top) {
        Surface(color = Color(t.accent), shape = RoundedCornerShape(50), modifier = Modifier.padding(top = 2.dp).size(26.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Text(if (IS_NOVEX) "X" else "N", color = Color(t.bg), fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
        }
        Column(modifier = Modifier.weight(1f).padding(start = 8.dp)) {
            Column(modifier = Modifier.fillMaxWidth()) {
                for (seg in parseSegments(msg.content)) {
                    val lang = seg.first
                    if (lang == null) {
                        if (seg.second.isNotBlank()) Text(seg.second.trim(), color = Color(t.text), fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(vertical = 2.dp))
                    } else CodeBlockView(lang, seg.second, t)
                }
                if (msg.note.isNotBlank()) Text(msg.note, color = Color(t.accent2), fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                for (img in msg.images) NetImage(img, t)
                if (msg.sources.isNotEmpty()) {
                    Text("sources", color = Color(t.accent2), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    for (s in msg.sources) Text("[" + s.title.take(80) + "]", color = Color(t.accent), fontSize = 12.sp, modifier = Modifier.clickable { onOpenUrl(s.url) })
                }
                if (msg.links.isNotEmpty()) {
                    Text("files", color = Color(t.accent2), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                    for (l in msg.links) Text(l.first, color = Color(t.accent), fontSize = 12.sp, modifier = Modifier.padding(vertical = 2.dp).clickable { onOpenUrl(l.second) })
                }
                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(msg.model, color = Color(t.accent2).copy(alpha = 0.65f), fontSize = 10.sp)
                    Text("copy", color = Color(t.accent), fontSize = 11.sp, modifier = Modifier.clickable {
                        try {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("reply", msg.content))
                            Toast.makeText(ctx, "copied", Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) { }
                    })
                }
            }
        }
    }
}
