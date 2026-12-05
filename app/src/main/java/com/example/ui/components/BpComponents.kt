package com.example.ui.components

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.widget.ImageView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BpCategory
import com.example.data.BpRecord
import com.example.ui.theme.BpElevatedBg
import com.example.ui.theme.BpElevatedFg
import com.example.ui.theme.BpHighBg
import com.example.ui.theme.BpHighFg
import com.example.ui.theme.BpLowBg
import com.example.ui.theme.BpLowFg
import com.example.ui.theme.BpNormalBg
import com.example.ui.theme.BpNormalFg
import com.example.ui.theme.CopperSecondary
import com.example.ui.theme.FlameTertiary
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.SlateDarkBg
import com.example.ui.theme.VerdigrisPrimary

@Composable
fun BpStatusBadge(
    category: BpCategory?,
    placeholderText: String = "수치 입력 대기",
    modifier: Modifier = Modifier
) {
    val (bg, fg, label) = when (category) {
        BpCategory.LOW -> Triple(BpLowBg, BpLowFg, category.labelKo)
        BpCategory.NORMAL -> Triple(BpNormalBg, BpNormalFg, category.labelKo)
        BpCategory.ELEVATED -> Triple(BpElevatedBg, BpElevatedFg, category.labelKo)
        BpCategory.STAGE_1 -> Triple(Color(0xFFFFEDD5), Color(0xFF9A3412), category.labelKo)
        BpCategory.STAGE_2 -> Triple(BpHighBg, BpHighFg, category.labelKo)
        BpCategory.CRISIS -> Triple(Color(0xFF991B1B), Color.White, category.labelKo)
        null -> Triple(
            MaterialTheme.colorScheme.surfaceVariant,
            MaterialTheme.colorScheme.onSurfaceVariant,
            placeholderText
        )
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            color = fg,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun RatDragonAnimatedBackdrop(
    contentDescription: String,
    modifier: Modifier = Modifier,
    brightnessBoost: Boolean = true
) {
    val context = LocalContext.current
    var animatedDrawable by remember { mutableStateOf<Drawable?>(null) }

    val androidBrightnessFilter = remember(brightnessBoost) {
        if (!brightnessBoost) {
            null
        } else {
            val matrix = ColorMatrix(
                floatArrayOf(
                    1.28f, 0f, 0f, 0f, 38f,
                    0f, 1.28f, 0f, 0f, 38f,
                    0f, 0f, 1.28f, 0f, 38f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            ColorMatrixColorFilter(matrix)
        }
    }

    val composeBrightnessFilter = remember(brightnessBoost) {
        if (!brightnessBoost) {
            null
        } else {
            ColorFilter.colorMatrix(
                androidx.compose.ui.graphics.ColorMatrix(
                    floatArrayOf(
                        1.28f, 0f, 0f, 0f, 38f,
                        0f, 1.28f, 0f, 0f, 38f,
                        0f, 0f, 1.28f, 0f, 38f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }
    }

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        LaunchedEffect(Unit) {
            val decoded = withContext(Dispatchers.IO) {
                runCatching {
                    val source = ImageDecoder.createSource(context.resources, R.raw.rat_dragon_loop)
                    ImageDecoder.decodeDrawable(source) { decoder, _, _ ->
                        decoder.setTargetSampleSize(2)
                    }.apply {
                        if (this is AnimatedImageDrawable) {
                            repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                        }
                    }
                }.onFailure { err ->
                    Log.w("RatDragonAnim", "Failed to decode animated WebP", err)
                }.getOrNull()
            }
            animatedDrawable = decoded
        }

        DisposableEffect(animatedDrawable) {
            val drawable = animatedDrawable
            if (drawable is AnimatedImageDrawable) {
                drawable.start()
            }
            onDispose {
                if (drawable is AnimatedImageDrawable) {
                    drawable.stop()
                }
            }
        }
    }

    Box(modifier = modifier) {
        val drawable = animatedDrawable
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && drawable != null) {
            AndroidView(
                factory = { ctx ->
                    ImageView(ctx).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        this.contentDescription = contentDescription
                        colorFilter = androidBrightnessFilter
                        setImageDrawable(drawable)
                        if (drawable is AnimatedImageDrawable && !drawable.isRunning) {
                            drawable.start()
                        }
                    }
                },
                update = { imageView ->
                    imageView.colorFilter = androidBrightnessFilter
                    if (imageView.drawable !== drawable) {
                        imageView.setImageDrawable(drawable)
                    }
                    if (drawable is AnimatedImageDrawable && !drawable.isRunning) {
                        drawable.start()
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            val infiniteTransition = rememberInfiniteTransition(label = "rat_dragon_fallback_motion")
            val scale by infiniteTransition.animateFloat(
                initialValue = 1.0f,
                targetValue = 1.06f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 3600, easing = LinearEasing),
                    repeatMode = RepeatMode.Reverse
                ),
                label = "rat_dragon_scale"
            )
            Image(
                painter = painterResource(id = R.drawable.rat_dragon_hero),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                colorFilter = composeBrightnessFilter,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = scale, scaleY = scale)
            )
        }
    }
}

@Composable
fun RatDragonHeroBanner(
    latestRecord: BpRecord?,
    totalCount: Int,
    isGuestMode: Boolean,
    onQuickCameraClick: () -> Unit,
    onSignOutClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = modifier
            .fillMaxWidth()
            .border(1.5.dp, CopperSecondary.copy(alpha = 0.55f), RoundedCornerShape(24.dp))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Unobstructed animated Rat-Dragon title visual (no text or buttons overlaid)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(212.dp)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(Color.White)
            ) {
                RatDragonAnimatedBackdrop(
                    contentDescription = "움직이는 쥐룡 타이틀 애니메이션",
                    brightnessBoost = true,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Title text, summary, and action buttons cleanly placed below the title visual
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            color = VerdigrisPrimary,
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = if (isGuestMode) "로컬 안전 모드" else "MDHPBMEDICINE",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "쥐룡 혈압 관리",
                            color = SlateDarkBg,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onSignOutClick,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("sign_out_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = if (isGuestMode) "로그인 화면으로 이동" else "로그아웃",
                            tint = SlateDarkBg.copy(alpha = 0.78f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        if (latestRecord != null) {
                            Text(
                                text = "최근 측정 · 누적 ${totalCount}건",
                                color = VerdigrisPrimary,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "${latestRecord.systolic}/${latestRecord.diastolic}",
                                    color = SlateDarkBg,
                                    style = MaterialTheme.typography.headlineMedium.copy(fontFamily = MonoFontFamily),
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "mmHg",
                                    color = SlateDarkBg.copy(alpha = 0.72f),
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(bottom = 4.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            BpStatusBadge(category = latestRecord.category)
                        } else {
                            Text(
                                text = "첫 혈압을 기록해 보세요",
                                color = SlateDarkBg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "카메라 스캔 또는 직접 입력",
                                color = SlateDarkBg.copy(alpha = 0.72f),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = onQuickCameraClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FlameTertiary,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("hero_camera_scan_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("카메라 스캔", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun BpTrendChart(
    records: List<BpRecord>,
    periodLabel: String = "최근 14일",
    modifier: Modifier = Modifier
) {
    val ordered = records.take(24).reversed()
    val sysColor = FlameTertiary
    val diaColor = VerdigrisPrimary
    val pulseColor = CopperSecondary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "혈압·맥박 추이 ($periodLabel)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDot(color = sysColor, label = "수축기")
                    LegendDot(color = diaColor, label = "이완기")
                    LegendDot(color = pulseColor, label = "맥박")
                }
            }
            Spacer(Modifier.height(12.dp))

            if (ordered.size < 2) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(148.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "선택한 기간에 2건 이상 기록이 쌓이면 추이 그래프가 표시됩니다.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = labelColor
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(196.dp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val minVal = 45f
                        val maxVal = maxOf(
                            175f,
                            (ordered.maxOf { it.systolic }.toFloat() + 15f)
                        )
                        val padLeft = 16f
                        val padRight = 16f
                        val padTop = 16f
                        val padBottom = 16f
                        val w = (size.width - padLeft - padRight).coerceAtLeast(1f)
                        val h = (size.height - padTop - padBottom).coerceAtLeast(1f)

                        fun yFor(value: Float): Float {
                            val clamped = value.coerceIn(minVal, maxVal)
                            val frac = (clamped - minVal) / (maxVal - minVal)
                            return padTop + h * (1f - frac)
                        }

                        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        listOf(140f, 120f, 80f).forEach { ref ->
                            val y = yFor(ref)
                            drawLine(
                                color = if (ref == 140f) BpHighFg.copy(alpha = 0.35f) else gridColor,
                                start = Offset(padLeft, y),
                                end = Offset(size.width - padRight, y),
                                strokeWidth = 2f,
                                pathEffect = dash
                            )
                        }

                        val stepX = w / (ordered.size - 1).coerceAtLeast(1)
                        val sysPoints = ordered.mapIndexed { idx, rec ->
                            Offset(padLeft + idx * stepX, yFor(rec.systolic.toFloat()))
                        }
                        val diaPoints = ordered.mapIndexed { idx, rec ->
                            Offset(padLeft + idx * stepX, yFor(rec.diastolic.toFloat()))
                        }
                        val pulsePoints = ordered.mapIndexedNotNull { idx, rec ->
                            rec.pulse?.let { p -> Offset(padLeft + idx * stepX, yFor(p.toFloat())) }
                        }

                        fun drawSeries(points: List<Offset>, color: Color, dashed: Boolean = false) {
                            if (points.isEmpty()) return
                            if (points.size >= 2) {
                                val path = Path().apply {
                                    moveTo(points.first().x, points.first().y)
                                    for (i in 1 until points.size) {
                                        lineTo(points[i].x, points[i].y)
                                    }
                                }
                                drawPath(
                                    path = path,
                                    color = color,
                                    style = Stroke(
                                        width = if (dashed) 4f else 6f,
                                        cap = StrokeCap.Round,
                                        join = StrokeJoin.Round,
                                        pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f) else null
                                    )
                                )
                            }
                            points.forEach { pt ->
                                drawCircle(color = Color.White, radius = if (dashed) 6.5f else 8.5f, center = pt)
                                drawCircle(color = color, radius = if (dashed) 4.5f else 5.8f, center = pt)
                            }
                        }

                        drawSeries(pulsePoints, pulseColor, dashed = true)
                        drawSeries(diaPoints, diaColor)
                        drawSeries(sysPoints, sysColor)
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = ordered.first().displayTime.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor
                    )
                    Text(
                        text = "기준선: 80 / 120 / 140 mmHg",
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor
                    )
                    Text(
                        text = ordered.last().displayTime.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        color = labelColor
                    )
                }
            }
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun MedicalDisclaimerCard(modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "안내: 앱에 표시되는 혈압 구간 라벨 및 AI 분석은 일반 성인 기준의 참고용 정보입니다. 정확한 진단·처방 및 혈압 관리 계획은 반드시 담당 의사와 상담하시기 바랍니다.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
