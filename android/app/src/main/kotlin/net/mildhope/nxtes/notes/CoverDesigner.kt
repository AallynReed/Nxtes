package net.mildhope.nxtes.notes

import android.content.Context
import net.mildhope.nxtes.page.decodeImage
import androidx.compose.material3.OutlinedButton
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.compose.rememberLauncherForActivityResult
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import net.mildhope.nxtes.R
import net.mildhope.nxtes.nxtes
import java.io.File
import java.util.UUID

enum class CoverLayout(val label: Int) { LABEL(R.string.cover_layout_label), BAND(R.string.cover_layout_band), PLAIN(R.string.cover_layout_plain) }

/** A cover made of a background, a title and a subtitle. [font] is a system family or an added font's file path. */
data class CoverDesign(
    val title: String,
    val subtitle: String,
    val top: Int,
    val bottom: Int,
    val layout: CoverLayout,
    val font: String,
)

private const val WIDTH = 1131
private const val HEIGHT = 1600

/** Draws [design] at [width] pixels wide, in the covers' A-series shape, over [image] when given. */
fun renderCover(design: CoverDesign, width: Int = WIDTH, image: Bitmap? = null): Bitmap {
    val height = (width / Covers.RATIO).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val w = width.toFloat()
    val h = height.toFloat()
    if (image != null) {
        val scale = maxOf(w / image.width, h / image.height)
        val sw = w / scale
        val sh = h / scale
        val src = android.graphics.Rect(((image.width - sw) / 2).toInt(), ((image.height - sh) / 2).toInt(), ((image.width + sw) / 2).toInt(), ((image.height + sh) / 2).toInt())
        canvas.drawBitmap(image, src, RectF(0f, 0f, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
    } else {
        canvas.drawRect(0f, 0f, w, h, Paint().apply { shader = LinearGradient(0f, 0f, 0f, h, design.top, design.bottom, Shader.TileMode.CLAMP) })
    }

    val face = if (design.font.startsWith("/")) runCatching { Typeface.createFromFile(design.font) }.getOrDefault(Typeface.SERIF) else Typeface.create(design.font, Typeface.NORMAL)
    val background = if (image != null) 0xFF8A7A6A.toInt() else blend(design.top, design.bottom)
    val boxed = design.layout != CoverLayout.PLAIN || image != null
    val panel = if (boxed) lighten(background) else background
    val ink = if (luminance(panel) > 0.55f) 0xFF3B2E25.toInt() else 0xFFFFFFFF.toInt()

    // The spine shading covers the left edge, so centre on the rest.
    val spine = w * 0.09f
    val centerX = spine + (w - spine) / 2
    val maxText = ((w - spine) * 0.72f).toInt()
    val title = layout(design.title, face, w * 0.12f, ink, maxText)
    val subtitle = design.subtitle.takeIf { it.isNotBlank() }?.let { layout(it, face, w * 0.06f, (ink and 0x00FFFFFF) or 0xC0000000.toInt(), maxText) }
    val textWidth = maxOf(lineWidth(title), subtitle?.let(::lineWidth) ?: 0f)
    val gap = w * 0.03f
    val textHeight = title.height + (subtitle?.let { it.height + gap } ?: 0f).toInt()
    val pad = w * 0.06f
    val top = h * 0.4f - textHeight / 2f
    val layout = if (image != null && design.layout == CoverLayout.PLAIN) CoverLayout.LABEL else design.layout

    when (layout) {
        CoverLayout.LABEL -> {
            val half = textWidth / 2 + pad
            val rect = RectF(centerX - half, top - pad, centerX + half, top + textHeight + pad)
            canvas.drawRoundRect(rect, w * 0.03f, w * 0.03f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = panel })
            canvas.drawRoundRect(
                RectF(rect.left + w * 0.015f, rect.top + w * 0.015f, rect.right - w * 0.015f, rect.bottom - w * 0.015f),
                w * 0.022f, w * 0.022f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = w * 0.004f; color = (ink and 0x00FFFFFF) or 0x60000000 },
            )
        }
        CoverLayout.BAND -> canvas.drawRect(0f, top - pad, w, top + textHeight + pad, Paint().apply { color = panel })
        CoverLayout.PLAIN -> Unit
    }
    canvas.save()
    canvas.translate(centerX - maxText / 2f, top)
    title.draw(canvas)
    subtitle?.let {
        canvas.translate(0f, title.height + gap)
        it.draw(canvas)
    }
    canvas.restore()
    return bitmap
}

