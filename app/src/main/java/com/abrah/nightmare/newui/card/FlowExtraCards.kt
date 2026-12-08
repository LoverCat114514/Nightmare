package com.abrah.nightmare.newui.card

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.newui.core.WbParams
import com.abrah.nightmare.newui.core.queryDisplayName
import com.abrah.nightmare.newui.theme.Nm

/**
 * ⭐ LivePortrait 人脸微调卡片
 */
@Composable
fun FaceEditCard(s: WbParams) {
    NmCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("😊 人脸微调参数")
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = {
                    s.faceSmile = 0.0f
                    s.faceEyes = 0.0f
                    s.faceLipOpen = 0.0f
                    s.faceMouthPout = 0.0f
                    s.facePitch = 0.0f
                    s.faceYaw = 0.0f
                    s.faceRoll = 0.0f
                },
            ) {
                Text("重置归零", style = MaterialTheme.typography.labelMedium, color = Nm.pri)
            }
        }

        // 快捷表情按钮组
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { s.faceSmile = 0.75f; s.faceEyes = 0.15f },
                modifier = Modifier.weight(1f).height(38.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Nm.priLine),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Nm.priSoft.copy(alpha = 0.5f)),
            ) {
                Text("😊 阳光微笑", style = MaterialTheme.typography.labelSmall, color = Nm.pri)
            }
            OutlinedButton(
                onClick = { s.faceSmile = 0.2f; s.faceEyes = -0.6f },
                modifier = Modifier.weight(1f).height(38.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Nm.fld),
            ) {
                Text("😉 眨眼表情", style = MaterialTheme.typography.labelSmall, color = Nm.ink)
            }
            OutlinedButton(
                onClick = { s.faceRoll = 0.35f; s.faceYaw = 0.2f },
                modifier = Modifier.weight(1f).height(38.dp),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, Nm.fld),
            ) {
                Text("🙃 俏皮歪头", style = MaterialTheme.typography.labelSmall, color = Nm.ink)
            }
        }

        // 微调滑块
        PostSlider(
            label = "嘴角微笑 (Smile)",
            value = s.faceSmile,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceSmile = it },
        )
        PostSlider(
            label = "眼睛开合 (Eye Open)",
            value = s.faceEyes,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceEyes = it },
        )
        PostSlider(
            label = "嘴唇张合 (Lip Open)",
            value = s.faceLipOpen,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceLipOpen = it },
        )
        PostSlider(
            label = "嘴角撇嘴 (Mouth Pout)",
            value = s.faceMouthPout,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceMouthPout = it },
        )
        PostSlider(
            label = "头部俯仰 (Head Pitch)",
            value = s.facePitch,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.facePitch = it },
        )
        PostSlider(
            label = "头部左右 (Head Yaw)",
            value = s.faceYaw,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceYaw = it },
        )
        PostSlider(
            label = "头部倾斜 (Head Roll)",
            value = s.faceRoll,
            range = -1.0f..1.0f,
            fmt = { String.format(java.util.Locale.US, "%+.2f", it) },
            onSet = { s.faceRoll = it },
        )
    }
}

/**
 * ⭐ 动作驱动视频选择卡片 (动态人像 / 动作迁移)
 */
