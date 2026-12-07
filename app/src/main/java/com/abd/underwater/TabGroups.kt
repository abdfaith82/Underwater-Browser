package com.abd.underwater

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** مجموعة تبويبات (v1.7): اسم + لون. التبويب ينتمي لمجموعة
 * واحدة أو لا شيء (groupId فارغ). بلا سحب وإفلات في هذه
 * الشريحة — إنشاء/إعادة تسمية/حذف وتصفية فقط. */
data class TabGroup(
    val id: String,
    val name: String,
    val color: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("color", color)
    }
}

fun tabGroupFromJson(o: JSONObject): TabGroup = TabGroup(
    id = o.optString("id", ""),
    name = o.optString("name", "مجموعة"),
    color = o.optLong("color", 0xFF1565C0L)
)

val GROUP_COLORS = longArrayOf(
    0xFF1565C0L, 0xFF00695CL, 0xFF6A1B9AL,
    0xFFEF6C00L, 0xFF2E7D32L, 0xFFC62828L,
    0xFF5D4037L, 0xFF455A64L
)

/** تخزين المجموعات: ملف JSON واحد في filesDir (يُقرأ من عملية
 * المدير فقط — التبويبات لا تحتاج المجموعات). */
object TabGroupStore {
    private const val FILE = "tab-groups.json"

    fun load(ctx: Context): MutableList<TabGroup> {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return mutableListOf()
        return runCatching {
            val arr = JSONArray(f.readText())
            val out = mutableListOf<TabGroup>()
            for (i in 0 until arr.length()) {
                val g = tabGroupFromJson(arr.getJSONObject(i))
                if (g.id.isNotEmpty()) out += g
            }
            out
        }.getOrDefault(mutableListOf())
    }

    fun save(ctx: Context, groups: List<TabGroup>) {
        runCatching {
            val arr = JSONArray()
            groups.forEach { arr.put(it.toJson()) }
            File(ctx.filesDir, FILE).writeText(arr.toString())
        }
    }

    fun create(ctx: Context, name: String, color: Long): TabGroup {
        val groups = load(ctx)
        val g = TabGroup(
            id = "g" + UUID.randomUUID().toString().take(8),
            name = name.trim().ifBlank { "مجموعة ${groups.size + 1}" },
            color = color
        )
        groups += g
        save(ctx, groups)
        return g
    }

    fun rename(ctx: Context, id: String, name: String) {
        val groups = load(ctx)
        val idx = groups.indexOfFirst { it.id == id }
        if (idx >= 0 && name.isNotBlank()) {
            groups[idx] = groups[idx].copy(name = name.trim())
            save(ctx, groups)
        }
    }

    /** حذف المجموعة + فك ارتباط تبويباتها (تصبح بلا مجموعة). */
    fun delete(ctx: Context, id: String) {
        val groups = load(ctx).filter { it.id != id }
        save(ctx, groups)
        val tabs = TabStore.load(ctx)
        var changed = false
        tabs.forEach { t ->
            if (t.groupId == id) {
                t.groupId = ""
                changed = true
            }
        }
        if (changed) TabStore.save(ctx, tabs)
    }
}

/** حوار إدارة المجموعات: إنشاء (اسم + لون) وإعادة تسمية وحذف. */
@Composable
fun TabGroupsDialog(
    ctx: Context,
    groups: List<TabGroup>,
    onChanged: () -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var newColor by remember { mutableStateOf(GROUP_COLORS[0]) }
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("مجموعات التبويبات") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "نظّم تبويباتك في مجموعات ملوّنة، وصفِّ الشبكة " +
                        "بالمجموعة من الشريط أعلى التبويبات.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("اسم مجموعة جديدة") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("اللون:")
                    GROUP_COLORS.forEach { c ->
                        val selected = newColor == c
                        androidx.compose.foundation.layout.Box(
                            Modifier
                                .padding(2.dp)
                                .background(
                                    Color(c),
                                    RoundedCornerShape(if (selected) 12.dp else 6.dp)
                                )
                                .padding(if (selected) 12.dp else 9.dp)
                                .clickableWithoutRipple { newColor = c }
                        ) {}
                    }
                }
                Button(
                    onClick = {
                        if (newName.isBlank()) {
                            error = "اكتب اسماً للمجموعة أولاً."
                            return@Button
                        }
                        TabGroupStore.create(ctx, newName, newColor)
                        newName = ""
                        error = ""
                        onChanged()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("إنشاء المجموعة") }
                if (error.isNotEmpty()) {
                    Text(error, color = Color(0xFFC62828))
                }
                groups.forEach { g ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            androidx.compose.foundation.layout.Box(
                                Modifier
                                    .padding(2.dp)
                                    .background(Color(g.color), RoundedCornerShape(6.dp))
                                    .padding(9.dp)
                            ) {}
                            if (renameId == g.id) {
                                OutlinedTextField(
                                    value = renameName,
                                    onValueChange = { renameName = it },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                            } else {
                                Text(g.name, modifier = Modifier.weight(1f))
                            }
                        }
                        if (renameId == g.id) {
                            TextButton(onClick = {
                                TabGroupStore.rename(ctx, g.id, renameName)
                                renameId = null
                                onChanged()
                            }) { Text("حفظ") }
                        } else {
                            TextButton(onClick = {
                                renameId = g.id
                                renameName = g.name
                            }) { Text("تسمية") }
                        }
                        TextButton(onClick = {
                            TabGroupStore.delete(ctx, g.id)
                            if (renameId == g.id) renameId = null
                            onChanged()
                        }) { Text("حذف") }
                    }
                }
                if (groups.isEmpty()) {
                    Text("لا توجد مجموعات بعد — أنشئ أول مجموعة أعلاه.")
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("تم") }
        },
        dismissButton = {}
    )
}

/** شريحة تصفية بمجموعة (الكل + كل مجموعة) فوق شبكة التبويبات. */
@Composable
fun GroupChip(
    label: String,
    color: Long?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bg = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.primary
    else androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) androidx.compose.material3.MaterialTheme.colorScheme.onPrimary
    else androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .background(bg, RoundedCornerShape(16.dp))
            .clickableWithoutRipple(onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        if (color != null) {
            androidx.compose.foundation.layout.Box(
                Modifier
                    .background(Color(color), RoundedCornerShape(50))
                    .padding(5.dp)
            ) {}
        }
        Text(label, color = fg, style = androidx.compose.material3.MaterialTheme.typography.bodyMedium)
    }
}

/** نقرة بلا تموّج (لنقاط الألوان): التموّج الافتراضي صغير على
 * نقطة ملوّنة، فنستخدم clickable العادي مباشرة. ملاحظة: لا
 * يمكن استدعاء دالة extension بمسار مؤهّل كامل
 * (androidx.compose.foundation.clickable(...)) — لا بدّ من
 * الاستيراد ثم الاستدعاء على المستقبِل. */
@Composable
private fun Modifier.clickableWithoutRipple(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)
