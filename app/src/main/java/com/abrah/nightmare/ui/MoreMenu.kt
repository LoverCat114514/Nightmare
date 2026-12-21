package com.abrah.nightmare.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abrah.nightmare.R
import com.abrah.nightmare.newui.theme.Nm

/**
 * Transparent backdrop that closes the More card on tap outside.
 */
@Composable
internal fun MoreMenuScrim(
    open: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (open) {
        Box(
            modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
}

private fun mmGlyph(name: String, pathData: String): ImageVector =
    ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(pathData).toNodes(),
            fill = SolidColor(Color.White),
        )
    }.build()

private val IconLock: ImageVector by lazy {
    mmGlyph("Lock", "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z")
}

private val IconEye: ImageVector by lazy {
    mmGlyph("Visibility", "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z")
}

// ⭐⭐⭐ The prompt library (2026-12-05): the categorized presets and the
// {a|b} / __group__ roll live in their own Activity.
private val IconBook: ImageVector by lazy {
    mmGlyph("MenuBook", "M18 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zM6 4h5v8l-2.5-1.5L6 12V4z")
}

private val IconManga: ImageVector by lazy {
    mmGlyph("MangaStudio", "M3 3h8v8H3V3zm10 0h8v5h-8V3zM3 13h8v8H3v-8zm10-3h8v11h-8V10z")
}

/**
 * ⭐⭐⭐ The More Menu card — elegant floating card over the bottom bar's 'More' slot
 * with pure NewUI aesthetics and fluid spring animation, housing Online Gallery and Image Scramble.
 */
