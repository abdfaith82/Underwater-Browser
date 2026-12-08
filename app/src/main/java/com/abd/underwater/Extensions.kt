package com.abd.underwater

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController
import java.io.File

/** حالة واجهة الإضافات داخل عملية التبويب (v1.7) — تُقرأ من
 * Compose عبر collectAsState، وتُكتب من مشغّل الملفات ومن
 * ردّي النداء (PromptDelegate / AddonManagerDelegate) اللذين
 * يأتيان من خيوط Gecko. */
object ExtUiState {
    val extensions = MutableStateFlow<List<ExtInfo>>(emptyList())
    val loading = MutableStateFlow(false)
    val message = MutableStateFlow("")
    val installPrompt = MutableStateFlow<ExtInstallPrompt?>(null)
}

data class ExtInfo(
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val enabled: Boolean
)

/** طلب تثبيت معلّق: Gecko يطلب موافقة المستخدم على أذونات
 * الإضافة قبل إتمام التثبيت (PromptDelegate). تُكمل النتيجة
 * من حوار التأكيد في واجهة التبويب — سماح أو رفض. */
data class ExtInstallPrompt(
    val name: String,
    val permissions: List<String>,
    val origins: List<String>,
    val result: GeckoResult<WebExtension.PermissionPromptResponse>
)

/** حالة التعطيل المحفوظة: GeckoView 141 لا يعرض «مفعّلة؟» في
 * WebExtension نفسه (حقل flags ليس حالة التفعيل — بل
 * ALLOW_CONTENT_MESSAGING فقط)، لذلك تُحفظ مجموعة
 * المُعطَّلة محلياً في ملف JSON (مفتاحها رقم التبويب + id،
 * لأن كل تبويب ملف تعريف وإضافات مستقلة). رد نداء
 * AddonManagerDelegate يحدّثها أيضاً عند أي تغيير. */
object ExtDisabledStore {
    private const val FILE = "extensions-disabled.json"

    private fun readAll(ctx: Context): JSONObject {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    fun isDisabled(ctx: Context, tabId: Int, extId: String): Boolean {
        val arr = readAll(ctx).optJSONArray("tab$tabId") ?: return false
        for (i in 0 until arr.length()) {
            if (arr.optString(i) == extId) return true
        }
        return false
    }

    fun setDisabled(ctx: Context, tabId: Int, extId: String, disabled: Boolean) {
        runCatching {
            val all = readAll(ctx)
            val key = "tab$tabId"
            val arr = all.optJSONArray(key) ?: JSONArray()
            val ids = LinkedHashSet<String>()
            for (i in 0 until arr.length()) ids += arr.optString(i)
            if (disabled) ids += extId else ids -= extId
            val out = JSONArray()
            ids.forEach { out.put(it) }
            all.put(key, out)
            File(ctx.filesDir, FILE).writeText(all.toString())
        }
    }
}

/** تثبيت/سرد/تفعيل/إلغاء الإضافات من ملف .xpi (v1.7).
 *
 * الـ API مُتحقق منه في GeckoView 141 (ملف classes في الـ AAR):
 * `WebExtensionController.install(uri, installationMethod)` مع
 * `INSTALLATION_METHOD_FROM_FILE`، و`list()` و`enable/disable`
 * (المصدر `EnableSource.USER`) و`uninstall()`. التثبيت من
 * متجر AMO غير ممكن — فقط ملف .xpi موقَّع من Mozilla.
 *
 * حد صادق: الإضافات لكل تبويب على حدة (ملف تعريف Gecko مستقل
 * لكل تبويب)، فإضافة مثبّتة في تبويب 1 لا تظهر في تبويب 2. */
object ExtStore {
    private const val DIR = "extensions"

    fun refreshList(ctx: Context, tabId: Int, runtime: GeckoRuntime) {
        ExtUiState.loading.value = true
        runCatching {
            runtime.webExtensionController.list().accept(
                { v ->
                    val list = (v as? List<*>)?.filterIsInstance<WebExtension>() ?: emptyList()
                    ExtUiState.extensions.value = list.map { ext ->
                        ExtInfo(
                            id = ext.id,
                            name = ext.metaData?.name?.takeIf { it.isNotBlank() } ?: ext.id,
                            version = ext.metaData?.version ?: "",
                            description = ext.metaData?.description ?: "",
                            enabled = !ExtDisabledStore.isDisabled(ctx, tabId, ext.id)
                        )
                    }.sortedBy { it.name.lowercase() }
                    ExtUiState.loading.value = false
                },
                { _ ->
                    ExtUiState.loading.value = false
                    ExtUiState.message.value = "تعذّر سرد الإضافات المثبتة."
                }
            )
        }.onFailure {
            ExtUiState.loading.value = false
            ExtUiState.message.value = "تعذّر سرد الإضافات: ${it.message}"
        }
    }