@Composable
fun DriverVideoCard(
    s: WbParams,
    onPickVideo: (Uri?, String) -> Unit,
    /**
     * ⭐⭐ The PERSON the motion is transferred onto, for the motion flow only.
     *
     * ⚠⚠ It used to be loaded from the row above 保存此工作流
     * ([ResultCard.needsSource] listed "motion"), which read as a second,
     * misplaced loader next to the driver video below. Now it lives here, with
     * the video it is posed from. Null for 动态人像, which poses the source
     * portrait already loaded above.
     */
    onPickSrc: ((Uri?, String) -> Unit)? = null,
    srcName: String = "",
) {
    val ctx = LocalContext.current
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = queryDisplayName(ctx, uri) ?: "video.mp4"
            onPickVideo(uri, name)
        }
    }
    val pickPerson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPickSrc?.invoke(uri, queryDisplayName(ctx, uri) ?: "image")
    }

    NmCard {
        CardTitle(if (s.mode == "motion") "🕺 动作迁移设置" else "🎬 动作驱动视频")
        if (s.mode == "motion") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("视频模型: ", style = MaterialTheme.typography.labelMedium, color = Nm.sub)
                Text(videoModelLabel("wan22_fun", s.mode), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Nm.ink)
            }
        }
        Text(
            if (s.mode == "motion") "选择包含目标动作姿态的驱动视频 (MP4)，模型将把姿态精确迁移到下方人物底图中。"
            else "选择一段包含面部动作的 MP4 视频，模型将提取其中的面部表情动态并迁移到源人像上。",
            style = MaterialTheme.typography.bodySmall,
            color = Nm.sub,
        )

        // ⭐ The person, first: the video is chosen to pose THIS picture.
        if (s.mode == "motion" && onPickSrc != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { pickPerson.launch(arrayOf("image/*")) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Nm.priLine),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Nm.priSoft.copy(alpha = 0.45f)),
                ) {
                    Text(
                        if (srcName.isBlank()) "加载人物底图" else "更换人物底图",
                        color = Nm.pri,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (srcName.isNotBlank()) {
                    Text(
                        srcName,
                        style = MaterialTheme.typography.labelMedium,
                        color = Nm.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onPickSrc(null, "") }) { Text("✕", color = Nm.sub) }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { pickVideo.launch(arrayOf("video/*")) },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, Nm.priLine),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = Nm.priSoft.copy(alpha = 0.45f)),
            ) {
                Text(
                    if (s.driverVideoName.isBlank()) "选择驱动视频 (MP4)" else "更换驱动视频",
                    color = Nm.pri,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
            if (s.driverVideoName.isNotBlank()) {
                Text(
                    s.driverVideoName,
                    style = MaterialTheme.typography.labelMedium,
                    color = Nm.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onPickVideo(null, "") }) {
                    Text("✕", color = Nm.sub)
                }
            }
        }

        // 时长预设胶囊
        Text("生成片段时长", style = MaterialTheme.typography.labelMedium, color = Nm.sub)
        val durations = listOf(1 to "1 秒", 2 to "2 秒", 3 to "3 秒", 5 to "5 秒", 10 to "10 秒")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            durations.forEach { (sec, label) ->
                val isSel = s.videoSeconds == sec
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) Nm.priSoft else Color.Transparent)
                        .border(1.dp, if (isSel) Nm.priLine else Nm.fld, RoundedCornerShape(10.dp))
                        .clickable { s.videoSeconds = sec }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Nm.pri else Nm.sub,
                        maxLines = 1,
                    )
                }
            }
        }

        // 仅此一个精确微调滑块
        PostSlider(
            label = "自定义精确时长 (秒)",
            value = s.videoSeconds.toFloat(),
            range = 1f..30f,
            fmt = { "${it.toInt()} 秒" },
            onSet = { s.videoSeconds = it.toInt() },
        )

        // 随机种子控制 (动作迁移)
        if (s.mode == "motion") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("固定随机种子 (Seed)", style = MaterialTheme.typography.titleSmall, color = Nm.ink)
                    Text(
                        if (s.fixedSeed) "当前锁定为: ${s.seed}" else "随机生成全新种子",
                        style = MaterialTheme.typography.bodySmall,
                        color = Nm.sub,
                    )
                }
                Switch(
                    checked = s.fixedSeed,
                    onCheckedChange = {
                        s.fixedSeed = it
                        if (it && s.seed == 0L) s.seed = (1L..999999999L).random()
                    },
                )
            }
        }
    }
}