@Composable
internal fun MoreMenu(
    open: Boolean,
    onDismiss: () -> Unit,
    onOpenGallery: (Rect?) -> Unit,
    onOpenScramble: ((Rect?) -> Unit)? = null,
    onOpenReversePrompt: ((Rect?) -> Unit)? = null,
    onOpenPromptLibrary: ((Rect?) -> Unit)? = null,
    onOpenMangaStudio: ((Rect?) -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
    onResults: (() -> Unit)? = null,
    onToast: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableStateOf(open) }
    var galleryBounds by remember { mutableStateOf<Rect?>(null) }
    var scrambleBounds by remember { mutableStateOf<Rect?>(null) }
    var reverseBounds by remember { mutableStateOf<Rect?>(null) }
    var promptLibBounds by remember { mutableStateOf<Rect?>(null) }
    var mangaBounds by remember { mutableStateOf<Rect?>(null) }
    val listScroll = rememberScrollState()
    val p = remember { Animatable(0f) }

    LaunchedEffect(open) {
        if (open) {
            shown = true
            p.animateTo(1f, tween(300, easing = CubicBezierEasing(0.20f, 0.95f, 0.28f, 1f)))
        } else if (shown) {
            p.animateTo(0f, tween(180, easing = CubicBezierEasing(0.35f, 0f, 0.75f, 0.15f)))
            shown = false
        }
    }

    if (!shown) return
    BackHandler { onDismiss() }

    val v = p.value.coerceIn(0f, 1f)
    Box(
        modifier
            .fillMaxSize()
            .navigationBarsPadding()
            // Sits right above the floating bottom bar
            .padding(bottom = BOTTOM_BAR_RESERVE + 10.dp, start = 16.dp, end = 16.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 380.dp)
                .graphicsLayer {
                    alpha = v
                    scaleX = 0.90f + 0.10f * v
                    scaleY = 0.90f + 0.10f * v
                    translationY = (1f - v) * 22.dp.toPx()
                    transformOrigin = TransformOrigin(0.5f, 1f)
                    spotShadowColor = Color.Black.copy(alpha = 0.14f * v)
                    ambientShadowColor = Color.Black.copy(alpha = 0.07f * v)
                },
        ) {
            Surface(
                shape = RoundedCornerShape(26.dp),
                // ⭐ (the user, 2026-11-15: the unfolded card stayed white in dark/black)
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.98f),
                tonalElevation = 0.dp,
                shadowElevation = (8.dp * v).coerceAtLeast(0.dp),
                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = v)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                ) {
                    // ── Header Row (Clean: ✨ 更多功能) ──
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFFEDE9FE)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("✨", fontSize = 15.sp)
                        }
                        Text(
                            text = "更多功能",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Nm.ink,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // ⭐ 固定 4 张卡片可视高度，超出项向下滑动查看；底部渐变遮罩 + 随滚动平滑淡出提示，杜绝卡片高度跳变
                    val cardSurfaceColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.98f)
                    val scrollHintAlpha = if (listScroll.maxValue > 0) {
                        val remain = (listScroll.maxValue - listScroll.value).toFloat()
                        val fadeRange = listScroll.maxValue.toFloat().coerceIn(40f, 140f)
                        (remain / fadeRange).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                    Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 326.dp)
                            .verticalScroll(listScroll),
                    ) {
                    // ── 1. Online Gallery Card ──
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = com.abrah.nightmare.newui.theme.Nm.card,
                        border = BorderStroke(1.dp, com.abrah.nightmare.newui.theme.Nm.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { galleryBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenGallery(galleryBounds) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Icon Box with gradient
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF8B5CF6), Color(0xFF6D28D9))
                                        )
                                    )
                                    .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x407C3AED)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_gallery),
                                contentDescription = "在线画廊",
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }

                        Spacer(Modifier.width(14.dp))

                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "在线画廊",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Nm.ink,
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                text = "AI 绘画咒语图库 · 灵感检索与提示词应用",
                                style = MaterialTheme.typography.bodySmall,
                                color = Nm.sub,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Spacer(Modifier.width(8.dp))

                        // Chevron
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEDE9FE).copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "›",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                if (onOpenScramble != null) {
                    Spacer(Modifier.height(10.dp))

                    // ── 2. Image Scramble Card ──
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = com.abrah.nightmare.newui.theme.Nm.card,
                        border = BorderStroke(1.dp, com.abrah.nightmare.newui.theme.Nm.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { scrambleBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenScramble(scrambleBounds) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // Icon Box with Coral/Rose Gradient
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFFF43F5E), Color(0xFFBE123C))
                                        )
                                    )
                                    .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x40BE123C)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconLock,
                                    contentDescription = "图片混淆",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "图片混淆",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.ink,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "无损像素置换 · 安全加密与还原",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Nm.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            // Chevron
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "›",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }

                if (onOpenReversePrompt != null) {
                    Spacer(Modifier.height(10.dp))

                    // ── 3. Reverse Prompt (反推) Card ──
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = com.abrah.nightmare.newui.theme.Nm.card,
                        border = BorderStroke(1.dp, com.abrah.nightmare.newui.theme.Nm.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { reverseBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenReversePrompt(reverseBounds) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF3B82F6), Color(0xFF1D4ED8))
                                        )
                                    )
                                    .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x401D4ED8)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconEye,
                                    contentDescription = "反推",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "反推",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.ink,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "本地视觉模型 · 在线 API 双引擎",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Nm.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFDBEAFE).copy(alpha = 0.8f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "›",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF1D4ED8),
                                )
                            }
                        }
                    }
                }

                if (onOpenPromptLibrary != null) {
                    Spacer(Modifier.height(10.dp))

                    // ── 4. Prompt Library (词库) Card ──
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = com.abrah.nightmare.newui.theme.Nm.card,
                        border = BorderStroke(1.dp, com.abrah.nightmare.newui.theme.Nm.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { promptLibBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenPromptLibrary(promptLibBounds) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFFF59E0B), Color(0xFFD97706))
                                        )
                                    )
                                    .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x40D97706)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconBook,
                                    contentDescription = "词库",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "词库",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.ink,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "提示词预设 · 动态随机词抽卡",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Nm.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFEF3C7).copy(alpha = 0.9f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "›",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFD97706),
                                )
                            }
                        }
                    }
                }

                if (onOpenMangaStudio != null) {
                    Spacer(Modifier.height(10.dp))

                    // ── 5. Manga Studio (漫画工坊) Card ──
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = com.abrah.nightmare.newui.theme.Nm.card,
                        border = BorderStroke(1.dp, com.abrah.nightmare.newui.theme.Nm.line),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onGloballyPositioned { mangaBounds = it.boundsInRoot() }
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { onOpenMangaStudio(mangaBounds) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFFEC4899), Color(0xFF8B5CF6))
                                        )
                                    )
                                    .shadow(8.dp, RoundedCornerShape(14.dp), ambientColor = Color(0x40EC4899)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = IconManga,
                                    contentDescription = "漫画工坊",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp),
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = "漫画工坊",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.ink,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "MOSS 分镜排版 · 角色表 · AI 辅助分镜",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Nm.sub,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            Spacer(Modifier.width(8.dp))

                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFCE7F3).copy(alpha = 0.9f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "›",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFDB2777),
                                )
                            }
                        }
                    }
                }
                    } // end 4-item scrollable Column
                        // Soft bottom edge fade while more items lie below (follows scroll 1:1)
                        if (scrollHintAlpha > 0.01f) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .height(16.dp)
                                    .graphicsLayer { alpha = scrollHintAlpha }
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, cardSurfaceColor),
                                        ),
                                    ),
                            )
                        }
                    }

                    // Fixed-height footer slot so outer card height NEVER jumps during scroll;
                    // text fades & drifts gently 1:1 with scroll progress.
                    if (listScroll.maxValue > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(22.dp)
                                .padding(top = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "向下滑动查看更多",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = Nm.sub.copy(alpha = 0.75f),
                                modifier = Modifier.graphicsLayer {
                                    alpha = scrollHintAlpha
                                    translationY = (1f - scrollHintAlpha) * 4.dp.toPx()
                                },
                            )
                        }
                    }
            }
        }
    }
}
}