    /** تثبيت ملف ‎.xpi اختاره المستخدم: يُنسخ أولاً إلى مجلد
     * خاص بالتطبيق (Gecko لا يقرأ content:// مباشرة)، ثم
     * يُثبَّت عبر file:// مع INSTALLATION_METHOD_FROM_FILE.
     * قد يظهر حوار أذونات (PromptDelegate) قبل إتمام التثبيت. */
    fun installXpi(ctx: Context, tabId: Int, runtime: GeckoRuntime, uri: Uri) {
        ExtUiState.message.value = ""
        val name = runCatching {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "extension.xpi"
        if (!name.endsWith(".xpi", ignoreCase = true)) {
            ExtUiState.message.value = "الملف ليس ‎.xpi — اختر ملف إضافة فايرفوكس (‎.xpi)."
            return
        }
        val safeName = name.replace(Regex("[^A-Za-z0-9_\\-.]"), "_").take(80)
        val dir = File(ctx.filesDir, DIR).apply { mkdirs() }
        val target = File(dir, safeName)
        val copied = runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { out -> input.copyTo(out) }
            } ?: throw IllegalStateException("تعذّر فتح الملف")
            true
        }.getOrElse {
            ExtUiState.message.value = "تعذّر نسخ الملف: ${it.message}"
            false
        }
        if (!copied) return
        ExtUiState.loading.value = true
        runCatching {
            runtime.webExtensionController
                .install(
                    Uri.fromFile(target).toString(),
                    WebExtensionController.INSTALLATION_METHOD_FROM_FILE
                )
                .accept(
                    { ext ->
                        ExtUiState.loading.value = false
                        ExtUiState.message.value =
                            "تم تثبيت «${ext?.metaData?.name ?: safeName}» في هذا التبويب."
                        refreshList(ctx, tabId, runtime)
                    },
                    { err ->
                        ExtUiState.loading.value = false
                        ExtUiState.message.value =
                            "فشل التثبيت: ${err?.message ?: err?.javaClass?.simpleName ?: "خطأ غير معروف"} — " +
                                "تأكد أن الملف ‎.xpi موقَّع من Mozilla."
                    }
                )
        }.onFailure {
            ExtUiState.loading.value = false
            ExtUiState.message.value = "فشل التثبيت: ${it.message}"
        }
    }

    /** تثبيت ملف ‎.xpi موجود أصلاً في مجلد التطبيق الخاص
     * (v1.8): من تنزيل قائمة المتجر المختارة أو من تنزيل ‎.xpi
     * مُعترَض في التبويب. نفس استدعاء المتحكم في v1.7
     * (install + INSTALLATION_METHOD_FROM_FILE) ونفس رسائل
     * الخطأ الحقيقية — بلا نسخ إضافي للملف. */
    fun installLocalXpi(ctx: Context, tabId: Int, runtime: GeckoRuntime, file: File) {
        ExtUiState.message.value = ""
        if (!file.exists() || !file.name.endsWith(".xpi", ignoreCase = true)) {
            ExtUiState.message.value = "الملف ليس ‎.xpi — لم يُثبَّت."
            return
        }
        if (!isXpiFile(file)) {
            ExtUiState.message.value = "الملف ليس ‎.xpi صالحاً (لا يبدأ بـ PK) — لم يُثبَّت."
            return
        }
        ExtUiState.loading.value = true
        runCatching {
            runtime.webExtensionController
                .install(
                    Uri.fromFile(file).toString(),
                    WebExtensionController.INSTALLATION_METHOD_FROM_FILE
                )
                .accept(
                    { ext ->
                        ExtUiState.loading.value = false
                        ExtUiState.message.value =
                            "تم تثبيت «${ext?.metaData?.name ?: file.name}» في هذا التبويب."
                        refreshList(ctx, tabId, runtime)
                    },
                    { err ->
                        ExtUiState.loading.value = false
                        ExtUiState.message.value =
                            "فشل التثبيت: ${err?.message ?: err?.javaClass?.simpleName ?: "خطأ غير معروف"} — " +
                                "تأكد أن الملف ‎.xpi موقَّع من Mozilla."
                    }
                )
        }.onFailure {
            ExtUiState.loading.value = false
            ExtUiState.message.value = "فشل التثبيت: ${it.message}"
        }
    }