/**
 * ⭐ 视频生成配置卡片 (Wan 2.2 / 14B / H3 / Neodragon)
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun VideoParamsCard(s: WbParams) {
    NmCard {
        CardTitle("🎬 视频生成设置")

        // ── 视频模型选择 ──────────────────────────────────────────
        // 动作迁移默认用 wan2.2 fun control；14B 流程默认用 14B 模型；文生视频与图生视频提供模型切换选择（含 neodragon）
        if (s.mode == "motion") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("视频模型: ", style = MaterialTheme.typography.labelMedium, color = Nm.sub)
                Text(videoModelLabel("wan22_fun", s.mode), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Nm.ink)
            }
        } else if (s.mode == "t2v14") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("视频模型: ", style = MaterialTheme.typography.labelMedium, color = Nm.sub)
                Text(videoModelLabel("wan22_14b", s.mode), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Nm.ink)
            }
        } else {
            // ⭐ The NAMES come from the catalog ([videoModelLabel]), so this list
            // and the Models tab cannot drift apart again.
            val videoModels = videoModelChoices(s.mode)
            DropdownWire(
                label = "选择视频模型",
                current = s.videoModel,
                choices = videoModels.map { it.first },
                textOf = { id -> videoModelLabel(id, s.mode) },
                onPick = { s.videoModel = it },
            )
        }

        // ── 生成片段时长（预设快捷按钮 + 自定义精准滑块） ────────
        Text("生成片段时长", style = MaterialTheme.typography.labelMedium, color = Nm.sub)
        val durations = listOf(1 to "1 秒", 2 to "2 秒", 3 to "3 秒", 5 to "5 秒", 10 to "10 秒")
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            durations.forEach { (sec, label) ->
                val isSel = s.videoSeconds == sec
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSel) Nm.priSoft else Color.Transparent)
                        .border(1.dp, if (isSel) Nm.priLine else Nm.fld, RoundedCornerShape(10.dp))
                        .clickable { s.videoSeconds = sec }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSel) Nm.pri else Nm.sub,
                        maxLines = 1,
                    )
                }
            }
        }

        // 自定义精确时长微调滑块 (1秒至30秒自由设置，特别是 H3 模型的 1s 短片)
        PostSlider(
            label = "自定义精确时长 (秒)",
            value = s.videoSeconds.toFloat(),
            range = 1f..30f,
            fmt = { "${it.toInt()} 秒" },
            onSet = { s.videoSeconds = it.toInt() },
        )

        // 随机种子控制
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("固定随机种子 (Seed)", style = MaterialTheme.typography.titleSmall, color = Nm.ink)
                Text(
                    if (s.fixedSeed) "当前锁定为: ${s.seed}" else "随机生成全新种子",
                    style = MaterialTheme.typography.bodySmall,
                    color = Nm.sub,
                )
            }
            Switch(
                checked = s.fixedSeed,
                onCheckedChange = {
                    s.fixedSeed = it
                    if (it && s.seed == 0L) s.seed = (1L..999999999L).random()
                },
            )
        }
    }
}

/**
 * ⭐ 高级控制卡片 (ControlNet & IP-Adapter)
 */
@Composable
fun AdvancedControlCard(
    s: WbParams,
    onPickControlNet: (Uri?, String) -> Unit,
    onPickIpAdapter: (Uri?, String) -> Unit,
) {
    val ctx = LocalContext.current
    val pickCn = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = queryDisplayName(ctx, uri) ?: "cn_ref.png"
            onPickControlNet(uri, name)
        }
    }
    val pickIp = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val name = queryDisplayName(ctx, uri) ?: "ip_ref.png"
            onPickIpAdapter(uri, name)
        }
    }

    NmCard {
        CardTitle("⚡ 高级条件控制 (Swap)")

        // ── ControlNet ───────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("ControlNet 姿态/边缘控制", style = MaterialTheme.typography.titleSmall, color = Nm.ink)
                Text("引导画面构图、骨骼姿态或线稿轮廓", style = MaterialTheme.typography.bodySmall, color = Nm.sub)
            }
            Switch(checked = s.controlNetOn, onCheckedChange = { s.controlNetOn = it })
        }
        if (s.controlNetOn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { pickCn.launch(arrayOf("image/*")) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Nm.priLine),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Nm.priSoft.copy(alpha = 0.4f)),
                ) {
                    Text(
                        if (s.controlNetImageName.isBlank()) "选择 ControlNet 参考图" else "更换参考图",
                        color = Nm.pri,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (s.controlNetImageName.isNotBlank()) {
                    Text(
                        s.controlNetImageName,
                        style = MaterialTheme.typography.labelMedium,
                        color = Nm.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onPickControlNet(null, "") }) { Text("✕", color = Nm.sub) }
                }
            }
            PostSlider(
                label = "ControlNet 控制强度",
                value = s.controlNetStrength,
                range = 0.1f..2.0f,
                fmt = { String.format(java.util.Locale.US, "%.2f", it) },
                onSet = { s.controlNetStrength = it },
            )
        }

        Spacer(Modifier.height(4.dp))

        // ── IP-Adapter ───────────────────────────
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("IP-Adapter 垫图风格参考", style = MaterialTheme.typography.titleSmall, color = Nm.ink)
                Text("迁移参考图的角色特征与美术色彩风格", style = MaterialTheme.typography.bodySmall, color = Nm.sub)
            }
            Switch(checked = s.ipAdapterOn, onCheckedChange = { s.ipAdapterOn = it })
        }
        if (s.ipAdapterOn) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { pickIp.launch(arrayOf("image/*")) },
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Nm.priLine),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = Nm.priSoft.copy(alpha = 0.4f)),
                ) {
                    Text(
                        if (s.ipAdapterImageName.isBlank()) "选择 IP-Adapter 垫图" else "更换垫图",
                        color = Nm.pri,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (s.ipAdapterImageName.isNotBlank()) {
                    Text(
                        s.ipAdapterImageName,
                        style = MaterialTheme.typography.labelMedium,
                        color = Nm.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { onPickIpAdapter(null, "") }) { Text("✕", color = Nm.sub) }
                }
            }
            PostSlider(
                label = "IP-Adapter 迁移权重",
                value = s.ipAdapterWeight,
                range = 0.1f..1.5f,
                fmt = { String.format(java.util.Locale.US, "%.2f", it) },
                onSet = { s.ipAdapterWeight = it },
            )
        }
    }
}

