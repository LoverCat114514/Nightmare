package com.abrah.nightmare.promptlib

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.abrah.nightmare.R
import com.abrah.nightmare.newui.theme.Nm

/**
 * ⭐⭐⭐ Prompt Library & Wildcards (词库) — manage categorized prompt snippets, preview the
 * dynamic `{a|b|3::c}` / `__group__` wildcards, and apply them to the canvas.
 *
 * ⭐⭐⭐ Fixes over the first port (2026-12-05, the user's review):
 *
 * - **The colours follow the app theme.** The first port hard-coded a light
 *   palette (white cards, `#6D28D9` violet text), so in the DARK and BLACK
 *   themes the screen was a bright slab. Everything now comes from the [Nm]
 *   tokens, which are the app's own surfaces.
 * - **Every string is a resource.** The first port wrote the Chinese text
 *   inline, so a Russian or Japanese user saw Chinese.
 * - **Deleting asks first.** A single tap used to remove a snippet or a whole
 *   group, with no way back.
 * - **A failed load or save is reported.** [PromptLibraryStore] now throws;
 *   the screen says what went wrong instead of showing an empty library.
 */
class PromptLibraryActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TEXT = "prompt_lib_text"
        const val EXTRA_TARGET = "prompt_lib_target" // "POSITIVE" or "NEGATIVE"
        const val EXTRA_APPEND = "prompt_lib_append" // true = append, false = replace
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        with(com.abrah.nightmare.ui.PopOrigin) { disableWindowTransitions() }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        // ⭐ The theme tokens are read from the prefs, so load them before the
        // first composition (the MainActivity does the same).
        com.abrah.nightmare.Prefs.load(this)

        setContent {
            // ⭐ The library is its own Activity, so it has to set the theme up
            // itself — the MainActivity's theme does not reach it.
            val theme = com.abrah.nightmare.Prefs.theme
            val dark = when (theme) {
                com.abrah.nightmare.Prefs.Theme.DARK, com.abrah.nightmare.Prefs.Theme.BLACK -> true
                com.abrah.nightmare.Prefs.Theme.LIGHT -> false
                com.abrah.nightmare.Prefs.Theme.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
            }
            com.abrah.nightmare.ui.NightmareTheme(
                darkTheme = dark,
                black = theme == com.abrah.nightmare.Prefs.Theme.BLACK,
                accent = com.abrah.nightmare.Prefs.accent,
                customColor = com.abrah.nightmare.Prefs.customAccentColor,
                customBackgroundActive = com.abrah.nightmare.Prefs.customBackgroundPath != null,
                cardOpacity = com.abrah.nightmare.Prefs.cardOpacity,
            ) {
                com.abrah.nightmare.ui.PopExpandContainer(
                    intent = intent,
                    onFinish = {
                        finish()
                        with(com.abrah.nightmare.ui.PopOrigin) { disableWindowTransitions() }
                    },
                ) { requestClose ->
                    PromptLibraryScreen(
                        onClose = requestClose,
                        onApply = { text, target, append ->
                            val res = Intent().apply {
                                putExtra(EXTRA_TEXT, text)
                                putExtra(EXTRA_TARGET, target.name)
                                putExtra(EXTRA_APPEND, append)
                            }
                            setResult(Activity.RESULT_OK, res)
                            requestClose()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PromptLibraryScreen(
    onClose: () -> Unit,
    onApply: (text: String, target: PromptTarget, append: Boolean) -> Unit,
) {
    val context = LocalContext.current

    // ⭐ A load that fails is shown, not swallowed: the person needs to know
    // their own words are in a damaged file (kept aside) rather than gone.
    var loadError by remember { mutableStateOf<String?>(null) }
    var categories by remember {
        mutableStateOf(
            try {
                PromptLibraryStore.load(context)
            } catch (e: Exception) {
                loadError = e.message
                emptyList()
            },
        )
    }
    var selectedCatId by remember { mutableStateOf(categories.firstOrNull()?.id ?: "") }

    // Wildcard lab state
    var showWildcardLab by remember { mutableStateOf(false) }
    var wildcardInput by remember {
        mutableStateOf(
            buildString {
                append("1girl, {white hair|silver hair|black hair}")
                // ⭐ The group names are the tokens the person types, so the
                // starter template must use THIS install's group names.
                for (c in categories.take(3)) append(", __").append(c.name).append("__")
            },
        )
    }
    var wildcardPreview by remember { mutableStateOf("") }

    // Dialog states
    var editingSnippet by remember { mutableStateOf<PromptSnippet?>(null) }
    var showAddSnippet by remember { mutableStateOf(false) }
    var showAddCategory by remember { mutableStateOf(false) }
    var showManageCategory by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }

    // ⭐ Deletes ask first.
    var deletingSnippet by remember { mutableStateOf<PromptSnippet?>(null) }
    var deletingCategory by remember { mutableStateOf<PromptCategory?>(null) }

    fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    fun persist(updated: List<PromptCategory>) {
        try {
            PromptLibraryStore.save(context, updated)
            categories = updated
            if (updated.none { it.id == selectedCatId }) {
                selectedCatId = updated.firstOrNull()?.id ?: ""
            }
        } catch (e: Exception) {
            // ⚠ The write failed: keep the old list on screen and say so.
            toast(context.getString(R.string.promptlib_save_failed, e.message ?: ""))
        }
    }

    val activeCategory = categories.firstOrNull { it.id == selectedCatId } ?: categories.firstOrNull()

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        toast(context.getString(R.string.promptlib_copied))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Nm.bg),
    ) {
        // ── 1. Top Navigation Bar ──
        Surface(
            color = Nm.card,
            tonalElevation = 0.dp,
            shadowElevation = 3.dp,
            border = BorderStroke(1.dp, Nm.line),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(56.dp)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Nm.bg,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { onClose() },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("✕", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Nm.ink)
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.promptlib_title),
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Black,
                            color = Nm.ink,
                        )
                        Text(
                            text = stringResource(R.string.promptlib_subtitle),
                            fontSize = 11.5.sp,
                            color = Nm.sub,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Wildcard Lab toggle button
                    Surface(
                        shape = CircleShape,
                        color = if (showWildcardLab) Nm.priSoft else Nm.bg,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable {
                                showWildcardLab = !showWildcardLab
                                if (showWildcardLab && wildcardPreview.isBlank()) {
                                    wildcardPreview = WildcardEngine.expand(wildcardInput, categories)
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("🎲", fontSize = 16.sp)
                        }
                    }

                    // Backup Import/Export
                    Surface(
                        shape = CircleShape,
                        color = Nm.bg,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { showBackupDialog = true },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("⇅", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Nm.ink)
                        }
                    }

                    // Add new snippet
                    Surface(
                        shape = CircleShape,
                        color = Nm.pri,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable {
                                if (activeCategory == null) {
                                    showAddCategory = true
                                } else {
                                    editingSnippet = null
                                    showAddSnippet = true
                                }
                            },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("＋", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        }
                    }
                }
            }
        }

        // ── The library could not be read ──
        if (loadError != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Nm.bad.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, Nm.bad.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        text = stringResource(R.string.promptlib_load_failed, loadError ?: ""),
                        fontSize = 12.sp,
                        color = Nm.ink,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                try {
                                    categories = PromptLibraryStore.load(context)
                                    loadError = null
                                } catch (e: Exception) {
                                    loadError = e.message
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Nm.pri),
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(stringResource(R.string.promptlib_retry), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // ── 2. Main Scrollable Content ──
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // ── Wildcards Dynamic Lab (Expandable) ──
            item(key = "wildcard_lab") {
                AnimatedVisibility(
                    visible = showWildcardLab,
                    enter = expandVertically(tween(280, easing = CubicBezierEasing(0.20f, 0.95f, 0.28f, 1f))) + fadeIn(tween(220)),
                    exit = shrinkVertically(tween(200)) + fadeOut(tween(160)),
                ) {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Nm.card,
                        border = BorderStroke(1.2.dp, Nm.priLine),
                        shadowElevation = 3.dp,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text("🎲", fontSize = 16.sp)
                                    Text(
                                        text = stringResource(R.string.promptlib_lab_title),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Black,
                                        color = Nm.ink,
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.promptlib_lab_hint),
                                    fontSize = 11.sp,
                                    color = Nm.pri,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            // Quick insert group tokens
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(categories) { cat ->
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = Nm.priSoft,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(999.dp))
                                            .clickable {
                                                val token = "__${cat.name}__"
                                                wildcardInput = if (wildcardInput.isBlank()) token else "${wildcardInput.trimEnd(',', ' ')}, $token"
                                            },
                                    ) {
                                        Text(
                                            text = stringResource(R.string.promptlib_lab_add_group, cat.name),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Nm.pri,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            OutlinedTextField(
                                value = wildcardInput,
                                onValueChange = { wildcardInput = it },
                                label = { Text(stringResource(R.string.promptlib_lab_template), fontSize = 12.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                minLines = 2,
                                maxLines = 4,
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Nm.pri,
                                    unfocusedBorderColor = Nm.line,
                                    focusedContainerColor = Nm.canvas,
                                    unfocusedContainerColor = Nm.canvas,
                                ),
                            )

                            Spacer(Modifier.height(10.dp))

                            // Roll button
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.linearGradient(listOf(Nm.priD, Nm.pri)))
                                    .clickable {
                                        wildcardPreview = WildcardEngine.expand(wildcardInput, categories)
                                    },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = stringResource(R.string.promptlib_lab_roll),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                            }

                            if (wildcardPreview.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Nm.canvas,
                                    border = BorderStroke(1.dp, Nm.line),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = wildcardPreview,
                                        fontSize = 12.sp,
                                        color = Nm.ink,
                                        lineHeight = 17.sp,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Nm.priSoft,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = wildcardInput.isNotBlank()) {
                                            onApply(wildcardInput.trim(), PromptTarget.POSITIVE, true)
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(R.string.promptlib_lab_append_template),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Nm.pri,
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = Nm.bg,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(38.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable(enabled = wildcardPreview.isNotBlank()) {
                                            onApply(wildcardPreview.trim(), PromptTarget.POSITIVE, true)
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = stringResource(R.string.promptlib_lab_append_result),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (wildcardPreview.isNotBlank()) Nm.ink else Nm.sub,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ── Category Pills Row ──
            item(key = "category_bar") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LazyRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(categories, key = { it.id }) { cat ->
                            val selected = cat.id == activeCategory?.id
                            val bg by animateColorAsState(
                                targetValue = if (selected) Nm.pri else Nm.card,
                                animationSpec = tween(200),
                                label = "catPillBg",
                            )
                            val fg by animateColorAsState(
                                targetValue = if (selected) Color.White else Nm.ink,
                                animationSpec = tween(200),
                                label = "catPillFg",
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = bg,
                                border = BorderStroke(1.dp, if (selected) Nm.pri else Nm.line),
                                shadowElevation = if (selected) 3.dp else 1.dp,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { selectedCatId = cat.id },
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = cat.name,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                        color = fg,
                                    )
                                    Text(
                                        text = "${cat.items.size}",
                                        fontSize = 11.sp,
                                        color = if (selected) Color.White.copy(alpha = 0.8f) else Nm.sub,
                                    )
                                }
                            }
                        }

                        item(key = "add_cat_btn") {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Nm.priSoft,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { showAddCategory = true },
                            ) {
                                Text(
                                    text = stringResource(R.string.promptlib_new_group),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.pri,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                )
                            }
                        }
                    }

                    if (activeCategory != null) {
                        Surface(
                            shape = CircleShape,
                            color = Nm.card,
                            border = BorderStroke(1.dp, Nm.line),
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { showManageCategory = true },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("⋯", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Nm.sub)
                            }
                        }
                    }
                }
            }

            // ── Wildcard Hint Banner for Active Group ──
            if (activeCategory != null) {
                item(key = "group_wildcard_hint") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Nm.priSoft.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, Nm.priLine),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                val token = "__${activeCategory.name}__"
                                onApply(token, PromptTarget.POSITIVE, true)
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = stringResource(R.string.promptlib_group_hint, activeCategory.name),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Nm.priD,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = stringResource(R.string.promptlib_insert),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Nm.pri,
                            )
                        }
                    }
                }
            }

            // ── Snippet List (Animated Switch per Category) ──
            item(key = "snippets_content") {
                AnimatedContent(
                    targetState = activeCategory,
                    transitionSpec = {
                        (slideInVertically(
                            animationSpec = tween(240, easing = CubicBezierEasing(0.20f, 0.95f, 0.28f, 1f)),
                            initialOffsetY = { it / 16 },
                        ) + fadeIn(tween(200))).togetherWith(
                            slideOutVertically(tween(150), targetOffsetY = { -it / 16 }) + fadeOut(tween(140)),
                        )
                    },
                    label = "categorySnippetsTransition",
                ) { cat ->
                    if (cat == null || cat.items.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Nm.card,
                            border = BorderStroke(1.dp, Nm.line),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    editingSnippet = null
                                    showAddSnippet = true
                                },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp, horizontal = 20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("📝", fontSize = 28.sp)
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.promptlib_empty),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Nm.ink,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.promptlib_empty_hint),
                                    fontSize = 12.sp,
                                    color = Nm.sub,
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            cat.items.forEach { snippet ->
                                SnippetCard(
                                    snippet = snippet,
                                    onAppend = { onApply(snippet.content, snippet.target, true) },
                                    onReplace = { onApply(snippet.content, snippet.target, false) },
                                    onCopy = { copyToClipboard(snippet.title, snippet.content) },
                                    onEdit = {
                                        editingSnippet = snippet
                                        showAddSnippet = true
                                    },
                                    onDelete = { deletingSnippet = snippet },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── Delete a snippet — asked first ──
    if (deletingSnippet != null) {
        val victim = deletingSnippet!!
        AlertDialog(
            onDismissRequest = { deletingSnippet = null },
            title = {
                Text(
                    text = stringResource(R.string.promptlib_confirm_delete_title),
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.promptlib_confirm_delete_body, victim.title),
                    fontSize = 13.sp,
                    color = Nm.sub,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = categories.map { c ->
                            if (c.id == activeCategory?.id) {
                                c.copy(items = c.items.filterNot { it.id == victim.id })
                            } else {
                                c
                            }
                        }
                        persist(updated)
                        deletingSnippet = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Nm.bad),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(stringResource(R.string.promptlib_delete), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingSnippet = null }) {
                    Text(stringResource(R.string.promptlib_cancel), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }

    // ── Dialog 1: Add / Edit Snippet ──
    if (showAddSnippet && activeCategory != null) {
        val init = editingSnippet
        var title by remember(init) { mutableStateOf(init?.title ?: "") }
        var content by remember(init) { mutableStateOf(init?.content ?: "") }
        var target by remember(init) {
            mutableStateOf(init?.target ?: PromptTarget.POSITIVE)
        }

        AlertDialog(
            onDismissRequest = { showAddSnippet = false },
            title = {
                Text(
                    text = if (init == null) {
                        stringResource(R.string.promptlib_add_snippet_title, activeCategory.name)
                    } else {
                        stringResource(R.string.promptlib_edit_snippet_title)
                    },
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(R.string.promptlib_snippet_name), fontSize = 12.sp) },
                        placeholder = { Text(stringResource(R.string.promptlib_snippet_name_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                    OutlinedTextField(
                        value = content,
                        onValueChange = { content = it },
                        label = { Text(stringResource(R.string.promptlib_snippet_content), fontSize = 12.sp) },
                        placeholder = { Text(stringResource(R.string.promptlib_snippet_content_hint)) },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            PromptTarget.POSITIVE to stringResource(R.string.promptlib_target_positive),
                            PromptTarget.NEGATIVE to stringResource(R.string.promptlib_target_negative),
                        ).forEach { (t, lbl) ->
                            val sel = target == t
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (sel) Nm.priSoft else Nm.bg,
                                border = BorderStroke(1.dp, if (sel) Nm.pri else Color.Transparent),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { target = t },
                            ) {
                                Text(
                                    text = lbl,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (sel) Nm.pri else Nm.sub,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cTrim = content.trim()
                        val tTrim = title.trim().ifEmpty { cTrim.take(18) }
                        if (cTrim.isEmpty()) {
                            toast(context.getString(R.string.promptlib_err_empty_content))
                            return@Button
                        }
                        val updated = categories.map { c ->
                            if (c.id != activeCategory.id) {
                                c
                            } else if (init == null) {
                                c.copy(items = c.items + PromptSnippet(title = tTrim, content = cTrim, target = target))
                            } else {
                                c.copy(items = c.items.map {
                                    if (it.id == init.id) it.copy(title = tTrim, content = cTrim, target = target) else it
                                })
                            }
                        }
                        persist(updated)
                        showAddSnippet = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Nm.pri),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(stringResource(R.string.promptlib_save), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddSnippet = false }) {
                    Text(stringResource(R.string.promptlib_cancel), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }

    // ── Dialog 2: Add Category ──
    if (showAddCategory) {
        var catName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddCategory = false },
            title = {
                Text(
                    text = stringResource(R.string.promptlib_new_group_title),
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                OutlinedTextField(
                    value = catName,
                    onValueChange = { catName = it },
                    label = { Text(stringResource(R.string.promptlib_group_name), fontSize = 12.sp) },
                    placeholder = { Text(stringResource(R.string.promptlib_group_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val n = catName.trim()
                        if (n.isEmpty()) {
                            toast(context.getString(R.string.promptlib_err_empty_group))
                            return@Button
                        }
                        val newCat = PromptCategory(name = n)
                        persist(categories + newCat)
                        selectedCatId = newCat.id
                        showAddCategory = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Nm.pri),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(stringResource(R.string.promptlib_create), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddCategory = false }) {
                    Text(stringResource(R.string.promptlib_cancel), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }

    // ── Dialog 3: Rename / Delete Active Category ──
    if (showManageCategory && activeCategory != null) {
        var newName by remember(activeCategory) { mutableStateOf(activeCategory.name) }
        AlertDialog(
            onDismissRequest = { showManageCategory = false },
            title = {
                Text(
                    text = stringResource(R.string.promptlib_manage_group),
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(R.string.promptlib_rename_group), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    )
                    if (categories.size > 1) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Nm.bad.copy(alpha = 0.12f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { deletingCategory = activeCategory },
                        ) {
                            Text(
                                text = stringResource(R.string.promptlib_delete_group, activeCategory.name),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Nm.bad,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val n = newName.trim()
                        if (n.isNotEmpty()) {
                            persist(categories.map { if (it.id == activeCategory.id) it.copy(name = n) else it })
                        }
                        showManageCategory = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Nm.pri),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(stringResource(R.string.promptlib_confirm), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManageCategory = false }) {
                    Text(stringResource(R.string.promptlib_cancel), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }

    // ── Delete a group — asked first ──
    if (deletingCategory != null) {
        val victim = deletingCategory!!
        AlertDialog(
            onDismissRequest = { deletingCategory = null },
            title = {
                Text(
                    text = stringResource(R.string.promptlib_confirm_delete_group_title),
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.promptlib_confirm_delete_group_body, victim.name),
                    fontSize = 13.sp,
                    color = Nm.sub,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        persist(categories.filterNot { it.id == victim.id })
                        deletingCategory = null
                        showManageCategory = false
                        toast(context.getString(R.string.promptlib_group_deleted))
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Nm.bad),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text(stringResource(R.string.promptlib_delete), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingCategory = null }) {
                    Text(stringResource(R.string.promptlib_cancel), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }

    // ── Dialog 4: JSON Import / Export Backup ──
    if (showBackupDialog) {
        var jsonText by remember { mutableStateOf(PromptLibraryStore.toJson(categories)) }
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.promptlib_backup_title),
                    fontWeight = FontWeight.Black,
                    fontSize = 17.sp,
                    color = Nm.ink,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.promptlib_backup_body),
                        fontSize = 12.sp,
                        color = Nm.sub,
                    )
                    OutlinedTextField(
                        value = jsonText,
                        onValueChange = { jsonText = it },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        shape = RoundedCornerShape(12.dp),
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = { copyToClipboard("prompt_library_json", jsonText) }) {
                        Text(
                            text = stringResource(R.string.promptlib_copy_json),
                            fontWeight = FontWeight.Bold,
                            color = Nm.pri,
                        )
                    }
                    Button(
                        onClick = {
                            runCatching {
                                val parsed = PromptLibraryStore.parseJson(jsonText)
                                if (parsed.isEmpty()) throw IllegalArgumentException("no valid entries")
                                persist(PromptLibraryStore.mergeCategories(categories, parsed))
                                showBackupDialog = false
                                toast(context.getString(R.string.promptlib_merged, parsed.size))
                            }.onFailure { err ->
                                toast(context.getString(R.string.promptlib_json_failed, err.message ?: ""))
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Nm.pri),
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(stringResource(R.string.promptlib_merge_import), fontWeight = FontWeight.Bold)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showBackupDialog = false }) {
                    Text(stringResource(R.string.promptlib_close), color = Nm.sub)
                }
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = Nm.card,
        )
    }
}

@Composable
private fun SnippetCard(
    snippet: PromptSnippet,
    onAppend: () -> Unit,
    onReplace: () -> Unit,
    onCopy: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val isNeg = snippet.target == PromptTarget.NEGATIVE
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Nm.card,
        border = BorderStroke(1.dp, Nm.priLine),
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = snippet.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Nm.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (isNeg) Nm.bad.copy(alpha = 0.15f) else Nm.priSoft,
                    ) {
                        Text(
                            text = stringResource(if (isNeg) R.string.promptlib_badge_negative else R.string.promptlib_badge_positive),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isNeg) Nm.bad else Nm.pri,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.promptlib_edit),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Nm.sub,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onEdit() }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                    Text(
                        text = stringResource(R.string.promptlib_delete),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Nm.bad,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { onDelete() }
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = snippet.content,
                fontSize = 12.5.sp,
                color = Nm.sub,
                lineHeight = 17.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Nm.priSoft,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onAppend() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.promptlib_append),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Nm.pri,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Nm.bg,
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onReplace() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.promptlib_replace),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Nm.ink,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Nm.bg,
                    modifier = Modifier
                        .weight(0.75f)
                        .height(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCopy() },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.promptlib_copy),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Nm.sub,
                        )
                    }
                }
            }
        }
    }
}