private fun lineWidth(layout: StaticLayout) = (0 until layout.lineCount).maxOfOrNull { layout.getLineWidth(it) } ?: 0f

private fun layout(text: String, face: Typeface, size: Float, color: Int, width: Int): StaticLayout {
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        typeface = face
        this.color = color
    }
    return StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(1))
        .setAlignment(Layout.Alignment.ALIGN_CENTER)
        .setIncludePad(false)
        .build()
}

private fun blend(a: Int, b: Int) = android.graphics.Color.rgb(
    (android.graphics.Color.red(a) + android.graphics.Color.red(b)) / 2,
    (android.graphics.Color.green(a) + android.graphics.Color.green(b)) / 2,
    (android.graphics.Color.blue(a) + android.graphics.Color.blue(b)) / 2,
)

/** A pale label color in the background's hue. */
private fun lighten(c: Int): Int {
    val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(c, it) }
    return android.graphics.Color.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 0.25f).coerceAtMost(0.15f), 0.98f))
}

private fun luminance(c: Int) = (0.299f * android.graphics.Color.red(c) + 0.587f * android.graphics.Color.green(c) + 0.114f * android.graphics.Color.blue(c)) / 255f

/** Saves [design] as a PNG in the cache and returns its file URI, to be used like a picked image. Blocks. */
fun saveCover(context: Context, design: CoverDesign, image: Bitmap? = null): Uri {
    val dir = File(context.cacheDir, "covers").apply { mkdirs() }
    dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
    val file = File(dir, "${UUID.randomUUID()}.png")
    val bitmap = renderCover(design, image = image)
    try {
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    } finally {
        bitmap.recycle()
    }
    return Uri.fromFile(file)
}

/** Makes a cover with a title and subtitle over a background from the theme's or the built-in covers. */
@Composable
fun CoverDesigner(initialTitle: String, onDone: (CoverDesign, Bitmap?) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val app = context.nxtes
    var image by remember { mutableStateOf<Bitmap?>(null) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) image = runCatching { decodeImage(context, uri, WIDTH * 3 / 2) }.getOrNull()
    }
    val fonts by app.library.fonts.collectAsState()
    val backgrounds = remember(app.theme.theme) { Covers.indicesOf(app.theme.theme).map { Covers.all[it] } + Covers.solid + Covers.gradients }
    val fontChoices = listOf(
        "serif" to stringResource(R.string.font_serif),
        "cursive" to stringResource(R.string.font_cursive),
        "sans-serif-light" to stringResource(R.string.font_sans_light),
        "casual" to stringResource(R.string.font_casual),
    ) + fonts.map { app.library.fontFile(it.blob).path to it.name }
    var design by remember {
        val first = backgrounds.first()
        mutableStateOf(CoverDesign(initialTitle, "", first.top, first.bottom, CoverLayout.LABEL, "serif"))
    }
    val preview = remember(design, image) { renderCover(design, 360, image).asImageBitmap() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cover_design)) },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Image(preview, null, Modifier.width(150.dp).aspectRatio(Covers.RATIO).clip(RoundedCornerShape(4.dp)))
                Column(Modifier.width(360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(design.title, { design = design.copy(title = it) }, label = { Text(stringResource(R.string.cover_title)) }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(design.subtitle, { design = design.copy(subtitle = it) }, label = { Text(stringResource(R.string.cover_subtitle)) }, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CoverLayout.entries.forEach { option ->
                            FilterChip(design.layout == option, { design = design.copy(layout = option) }, label = { Text(stringResource(option.label)) })
                        }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        fontChoices.forEach { (font, label) ->
                            val family = remember(font) {
                                if (font.startsWith("/")) runCatching { FontFamily(Typeface.createFromFile(font)) }.getOrNull() else FontFamily(Typeface.create(font, Typeface.NORMAL))
                            }
                            FilterChip(design.font == font, { design = design.copy(font = font) }, label = { Text(label, fontFamily = family) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                            Text(stringResource(if (image == null) R.string.cover_background_image else R.string.cover_change_image))
                        }
                        if (image != null) TextButton(onClick = { image = null }) { Text(stringResource(R.string.cover_remove_image)) }
                    }
                    if (image == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        backgrounds.forEach { cover ->
                            val selected = design.top == cover.top && design.bottom == cover.bottom
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(Brush.verticalGradient(listOf(Color(cover.top), Color(cover.bottom))))
                                    .border(if (selected) 3.dp else 1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                    .clickable { design = design.copy(top = cover.top, bottom = cover.bottom) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDone(design, image) }, enabled = design.title.isNotBlank()) { Text(stringResource(R.string.done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