// ── Video model names ──────────────────────────────────────────────────────

/**
 * ⭐⭐ **The NAME of a NEWUI video-model id, the way the Models tab names it.**
 *
 * ⚠⚠ The NEWUI's ids are its own (`wan22_14b`), not the catalog's
 * (`wan22_t2v_a14b` / `wan22_i2v_a14b` — one entry per direction), and the
 * labels used to be typed by hand in two places. So the picker said
 * "Wan 2.1 1.3B (轻量微型模型)" while the Models tab said "NSFW Wan 1.3B", and
 * the status line under the picture said "Wan 2.2 Turbo" whatever had been
 * picked. Reported 2026-12-08.
 *
 * ⚠ The ids are NOT changed: [com.abrah.nightmare.newui.core.Engine.buildRequest]
 * switches on them, and a saved workbench snapshot carries them.
 *
 * @param mode the flow, because 14B has a text-to-video and an image-to-video
 *   catalog entry and the name must be the one that actually runs.
 */
internal fun videoModelLabel(id: String, mode: String): String {
    fun catalog(catalogId: String, fallback: String) =
        com.abrah.nightmare.ModelCatalog.byId(catalogId)?.label ?: fallback
    return when (id) {
        "wan22_turbo" -> catalog("wan22_ti2v_turbo", "Wan 2.2 Turbo")
        "wan22_14b" -> catalog(if (mode == "i2v") "wan22_i2v_a14b" else "wan22_t2v_a14b", "Wan 2.2 14B")
        "wan21_nsfw13" -> catalog("wan21_nsfw_1_3b", "NSFW Wan 1.3B")
        "minimax_h3" -> catalog("minimax_h3_fast", "MiniMax H3")
        // ⭐⭐ (the user, 2026-12-08: "视频模型还有个 MiniMax H3 Reference") ⚠ It is
        // NOT a node type of its own: [npu.H3Node] runs the Ref2VA weights when a
        // `reference` is wired and FastH3 otherwise, so with no picture (t2v) it
        // IS plain H3 and must not claim otherwise.
        "minimax_h3_ref" -> if (mode == "i2v") catalog("minimax_h3_ref", "MiniMax H3 Reference") else catalog("minimax_h3_fast", "MiniMax H3")
        "nd.sample" -> com.abrah.nightmare.npu.NpuFiles.LABEL
        // ⚠ Not a choice: the motion flow always runs Fun Control, and t2v14
        // always runs 14B. They are named here so no screen types its own.
        "wan22_fun" -> catalog("wan22_fun5b_control", "Wan 2.2 Fun Control")
        else -> id
    }
}

/**
 * ⭐ The video models a flow may pick from, as `id to name` — see [videoModelLabel].
 *
 * ⚠ [mode] because H3 Reference needs a picture to reference: offering it in
 * text-to-video would offer a run that silently falls back to FastH3.
 */
internal fun videoModelChoices(mode: String): List<Pair<String, String>> =
    (listOf("wan22_turbo", "wan22_14b", "wan21_nsfw13", "minimax_h3") +
        (if (mode == "i2v") listOf("minimax_h3_ref") else emptyList()) +
        listOf("nd.sample"))
        .map { it to videoModelLabel(it, mode) }