    fun setEnabled(ctx: Context, tabId: Int, runtime: GeckoRuntime, ext: ExtInfo, enable: Boolean) {
        runCatching {
            runtime.webExtensionController.list().accept { v ->
                val target = (v as? List<*>)?.filterIsInstance<WebExtension>()
                    ?.firstOrNull { it.id == ext.id } ?: return@accept
                val result = if (enable) {
                    runtime.webExtensionController.enable(
                        target, WebExtensionController.EnableSource.USER
                    )
                } else {
                    runtime.webExtensionController.disable(
                        target, WebExtensionController.EnableSource.USER
                    )
                }
                result.accept(
                    {
                        ExtDisabledStore.setDisabled(ctx, tabId, ext.id, !enable)
                        refreshList(ctx, tabId, runtime)
                    },
                    { err ->
                        ExtUiState.message.value =
                            "تعذّر ${if (enable) "التفعيل" else "التعطيل"}: ${err?.message ?: "خطأ غير معروف"}"
                    }
                )
            }
        }
    }

    fun uninstall(ctx: Context, tabId: Int, runtime: GeckoRuntime, ext: ExtInfo) {
        runCatching {
            runtime.webExtensionController.list().accept { v ->
                val target = (v as? List<*>)?.filterIsInstance<WebExtension>()
                    ?.firstOrNull { it.id == ext.id } ?: return@accept
                runtime.webExtensionController.uninstall(target).accept(
                    {
                        ExtDisabledStore.setDisabled(ctx, tabId, ext.id, false)
                        ExtUiState.message.value = "تم إلغاء تثبيت «${ext.name}»."
                        refreshList(ctx, tabId, runtime)
                    },
                    { err ->
                        ExtUiState.message.value =
                            "تعذّر إلغاء التثبيت: ${err?.message ?: "خطأ غير معروف"}"
                    }
                )
            }
        }
    }
}

/** رد نداء طلبات التثبيت (v1.7): يعرض حوار تأكيد بالأذونات
 * المطلوبة في واجهة التبويب، ويُكمل نتيجة Gecko عند إجابة
 * المستخدم — بلا موافقة تلقائية أبداً. */
object ExtPromptDelegate : WebExtensionController.PromptDelegate {
    override fun onInstallPromptRequest(
        extension: WebExtension,
        permissions: Array<String>,
        origins: Array<String>
    ): GeckoResult<WebExtension.PermissionPromptResponse> {
        val result = GeckoResult<WebExtension.PermissionPromptResponse>()
        ExtUiState.installPrompt.value = ExtInstallPrompt(
            name = extension.metaData?.name?.takeIf { it.isNotBlank() } ?: extension.id,
            permissions = permissions.toList(),
            origins = origins.toList(),
            result = result
        )
        return result
    }

    override fun onInstallPromptRequest(
        extension: WebExtension,
        permissions: Array<String>,
        origins: Array<String>,
        dataCollectionPermissions: Array<String>
    ): GeckoResult<WebExtension.PermissionPromptResponse> {
        return onInstallPromptRequest(extension, permissions, origins)
    }
}

/** رد نداء مدير الإضافات: يحدّث حالة التعطيل المحفوظة عند أي
 * تغيير يأتي من Gecko نفسه (تثبيت/تعطيل/إلغاء). */
fun extAddonDelegate(ctx: Context, tabId: Int) =
    object : WebExtensionController.AddonManagerDelegate {
        override fun onDisabled(extension: WebExtension) {
            ExtDisabledStore.setDisabled(ctx, tabId, extension.id, true)
        }

        override fun onEnabled(extension: WebExtension) {
            ExtDisabledStore.setDisabled(ctx, tabId, extension.id, false)
        }
    }
